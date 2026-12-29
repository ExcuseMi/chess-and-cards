# Maia3-5M as ONNX

Human-like chess move model for the Evo app, run on the device with ONNX Runtime. Interface: `SPEC.md`.

## License
Maia3 code is AGPL-3.0: https://github.com/CSSLab/maia3. Weights: https://huggingface.co/UofTCSSLab/Maia3-5M (collection https://huggingface.co/collections/MaiaChess/maia3); the model card states no separate license, so treat them as covered by the AGPL repo. The `.onnx` files here are converted from those weights (`export.py`). Paper: Monroe et al., "Chessformer: A Unified Architecture for Chess Modeling", ICLR 2026.

## Files
- `maia3-5m.onnx` fp32 (use this), `maia3-5m-int8.onnx` dynamic int8 (95.6 % top-1 match).
- `export.py` export and verification, `testpositions.json` expected moves.

## Reproduce
onnxruntime has no wheel for Python 3.15, so the venv uses 3.12 (via uv):
```
git clone https://github.com/CSSLab/maia3 src
uv venv --python 3.12 .venv
uv pip install --python .venv/bin/python --index-url https://download.pytorch.org/whl/cpu torch
uv pip install --python .venv/bin/python -e ./src onnx onnxruntime onnxscript
.venv/bin/python export.py            # downloads the checkpoint, exports, verifies, writes testpositions.json
.venv/bin/python export.py --no-export   # verify only
```
UCI check: `printf 'uci\nisready\nposition startpos\ngo\nquit\n' | .venv/bin/maia3-5m`.
