"""Give the original Claude 娘 a head turn that follows drawn three-quarter views, and let her look up and down like an anime head.

usage: python tools/fit_claude_turns.py <original pack dir> <fit dir>        (once; needs torch, scipy, numpy, Pillow)
       python tools/rig_claude_turns.py <original pack dir> <output pack dir> <fit dir>

The parts stay as the pack's authors drew them. Fringe, face, eyes and brows move to where the same lines are in
docs/live2d/custom-claude/claude-34-flower-{near,far}.png and, for looking up, claude-look-up.png with the jaw of claude-look-up-15.png; the back of the head stays still and her hair passes in
front of the flower on the far side. See LICENSE.md in the pack.
"""
import json
import re
import shutil
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter
from scipy import interpolate
from scipy import ndimage as nd

SRC, OUT = Path(sys.argv[1]), Path(sys.argv[2])
DRAWING = Path(__file__).resolve().parent.parent / "docs/live2d/custom-claude/claude-34-flower-far.png"
CX, CY = 864, 585  # the head turns round this point, level with the ears
KEYS = [[-30, -20, -10, 0, 10, 20, 30], [-30, -15, -7, 0, 7, 15, 30]]

# Drawings made for single poses of the old rig. They swap in half way through a turn and do not fit this one.
POSE_ONLY = re.compile(r"^(face_(?!base$|tone$)|neck_shadow_central|body_neck_rose|ear_L_rise|hair_back_R_temple|hair_bangs_low|nose_(sky|rise|tip)|blush_._(rise|day)"
                       r"|mouth_closed_(sheen|soft|low|rise)$|eye_._lashes_upper_rim$)")


SHADE = (238, 178, 170)
S, TX, TY = 1.7018243, -1038.588, -462.408  # rig units to pixels of the drawings
# How much of each drawing's turn shows at the slider's 10, 20, 30. The flower-far drawing is turned further than the other.
SHARE = dict(far=[0, 0.42, 0.8, 1], near=[0, 0.5, 0.85, 1])
FIT = {k: dict(np.load(Path(sys.argv[3]) / f"fit_{k}.npz")) for k in (*SHARE, "up")}
# Parts without a fit of their own: where a point goes, in pixels of the drawing. (from x, to x, wide, up by)
SPOTS = dict(nose=dict(up=(431, 431, 1, 61), far=(431, 562, 0.95), near=(431, 350, 0.95)), mouth=dict(up=(435, 434, 1.12, 50), far=(435, 526, 0.91), near=(435, 381, 0.93)),
             blush_R=dict(up=(340, 340, 1, 46), far=(340, 430, 1), near=(340, 303, 0.85)), blush_L=dict(up=(527, 527, 1, 46), far=(527, 600, 0.8), near=(527, 474, 1)),
             ear_R=dict(up=(250, 262, 0.8, 26), far=(250, 292, 1), near=(250, 280, 0.6)), ear_L=dict(up=(626, 630, 1, 10), far=(626, 640, 1), near=(626, 598, 1)),
             bow_head_L_earring_far=dict(far=(616, 618, 1), near=(616, 596, 1)), bow_head_L_earring=dict(far=(616, 618, 1), near=(616, 596, 1)))


def drawn(pid, side, x, y):
    """How far a point of this part has moved in the drawing, in rig units."""
    px, py = x * S + TX, y * S + TY
    name = "hair" if pid in ("hair_bangs", "face_shade_fringe", "hair_rim_R", "hair_rim_L") else next((k for k in ("eye_R", "eye_L", "brow_R", "brow_L") if pid.startswith(k)), None)
    name = name or ("face" if pid.startswith("face_") else None)
    if name:
        f = FIT[side][name]
        at = [np.clip(py - 80.5, 0, f.shape[1] - 1), np.clip(px - 150.5, 0, f.shape[2] - 1)]
        return [nd.map_coordinates(f[i], at, order=1) / S for i in (0, 1)]
    spot = next((v for k, v in SPOTS.items() if pid.startswith(k)), None)
    if not spot or side not in spot:
        return [0 * x, 0 * y]
    a, b, wide, *rise = spot[side]
    return [(b - a + (px - a) * (wide - 1)) / S, 0 * y - sum(rise) / S]


# Looking up follows claude-look-up.png, and its jaw the outline in claude-look-up-15.png, the same picture with a rounder, slightly higher chin.
# Everything below is in pixels of the drawings, for the slider's ends; between them the parts travel in proportion.
NOD = {-30: -1, -15: -0.62, -7: -0.32, 0: 0, 7: 0.27, 15: 0.55, 30: 1}
MID, WIDE = 433, 373
CHIN = dict(up=677, down=750)
# Looking down, per part: (from y, to y, height kept). Hair and crown: where these heights go.
PITCH = dict(crown=121, hair=([104, 173, 333, 505, 653], [115, 266, 446, 592, 716]), eye=(500, 583, 0.86), brow=(410, 515, 0.85), nose=(555, 649, 1), mouth_closed=(612, 689, 1),
             mouth=(612, 689, 0.9), blush=(550, 628, 1), ear=(500, 486, 1), flower=(300, 322, 1), arc=13)
EYES = dict(up=(500, 452, 1), down=PITCH["eye"])
# The outline of her face, right half, in face widths from the middle of the chin line (x right, y down), from the temple to the chin.
CHEEK = dict(up=[(0.42, -0.95), (0.484, -0.72), (0.45, -0.46), (0.383, -0.306), (0.367, -0.252), (0.339, -0.198), (0.287, -0.147)],
             down=[(0.42, -0.95), (0.475, -0.72), (0.472, -0.56), (0.43, -0.39), (0.33, -0.235)])
JAW = dict(up=[(0.287, -0.147), (0.215, -0.094), (0.147, -0.055), (0.094, -0.032), (0.054, -0.015), (0.019, -0.003), (0, 0)],
           down=[(0.33, -0.235), (0.205, -0.118), (0.09, -0.036), (0.028, -0.004), (0, 0)])


def curve(points, n=240):
    t, _ = interpolate.splprep(np.array(points, float).T, s=0, k=min(3, len(points) - 1))
    return np.array(interpolate.splev(np.linspace(0, 1, n), t)).T


def along(points, n):
    """n points evenly spaced along a line."""
    d = np.r_[0, np.cumsum(np.hypot(*np.diff(points, axis=0).T))]
    return np.array([np.interp(np.linspace(0, d[-1], n), d, points[:, i]) for i in (0, 1)]).T


def front_outline():
    """Half the front face's outline, temple to chin, as (half width, y)."""
    a = np.asarray(Image.open(SRC / "parts/face_base.png").convert("RGBA"))[..., 3] > 128
    b = next(p for p in rig["parts"] if p["id"] == "face_base")["bounds"]
    rows = [(np.ptp(np.flatnonzero(r)) / 2 * b["w"] * S / a.shape[1], b["y"] * S + TY + i * b["h"] * S / a.shape[0]) for i, r in enumerate(a) if r.any()]
    return np.array([(0.0, 0.0)] + rows)[1:]


def halves(shape, chin):
    """The front outline and the wanted one as matching points: line to line, corner to corner."""
    front = front_outline()
    front = front[front[:, 1] > chin_front() - 0.95 * WIDE * 0.75]
    at = max(i for i in range(len(front)) if front[i, 0] >= CHEEK[shape][-1][0] * WIDE)
    a = np.vstack([along(front[:at + 1], 14), along(np.vstack([front[at:], [(0, chin_front())]]), 12)[1:]])
    cheek = curve(CHEEK[shape]) * WIDE + (0, chin)
    cheek = cheek[cheek[:, 1] >= front[0, 1] + EYES[shape][1] - 500]
    return a, np.vstack([along(cheek, 14), along(curve(JAW[shape]) * WIDE + (0, chin), 12)[1:]])


def face_map(shape, chin):
    """Her front face carried onto another outline, smooth in between. No second face, so no switch."""
    a, b = halves(shape, chin)
    eye = EYES[shape]
    inside = np.array([(x, y) for x in (0, 60, 120) for y in (420, 500)], float)
    a, b = np.vstack([a, inside]), np.vstack([b, [(x, (y - eye[0]) * eye[2] + eye[1]) for x, y in inside]])
    both = lambda p: np.vstack([p + (MID, 0), p * (-1, 1) + (MID, 0)])
    a, b = both(a), both(b)
    _, one = np.unique(a.round(1), axis=0, return_index=True)
    return interpolate.RBFInterpolator(a[one], (b - a)[one], kernel="thin_plate_spline", smoothing=2)


def chin_front():
    return front_outline()[-1, 1]


def face_moves(px, py, p):
    d = FACE["up" if p > 0 else "down"](np.c_[np.clip(px, 240, 626).ravel(), np.clip(py, 300, 720).ravel()]) * abs(p)
    return d[:, 0].reshape(px.shape), d[:, 1].reshape(px.shape)


def bow(pid, px, py, k):
    """How far looking down carries a point."""
    line = lambda xs, ys: np.interp(py, xs, ys) - py + np.where(py < xs[0], py - xs[0], 0) + np.where(py > xs[-1], py - xs[-1], 0)
    if re.match(r"hair_(bangs|low|rim|cover|flap)|face_shade_fringe", pid):
        return 0 * px, line(*PITCH["hair"]) * k
    if re.match(r"back_hair|hair_(back|side)", pid):
        return 0 * px, line([104, 640], [PITCH["crown"], 640]) * k
    name = next((n for n in ("eye", "brow", "nose", "mouth_closed", "mouth", "blush", "ear") if pid.startswith(n)), None)
    name = name or ("ear" if "earring" in pid else "flower" if re.match(r"headdress|bow_head", pid) else None)
    if not name:
        return 0 * px, 0 * py
    a, b, tall = PITCH[name]
    u = np.clip((px - MID) / 190, -1.1, 1.1)  # level lines bend like the hoops of a barrel
    bend = PITCH["arc"] * (0.3 - u * u) if name in ("eye", "brow") else 0
    return 0 * px, ((py - a) * (tall - 1) + b - a + bend) * k


# The same strands in her front hair and in the pack's drawing of it from above, in half pixels of the drawings from (170, 99).
STRANDS = np.array([
    (530, 28, 540, 30), (510, 165, 540, 288), (440, 120, 482, 265), (572, 122, 598, 268), (425, 67, 462, 195), (598, 70, 617, 196), (260, 150, 292, 262), (180, 260, 224, 352), (75, 450, 122, 505),
    (700, 110, 722, 235), (800, 220, 832, 360), (880, 350, 902, 500), (925, 520, 942, 620), (330, 205, 382, 335), (250, 310, 307, 435), (205, 430, 262, 540), (183, 600, 237, 680), (192, 772, 243, 833),
    (340, 490, 396, 605), (421, 747, 463, 862), (493, 798, 526, 899), (567, 811, 597, 910), (583, 755, 614, 868), (652, 440, 684, 580), (833, 695, 851, 798), (710, 240, 732, 395), (780, 370, 800, 525),
    (815, 480, 830, 610), (295, 966, 349, 1018), (323, 1105, 357, 1121), (240, 1123, 263, 1117), (152, 1085, 158, 1057), (205, 905, 261, 965), (165, 1025, 208, 1030), (80, 890, 114, 895),
    (743, 948, 757, 1005), (745, 1002, 759, 1055), (875, 965, 899, 972), (12, 600, 17, 590), (30, 420, 40, 400), (100, 250, 102, 230), (240, 95, 252, 85), (25, 760, 62, 810), (50, 890, 87, 890),
    (760, 75, 762, 70), (960, 280, 952, 245), (1026, 540, 1022, 440), (942, 690, 956, 720)], float)


def strands():
    """Where a point of the drawing from above lies on her front hair."""
    a, b = (STRANDS[:, i:i + 2] / 2 + (170, 99) for i in (2, 0))
    return interpolate.RBFInterpolator(a, b - a, kernel="thin_plate_spline", smoothing=20)


def move(pid, x, y, right, up):
    side = "far" if right > 0 else "near"
    k = np.interp(abs(right), [0, 10, 20, 30], SHARE[side])
    px, py, p = x * S + TX, y * S + TY, NOD[up]
    if pid == "neck_shade":  # it follows the chin up, but stays on the neck when she turns
        return 0 * x, np.full(x.shape, (chin_front() - CHIN["up"]) * (1 - max(p, 0)) / S)
    if pid.startswith("hair_low"):  # first laid on the front hair, strand on strand, then moved with it; far down it opens to its own shape
        lay = STRAND(np.c_[px.ravel(), py.ravel()]).reshape(*px.shape, 2)
        own = np.interp(py, [103, 240, 408, 556, 667], [104, 173, 333, 505, 653]) + np.minimum(py - 103, 0) + np.maximum(py - 667, 0) - py
        lay += (np.dstack([0 * px, own]) - lay) * np.interp(-p, [0.32, 1], [0, 1])
        dx, dy = bow("hair_low", px, py + lay[..., 1], max(-p, 0))
        ax, ay = drawn("hair_bangs", side, x + lay[..., 0] / S, y + lay[..., 1] / S)
        return (dx + lay[..., 0]) / S + ax * k, (dy + lay[..., 1]) / S + ay * k
    if pid.startswith("face_") and pid != "face_shade_fringe" and p:
        dx, dy = (d / S for d in face_moves(px, py, p))
    elif p > 0:  # the hair in front of the flower rises with the lock it belongs to
        dx, dy = (0 * x, drawn("hair_bangs", "up", np.full(x.shape, (625 - TX) / S), y)[1]) if pid in ("hair_cover", "hair_flap") else drawn(pid, "up", x, y)
        dx, dy = dx * p, dy * p
    else:
        dx, dy = (d / S for d in bow(pid, px, py, -p))
    if pid in ("hair_cover", "hair_flap"):  # drawn in place; it slides in from her head
        return dx - 130 / S * (1 - k if side == "far" else 1), dy
    ax, ay = drawn(pid, side, x, y)
    return dx + ax * k, dy + ay * k


EDGE = [(560, 176), (628, 190), (650, 221), (666, 249), (688, 299), (700, 349), (708, 399), (708, 440), (706, 470), (702, 512), (686, 541), (682, 562), (672, 584), (640, 592), (560, 592)]


def add(name, z, im, box, **more):
    """box: x, y, w, h in pixels of the drawing."""
    im.save(OUT / "parts" / f"{name}.png")
    x, y, w, h = box
    rig["parts"].append(dict(id=name, name=name, nameZh=name, group="hair", zIndex=z, pivot=[CX, CY], meshCols=12, meshRows=12, src=f"parts/{name}.png", role="hair_bangs",
                             bounds=dict(x=(x - TX) / S, y=(y - TY) / S, w=w / S, h=h / S), visible=True, opacity=1, **more))


def cover():
    """On the flower-far side her hair passes in front of the flower: the drawn hair edge, and a mask that hides what is behind it."""
    box = (550, 170, 200, 450)
    shape = Image.new("L", (800, 1800))
    ImageDraw.Draw(shape).polygon([((x - 550) * 4, (y - 170) * 4) for x, y in EDGE], fill=255)
    shape = shape.resize((400, 900), Image.LANCZOS)
    # At the bottom of the stack, or a tap on her face would land on it.
    inside = shape.filter(ImageFilter.MinFilter(5))
    add("hair_cover", -1, Image.merge("RGBA", [Image.new("L", inside.size, 255)] * 3 + [inside]), box, maskOnly=True)
    art = Image.open(DRAWING).convert("RGB").crop((550, 170, 750, 620)).resize((400, 900), Image.LANCZOS)
    full = np.asarray(shape)
    in_from_right = np.cumsum((full > 128)[:, ::-1], axis=1)[:, ::-1] / 2  # only a strip along the edge, or it passes over her eye
    c = np.asarray(art).astype(float)
    is_hair = nd.gaussian_filter((c[..., 0] - c[..., 2] > 0.42 * c[..., 0] + 6).astype(float), 1)  # not the bow, skin or paper beside it
    y = 170 + np.arange(900)[:, None] / 2
    ends = np.clip((y - 208) / 25, 0, 1) * np.clip((560 - y) / 45, 0, 1)
    art.putalpha(Image.fromarray((full * np.clip((30 - in_from_right) / 14, 0, 1) * np.clip(is_hair * 2 - 0.8, 0, 1) * ends).astype(np.uint8)))
    add("hair_flap", 52.5, art, box, clipBy="face_base", clipInvert=True, angleOpacity=dict(x=dict(fadeInStart=1, fadeInEnd=7)))
    for p in rig["parts"]:
        if re.match(r"headdress|bow_head_L_tassel|ear_L", p["id"]):
            p.update(clipBy="hair_cover", clipInvert=True)
        if p["id"].startswith("blush"):
            p["clipBy"] = "face_base"


def rims(a=None, b=None, name="hair_rim", z=48.05, more={}):
    """Turned, one side of the front hair's heavy outline lies inside her head. Paint that side over with the hair next to it."""
    hair = next(p for p in rig["parts"] if p["id"] == "hair_bangs")
    if a is None:
        a, b = np.asarray(Image.open(SRC / hair["src"]).convert("RGBA")).astype(float), hair["bounds"]
    k = a.shape[1] / b["w"] / S  # texture pixels to a drawing pixel
    full = a[..., 3] > 128
    full = np.maximum.accumulate(full, 1) & np.maximum.accumulate(full[:, ::-1], 1)[:, ::-1]  # the outer edge only, not the gaps of the fringe
    solid = np.pad(full, 1)
    deep = nd.distance_transform_edt(solid)[1:-1, 1:-1] / k
    _, near = nd.distance_transform_edt((deep < 9) | (a[..., 3] < 250), return_indices=True)
    y, x = np.mgrid[0:a.shape[0], 0:a.shape[1]] / k + np.array([b["y"] * S + TY, b["x"] * S + TX])[:, None, None]
    c = a[near[0], near[1], :3]
    line = np.clip(1.6 - deep, 0, 1)[..., None] * 0.55
    c = c * (1 - line) + np.array([140, 52, 24]) * line
    band = np.clip((10 - deep) / 3, 0, 1) * a[..., 3] * np.clip((440 - y) / 70, 0, 1)
    for turned, keep, fade_in in (("R", np.clip((425 - x) / 30, 0, 1), dict(fadeInStart=1, fadeInEnd=8)), ("L", np.clip((x - 441) / 30, 0, 1), dict(fadeOutStart=-8, fadeOutEnd=-1))):
        im = Image.fromarray(np.dstack([c, band * keep]).clip(0, 255).astype(np.uint8), "RGBA")
        add(f"{name}_{turned}", z, im, (b["x"] * S + TX, b["y"] * S + TY, b["w"] * S, b["h"] * S), angleOpacity=dict(x=fade_in, **more))


def looks():
    """What only shows when she looks up or down: the shadow of her head on the neck, and the top of her head."""
    up = lambda a, b: dict(angleOpacity=dict(y=dict(minOpacity=0, maxOpacity=1, fadeInStart=a, fadeInEnd=b)))
    # The body's neck ends in an arc behind the front chin. Raise its shoulders to a straight end, or gaps show under the lifted jaw; the head throws its shadow on it.
    body = next(p for p in rig["parts"] if p["id"] == "body_inner")
    t = np.asarray(Image.open(SRC / body["src"]).convert("RGBA")).copy()
    full = round(((666 - TY) / S - body["bounds"]["y"]) * S / (body["bounds"]["h"] * S) * t.shape[0])
    t[2:full] = np.where(t[2:full, :, 3:] > 250, t[2:full], t[full])
    Image.fromarray(t, "RGBA").save(OUT / body["src"])
    a = np.zeros((260, 276, 4), np.uint8)  # reaches up behind the jaw, or its top edge shows when she also turns
    y, x = np.mgrid[0:260, 0:276] / 2.0
    a[..., :3] = (186, 98, 104)
    edge = 80 - 38 * ((x - 65) / 66) ** 2
    a[..., 3] = 80 * np.clip((edge - y) / 6, 0, 1) * np.clip(np.minimum(x - 5, 133 - x) / 2, 0, 1)
    add("neck_shade", 6.05, Image.fromarray(a, "RGBA"), (370, CHIN["up"] - 56, 138, 130), clipBy="body_inner", **up(3, 20))
    # The pack's own drawing of her crown from above, in the colour of the front hair. It lies on the front hair, line on line, and fades in.
    low, front = (Image.open(SRC / f"parts/{f}.png").convert("RGBA") for f in ("hair_low_clean", "hair_bangs"))
    pick = lambda im: np.asarray(im)[..., :3][(np.asarray(im)[..., 3] > 250) & (np.asarray(im)[..., :3].sum(2) > 330)]
    gain = pick(front).mean(0) / pick(low).mean(0)
    c = np.asarray(low).astype(float)
    c[..., :3] *= gain
    down = dict(minOpacity=0, maxOpacity=1, fadeOutStart=-5, fadeOutEnd=-1)
    add("hair_low", 48.02, Image.fromarray(c.clip(0, 255).astype(np.uint8), "RGBA"), (170, 99, 519, 568),
        angleOpacity=dict(y=down))
    rims(c, dict(x=(170 - TX) / S, y=(99 - TY) / S, w=519 / S, h=568 / S), "hair_low_rim", 48.06, dict(y=down))
    s = Image.new("RGBA", (400, 240), (128, 48, 58, 0))
    ImageDraw.Draw(s).polygon([(40, 0), (360, 0), (290, 110), (200, 160), (110, 110)], fill=(128, 48, 58, 95))
    add("chin_shade", 15.9, s.filter(ImageFilter.GaussianBlur(9)), (MID - 100, 690, 200, 120), angleOpacity=dict(y=dict(minOpacity=0, maxOpacity=1, fadeOutStart=-16, fadeOutEnd=-2)))


def deformer(part):
    b = part["bounds"]
    cols, rows = (min(16, max(2, round(b[k] / (18 if part["id"].startswith("hair_low") else 25)))) for k in "wh")
    y, x = np.meshgrid(np.linspace(b["y"], b["y"] + b["h"], rows + 1), np.linspace(b["x"], b["x"] + b["w"], cols + 1), indexing="ij")
    forms = []
    for up in KEYS[1]:
        for right in KEYS[0]:
            dx, dy = move(part["id"], x, y, right, up)
            across, down = np.diff(x + dx, axis=1), np.diff(y + dy, axis=0)
            assert across.min() > 0 and down.min() > 0, f"{part['id']} folds over itself at {right}, {up}"
            forms.append(dict(dx=np.round(dx, 2).ravel().tolist(), dy=np.round(dy, 2).ravel().tolist()))
    return dict(id=f"turn_{part['id']}", parts=[part["id"]], bounds=b, lattice=[cols, rows],
                keyforms=dict(axes=["ParamAngleX", "ParamAngleY"], keys=KEYS, forms=forms, interpolation="extended"))


def shadow(name, z, alpha, x, y, fade_in=None):
    """A soft shadow lying on the face: multiplied on, cut off at the face's edge. x differs a hair for each: the app moves overlays with equal meshes as one."""
    h, w = alpha.shape
    rgba = np.dstack([np.full((h, w, 3), SHADE), alpha * 255]).round().astype(np.uint8)
    Image.fromarray(rgba, "RGBA").save(OUT / "parts" / f"{name}.png")
    part = dict(id=name, name=name, nameZh=name, group="face", zIndex=z, pivot=[CX, CY], meshCols=20, meshRows=20, src=f"parts/{name}.png",
                bounds=dict(x=x + z / 1000, y=y, w=w / 2, h=h / 2), visible=True, opacity=1, clipBy="face_base", blend="multiply")
    if fade_in:
        part["angleOpacity"] = dict(x=fade_in)
    rig["parts"].append(part)


def shadows():
    b = next(p for p in rig["parts"] if p["id"] == "face_base")["bounds"]
    w, h = round(b["w"] * 2), round(b["h"] * 2)  # two pixels to a rig unit is plenty for something soft
    y, x = np.mgrid[0:h, 0:w] / 2
    x, y = x + b["x"], y + b["y"]
    hair = next(p for p in rig["parts"] if p["id"] == "hair_bangs")
    art = Image.open(SRC / hair["src"]).convert("RGBA").getchannel("A")
    k = hair["bounds"]
    art = art.resize((round(k["w"] * 2), round(k["h"] * 2)), Image.LANCZOS)
    sheet = Image.new("L", (w, h))
    sheet.paste(art, (round((k["x"] - b["x"]) * 2), round((k["y"] - b["y"] + 13) * 2)))
    shadow("face_shade_fringe", 16.3, np.asarray(sheet.filter(ImageFilter.GaussianBlur(5))) / 255 * 0.55, b["x"], b["y"])
    # The side she turns away from the light, from the cheek back to the ear, and under the jaw.
    for side, name, turned in ((-1, "R", dict(fadeInStart=2, fadeInEnd=26)), (1, "L", dict(fadeOutStart=-26, fadeOutEnd=-2))):
        edge = np.clip(((x - CX) * side - 38 + (y - 560) * 0.22) / 70, 0, 1)
        shadow(f"face_shade_{name}", 16.4 if side < 0 else 16.5, edge * edge * (3 - 2 * edge) * 0.6, b["x"], b["y"], turned)


rig = json.loads((SRC / "rig.json").read_text(encoding="utf-8"))
rig["parts"] = [p for p in rig["parts"] if not POSE_ONLY.match(p["id"])]
for p in rig["parts"]:
    if not p["id"].startswith("bow_head_L_earring"):
        p.pop("angleOpacity", None)
shutil.rmtree(OUT, ignore_errors=True)
shutil.copytree(SRC, OUT)
shadows()
cover()
rims()
looks()
STRAND = strands()
FACE = dict(up=face_map("up", CHIN["up"]), down=face_map("down", CHIN["down"]))
rig["parts"].sort(key=lambda p: p["zIndex"])
moving = [p for p in rig["parts"] if p["group"] in ("hair", "head", "face")]
rig["head9Axis"] = dict(version=1, parallaxScale=0, deformers=[])
rig["deformers"] = [deformer(p) for p in moving]
rig["head9Axis"].pop("deformers")
(OUT / "rig.json").write_text(json.dumps(rig, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
pack = json.loads((OUT / "pack.json").read_text(encoding="utf-8"))
pack["nodUp"] = 3  # the slider's end is only a slight tilt, so the app's small nods up must go further
(OUT / "pack.json").write_text(json.dumps(pack, ensure_ascii=False, indent=2), encoding="utf-8")
with (OUT / "LICENSE.md").open("a", encoding="utf-8") as f:
    f.write("\n## Changes / 改动说明\n\nHead turn rebuilt by tools/rig_claude_turns.py: new motion for every head part, three soft face shadows added, a strip of hair from a new drawing added, the shadows on neck and collar newly drawn, the top of the neck in body_inner squared off, hair_low_clean recoloured to the front hair, other pose-only drawings left out. Source: https://github.com/Sonata1015/aigirls-live2d-usmodels/tree/main/characters/claude\n")
print(len(rig["parts"]), "parts,", len(moving), "on the head")
