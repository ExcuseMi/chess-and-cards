#!/usr/bin/env python3
"""The pieces of the app (owner 2026-12-30: king, queen and bishop have to differ at once): the shapes of chess diagrams (symbols.json, Colin M.L. Burnett) in two paints, worn bone and dark iron for the
wooden board (pieces_flat, large ones in pieces_big) and satin white and black for the Evo's (pieces_evo). 320 x 320 on one foot line; large 420 x 720. Then run tools/piece-bounds.py. Needs Pillow, numpy, CairoSVG."""
import io, json, pathlib
import cairosvg, numpy as np
from PIL import Image, ImageFilter
here = pathlib.Path(__file__).parent; look = here.parent / "look"
P = json.loads((here / "symbols.json").read_text()); NAMES = dict(p="pawn", n="knight", b="bishop", r="rook", q="queen", k="king")
Z, FOOT, BIG, RIM = 320, 316, 4, 4
rng = np.random.default_rng(3)
def noise(step):
    n = 1280 // step + 2
    return np.asarray(Image.fromarray((rng.random((n, n)) * 255).astype("uint8")).resize((1280, 1280), 3)) / 255
wear = .5 * noise(150) + .3 * noise(45) + .2 * noise(14)
CROSS = 'd="M22.5 11.8V5.6M20 8h5" fill="none" stroke-linecap="round"'
# The king's cross is only a line there: here it is as solid as the rest.
P["K"] += f'<path {CROSS} stroke="#000" stroke-width="3.8"/><path {CROSS} stroke="#fff" stroke-width="1.9"/>'; P["k"] += f'<path {CROSS} stroke="#000" stroke-width="2.4"/>'
WOOD = dict(white=((240, 223, 186), (44, 28, 17), (30, 19, 11)), black=((48, 44, 46), (232, 196, 134), (222, 178, 108)), wear=.24)
EVO = dict(white=((250, 250, 248), (34, 36, 42), (28, 30, 36)), black=((34, 36, 42), (236, 238, 242), (240, 242, 246)), wear=.06)
def raw(k):
    svg = f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 45 45" width="1280" height="1280">{P[k]}</svg>'
    return Image.open(io.BytesIO(cairosvg.svg2png(svg.encode(), output_width=1280, output_height=1280))).convert("RGBA")
def paint(k, of):
    a = np.asarray(raw(k)).astype(float); al = a[..., 3] / 255; lum = a[..., :3].mean(-1) / 255; white = k.isupper()
    h = np.asarray(Image.fromarray(((al > .5) * 255).astype("uint8")).filter(ImageFilter.GaussianBlur(30))).astype(float) / 255
    gy, gx = np.gradient(h); light = np.clip((gx + 1.2 * gy) * 48, -1, 1); ink = ((1 - lum) if white else lum)[..., None]
    base, line = (np.array(x, float) for x in of["white" if white else "black"][:2]); w = of["wear"]
    body = base * (1 + (.16 if white else .3) * light[..., None]) * (1 - w / 2 + w * wear[..., None])
    if not white: body = body + 26 * np.clip(light, 0, 1)[..., None]
    o = Image.fromarray(np.dstack([np.clip(body * (1 - ink) + line * ink, 0, 255), al * 255]).astype("uint8"))
    box = o.getchannel("A").point(lambda v: 255 if v > 8 else 0).getbbox(); return o.crop(box)
def picture(i, k, of, wide, high, foot, scale, rim):
    """[i] on its foot line, with a dark edge round white and a light one round black: seen on light and on dark squares."""
    i = i.resize((round(i.width * scale * BIG), round(i.height * scale * BIG)), 1)
    c = Image.new("RGBA", (wide * BIG, high * BIG)); c.alpha_composite(i, ((wide * BIG - i.width) // 2, (foot - rim) * BIG - i.height))
    pad = np.asarray(c.getchannel("A").filter(ImageFilter.GaussianBlur(rim * BIG * .75))).astype(float)
    r = Image.new("RGBA", c.size, of["white" if k.isupper() else "black"][2] + (0,)); r.putalpha(Image.fromarray(np.clip((pad - 28) * 12, 0, 255).astype("uint8"))); r.alpha_composite(c)
    a = np.asarray(r.resize((wide, high), 1)).copy(); a[a[..., 3] < 6] = 0; a[foot:] = 0; return Image.fromarray(a)
for of, small, large in ((WOOD, "pieces_flat", "pieces_big"), (EVO, "pieces_evo", "pieces_evo")):
    all_ = {k: paint(k, of) for k in "pnbrqkPNBRQK"}; most = max(i.width for i in all_.values())
    for k, i in all_.items():
        name = f"{'white' if k.isupper() else 'black'}_{NAMES[k.lower()]}.webp"
        picture(i, k, of, Z, Z, FOOT, (Z - 2 * RIM - 16) / most, RIM).save(look / small / f"piece_{name}", quality=92, method=6)
        if k.lower() != "k": picture(i, k, of, 420, 720, 714, 400 / most, 5).save(look / large / f"big_{name}", quality=90, method=6)
