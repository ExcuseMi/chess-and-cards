"""Export Maia3-5M to ONNX (fp32 + int8) and verify against PyTorch.

Usage: .venv/bin/python export.py   (run from maia/; downloads the checkpoint once)
"""
import json, math, sys, time
from argparse import Namespace
from collections import deque
from pathlib import Path

import chess
import numpy as np
import onnxruntime as ort
import torch

from maia3.dataset import get_historical_tokens, get_legal_moves_mask, tokenize_board
from maia3.model_registry import apply_model_config, resolve_checkpoint_path, resolve_model_spec
from maia3.models import MAIA3Model
from maia3.utils import get_all_possible_moves, mirror_move

HERE = Path(__file__).resolve().parent
FP32 = HERE / "maia3-5m.onnx"
INT8 = HERE / "maia3-5m-int8.onnx"


def load():
    spec = resolve_model_spec("maia3-5m")
    cfg = Namespace(model_spec=spec, device="cpu", trust_checkpoint=False)
    apply_model_config(cfg, spec)
    cfg.checkpoint_path = resolve_checkpoint_path(spec)
    model = MAIA3Model(cfg)
    sd = torch.load(cfg.checkpoint_path, map_location="cpu", weights_only=True)
    sd = sd.get("model_state_dict", sd)
    missing, unexpected = model.load_state_dict({k.replace("smolgen", "gab"): v for k, v in sd.items()}, strict=False)
    assert not missing, missing
    model.eval()
    return model, cfg


class ManualRMSNorm(torch.nn.Module):
    """Same math as torch.nn.RMSNorm(eps=None), but exportable to ONNX opset < 23."""
    def __init__(self, norm):
        super().__init__()
        self.weight = norm.weight
        self.eps = norm.eps if norm.eps is not None else torch.finfo(torch.float32).eps

    def forward(self, x):
        return x * torch.rsqrt(x.pow(2).mean(-1, keepdim=True) + self.eps) * self.weight


class Wrapper(torch.nn.Module):
    """tokens float32 [1,64,96], self_elo/oppo_elo float32 [1] -> move logits [1,4352], value logits [1,3].
    Same computation as MAIA3Model.forward, with the promotion loop vectorized."""
    def __init__(self, m):
        super().__init__()
        for blk in m.transformer.layers:
            blk.norm1, blk.norm2 = ManualRMSNorm(blk.norm1), ManualRMSNorm(blk.norm2)
        self.m = m

    def forward(self, tokens, self_elo, oppo_elo):
        m = self.m
        s = m.interpolate_elo(self_elo).unsqueeze(1).expand(-1, 64, -1)
        o = m.interpolate_elo(oppo_elo).unsqueeze(1).expand(-1, 64, -1)
        x = m.token_projection(torch.cat([tokens, s, o], dim=-1))
        x = m.transformer(x)
        hd = m.cfg.head_hid_dim
        sq_from, sq_to = m.proj_sq_from(x), m.proj_sq_to(x)
        base = torch.einsum("bid,bjd->bij", sq_from, sq_to) / math.sqrt(hd)
        promo = m.promo_bias_proj(sq_to[:, 56:64, :]) * math.sqrt(hd)          # (B, 8 to_file, 4)
        promo = base[:, 48:56, 56:64].unsqueeze(-1) + promo.unsqueeze(1)       # (B, 8 from, 8 to, 4)
        logits = torch.cat([base.reshape(-1, 4096), promo.reshape(-1, 256)], dim=1)
        v = m.last_ln(x.mean(dim=1))
        return logits, m.fc_value(torch.relu(m.fc_value_hid(v)))


def export(model):
    w = Wrapper(model).eval()
    with torch.no_grad():  # wrapper must equal the original model
        t, e = torch.rand(1, 64, 96).round(), torch.tensor([1234.0])
        a, b = model(t, e, e)[0], w(t, e, e)[0]
        print("wrapper vs model max diff", float((a - b).abs().max()))
    args = (torch.zeros(1, 64, 96), torch.tensor([1500.0]), torch.tensor([1500.0]))
    torch.onnx.export(w, args, str(FP32), input_names=["tokens", "self_elo", "oppo_elo"],
                      output_names=["move_logits", "value_logits"], opset_version=18, dynamo=False)
    from onnxruntime.quantization import quantize_dynamic, QuantType
    quantize_dynamic(str(FP32), str(INT8), weight_type=QuantType.QInt8)
    # fp16 (onnxconverter_common) produced an invalid graph (Cast type mismatch in MHA); int8 is smaller anyway.


# 30 positions: (name, fen, moves applied for history or None)
POSITIONS = [
    ("start", chess.STARTING_FEN),
    ("e4 reply", "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1"),
    ("open sicilian", "rnbqkbnr/pp2pppp/3p4/8/3NP3/8/PPP2PPP/RNBQKB1R b KQkq - 0 4"),
    ("ruy lopez", "r1bqkbnr/pppp1ppp/2n5/1B2p3/4P3/5N2/PPPP1PPP/RNBQK2R b KQkq - 3 3"),
    ("queens gambit", "rnbqkbnr/ppp1pppp/8/3p4/2PP4/8/PP2PPPP/RNBQKBNR b KQkq - 0 2"),
    ("italian castle", "r1bqk1nr/pppp1ppp/2n5/2b1p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4"),
    ("both castle", "r1bqk2r/pppp1ppp/2n2n2/2b1p3/2B1P3/3P1N2/PPP2PPP/RNBQK2R w KQkq - 1 5"),
    ("black castle", "rnbqk2r/ppp1bppp/4pn2/3p4/2PP4/2N2N2/PP2PPPP/R1BQKB1R b KQkq - 4 5"),
    ("long castle w", "r2qkbnr/ppp2ppp/2np4/4p3/4P1b1/2NP1N2/PPPBQPPP/R3KB1R w KQkq - 0 1"),
    ("ep white", "rnbqkbnr/ppp1p1pp/8/3pPp2/8/8/PPPP1PPP/RNBQKBNR w KQkq f6 0 3"),
    ("ep black", "rnbqkbnr/pppp1ppp/8/8/3Pp3/4P3/PPP2PPP/RNBQKBNR b KQkq d3 0 3"),
    ("mid w", "r2q1rk1/pp2bppp/2n1pn2/3p4/3P4/2NBPN2/PP3PPP/R2Q1RK1 w - - 0 10"),
    ("mid b", "r1bq1rk1/pp3ppp/2n1pn2/2bp4/2P5/2N1PN2/PP3PPP/R1BQKB1R b KQ - 0 7"),
    ("tactic fork", "r1bqkb1r/pppp1ppp/2n2n2/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR w KQkq - 4 4"),
    ("hanging queen", "rnb1kbnr/pppp1ppp/8/4p3/4P2q/5N2/PPPP1PPP/RNBQKB1R w KQkq - 2 3"),
    ("mate in 1 b", "rnbqkbnr/pppp1ppp/8/4p3/6P1/5P2/PPPPP2P/RNBQKBNR b KQkq g3 0 2"),
    ("recapture", "r1bqkbnr/pppp1ppp/2n5/4p3/3PP3/5N2/PPP2PPP/RNBQKB1R b KQkq d3 0 3"),
    ("mid sharp", "r3k2r/pp1bqppp/2nbpn2/2pp4/3P4/2PBPN2/PP1NQPPP/R1B1K2R w KQkq - 2 9"),
    ("mid b2", "2rq1rk1/pb2bppp/1pn1pn2/2pp4/3P4/1PNBPN2/PB3PPP/2RQ1RK1 b - - 1 12"),
    ("promo w", "8/4P1k1/8/8/8/8/5K2/8 w - - 0 1"),
    ("promo b", "8/8/8/8/8/6K1/1p6/4k3 b - - 0 1"),
    ("promo capture", "1n6/P5k1/8/8/8/8/6K1/8 w - - 0 1"),
    ("promo b2", "8/8/8/8/8/8/k1p5/4K3 b - - 0 1"),
    ("KQ v K", "8/8/8/4k3/8/8/8/3QK3 w - - 0 1"),
    ("rook end", "8/5pk1/6p1/8/8/6P1/r4PK1/1R6 w - - 0 40"),
    ("pawn end b", "8/8/4k3/3p4/3P4/4K3/8/8 b - - 0 50"),
    ("bishop end", "8/5k2/4b3/3p4/3P4/4BK2/8/8 w - - 0 45"),
    ("knight end b", "8/8/2nk4/8/8/3K1N2/6P1/8 b - - 0 50"),
    ("queen end", "6k1/5pp1/7p/8/8/6PP/5PK1/3q3Q w - - 0 60"),
    ("check evade b", "rnbqkbnr/ppp2ppp/3p4/1B2p3/4P3/8/PPPP1PPP/RNBQK1NR b KQkq - 1 3"),
]
ELOS = [800, 1500, 2200]


def tokens_for(board, cfg):
    hist = deque([tokenize_board(board)], maxlen=cfg.history)  # maia3 UCI default: no history, pad with current
    return get_historical_tokens(hist, cfg, 0.0, 0.0, 0.0, 0.0)[:, :96].unsqueeze(0)


def top1(logits, board, moves, mdict):
    mask = get_legal_moves_mask(board, mdict).numpy()
    l = np.where(mask, logits, -np.inf)
    idx = int(np.argmax(l))
    u = moves[idx]
    return mirror_move(u) if board.turn == chess.BLACK else u, l


def main():
    torch.set_num_threads(4)
    model, cfg = load()
    if "--no-export" not in sys.argv:
        export(model)
    moves = get_all_possible_moves()
    mdict = {m: i for i, m in enumerate(moves)}
    opts = ort.SessionOptions(); opts.intra_op_num_threads = 4
    sessions = {p.name: ort.InferenceSession(str(p), opts, providers=["CPUExecutionProvider"])
                for p in (FP32, INT8) if p.exists()}
    stats = {k: [0, 0.0, 0.0] for k in sessions}  # matches, max abs prob diff, time
    tests, n = [], 0
    for name, fen in POSITIONS:
        board = chess.Board(fen)
        assert board.is_valid() and not board.is_game_over(), name
        tok = tokens_for(board, cfg)
        for elo in ELOS:
            e = torch.tensor([float(elo)])
            with torch.no_grad():
                pl = model(tok, e, e)[0][0].numpy()
            want, plm = top1(pl, board, moves, mdict)
            pp = np.exp(plm - plm.max()); pp /= pp.sum()
            n += 1
            for k, s in sessions.items():
                t = time.perf_counter()
                ol = s.run(None, {"tokens": tok.numpy(), "self_elo": e.numpy(), "oppo_elo": e.numpy()})[0][0]
                stats[k][2] += time.perf_counter() - t
                got, olm = top1(ol, board, moves, mdict)
                op = np.exp(olm - olm.max()); op /= op.sum()
                stats[k][0] += got == want
                stats[k][1] = max(stats[k][1], float(np.abs(op - pp).max()))
                if got != want:
                    print(f"  {k}: mismatch {name} elo {elo}: torch {want} onnx {got}")
            tests.append({"name": name, "fen": fen, "elo": elo, "expected": want,
                          "prob": round(float(pp.max()), 4)})
    for k, (m, d, t) in stats.items():
        print(f"{k}: {Path(HERE / k).stat().st_size / 1e6:.1f} MB, top-1 match {m}/{n}, "
              f"max prob diff {d:.4f}, {1000 * t / n:.1f} ms/move")
    (HERE / "testpositions.json").write_text(json.dumps(tests, indent=1) + "\n")


if __name__ == "__main__":
    main()
