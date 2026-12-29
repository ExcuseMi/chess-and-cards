# Maia3-5M on ONNX Runtime: spec for the Kotlin port

Model: `maia3-5m.onnx` (fp32, 20.9 MB, opset 18, batch 1). `maia3-5m-int8.onnx` (6.4 MB) has the same interface but picks a different top-1 move in 4 of 90 test cases. Use fp32.

## Inputs
| name | dtype | shape | content |
| --- | --- | --- | --- |
| `tokens` | float32 | [1, 64, 96] | board planes, see below |
| `self_elo` | float32 | [1] | Elo of the side to move (an integer value, 0..5000; clamped inside) |
| `oppo_elo` | float32 | [1] | Elo of the opponent. maia3's `Elo` option sets both to the same value |

### tokens
- Frame: always the side to move's view. If black is to move, mirror the board first (python-chess `board.mirror()`): flip ranks (square `s` becomes `s xor 56`) and swap colours. White to move: board as is.
- Square index `sq` = rank * 8 + file, a1 = 0, b1 = 1, h1 = 7, a8 = 56, h8 = 63 (in the mirrored frame for black).
- Channel `c` (0..11) for a piece: side to move P,N,B,R,Q,K = 0..5, opponent P,N,B,R,Q,K = 6..11. One-hot 1.0, everything else 0.0.
- History: 8 frames of 12 channels, `tokens[0][sq][12*h + c]`, h = 0 oldest .. 7 current. maia3's UCI engine by default uses no history: all 8 frames are the current position. Do the same (the test positions assume it).
- Nothing else is encoded: no side to move, castling rights, en passant or move counters. Those only enter through the legal-move mask.
- No normalisation. (The PyTorch model takes a 97th clock feature, always 0 here; it is sliced off and not in the ONNX input.)

## Outputs
- `move_logits` float32 [1, 4352], in the side-to-move frame:
  - `i < 4096`: from = i / 64, to = i % 64 (square indices as above). Covers all non-promotion moves.
  - `i >= 4096`: promotion, j = i - 4096, from file = j / 32, to file = (j / 4) % 8, piece = j % 4 (0 q, 1 r, 2 b, 3 n). Always rank 7 to rank 8 in the frame.
- `value_logits` float32 [1, 3]: softmax gives [loss, draw, win] for the side to move. Not needed to pick a move.

## Picking a move
1. Generate the legal moves (the app needs a full move generator: castling, en passant, promotions, checks).
2. Map each legal move into the frame: for black, mirror both squares (rank r becomes 9 - r, file unchanged). Castling is the king's two-square move (e1g1, e1c1, e8g8, e8c8), not king-takes-rook. Promotions use the promotion indices; plain pawn moves to rank 8 never occur.
3. Mask: illegal indices get -infinity. Softmax over the rest gives the move probabilities.
4. maia3 UCI: `Temperature` 0 = argmax; default 1.0 = sample from softmax(logits / T). `TopP` (default 1.0 = off): keep the most likely moves while their cumulative probability is <= p, always keep the top one, renormalise, sample.
5. Map the chosen index back (mirror again for black).

## Tests
`testpositions.json`: 30 positions x Elo 800/1500/2200, fields `name, fen, elo, expected` (argmax UCI move, self and opponent Elo both `elo`) and `prob` (its probability; a near-tie below 0.25 may flip with small numeric differences). Expected moves come from PyTorch; ONNX Runtime fp32 matches 90/90 with max probability difference < 1e-4.
