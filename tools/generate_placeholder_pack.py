#!/usr/bin/env python3
"""
Generate a complete 512x512 aligned placeholder character pack and visual
calibration sheets for the `keyboard-companion` module specification.

Outputs:
  <out_dir>/template_placeholder/
    - manifest.json
    - body.webp
    - eye_white.webp
    - pupil_l.webp
    - pupil_r.webp
    - expr_blink.webp
    - expr_angry.webp
    - expr_shy.webp
    - hand_l.webp
    - hand_r.webp
    - particle.webp
  <out_dir>/previews/
    - guide_overlay.png     (512x512 grid + normalized anchor crosshairs + safe zone)
    - preview_sheet.png     (4-state composite + active elastic-arm strike simulation)
    - layer_breakdown.png   (all 10 individual layers on checkerboard backgrounds)
"""

from __future__ import annotations

import json
import math
import os
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

CANVAS = 512
SS = 2  # 2x supersampling for crisp anti-aliased vector shapes
SC = CANVAS * SS

# Palette for the neutral chibi anime placeholder template
OUTLINE = (58, 44, 52, 255)
HAIR_DARK = (118, 134, 178, 255)
HAIR_SHADOW = (92, 106, 148, 255)
HAIR_HIGHLIGHT = (166, 182, 224, 255)
SKIN = (255, 232, 218, 255)
SKIN_SHADOW = (242, 204, 188, 255)
BLUSH = (255, 148, 168, 170)
BLUSH_STRONG = (255, 122, 152, 220)
SHIRT = (246, 248, 254, 255)
SHIRT_TRIM = (128, 152, 218, 255)
RIBBON = (255, 142, 164, 255)
WHITE = (255, 255, 255, 255)
IRIS_MAIN = (72, 108, 198, 255)
IRIS_DARK = (38, 56, 118, 255)
IRIS_LIGHT = (146, 196, 255, 255)
SWEAT_BLUE = (123, 200, 255, 230)
STAR_GOLD = (255, 208, 86, 255)
STAR_OUTLINE = (224, 152, 34, 255)
STAR_HIGHLIGHT = (255, 246, 196, 255)

# Normalized (0..1) manifest configuration — single source of truth
MANIFEST = {
    "schemaVersion": 1,
    "id": "template_placeholder",
    "name": "示例占位角色",
    "author": "keyboard-companion",
    "version": "1.0.0",
    "canvasSize": CANVAS,
    "display": {
        "baseSizeDp": 68,
        "anchorY": 0.80,
        "defaultDarkOutlineColor": "#DCE4F5",
        "supportsDarkOutlineBoost": False,
    },
    "layers": {
        "body": "body.webp",
        "eyeWhite": "eye_white.webp",
        "pupilLeft": "pupil_l.webp",
        "pupilRight": "pupil_r.webp",
        "exprBlink": "expr_blink.webp",
        "exprAngry": "expr_angry.webp",
        "exprShy": "expr_shy.webp",
        "handLeft": "hand_l.webp",
        "handRight": "hand_r.webp",
        "particle": "particle.webp",
    },
    "anchors": {
        "eyeLeft": {
            "x": 0.38,
            "y": 0.49,
            "maxShiftX": 0.024,
            "maxShiftY": 0.020,
            "clipRx": 0.068,
            "clipRy": 0.072,
        },
        "eyeRight": {
            "x": 0.62,
            "y": 0.49,
            "maxShiftX": 0.024,
            "maxShiftY": 0.020,
            "clipRx": 0.068,
            "clipRy": 0.072,
        },
        "shoulderLeft": {"x": 0.34, "y": 0.72},
        "shoulderRight": {"x": 0.66, "y": 0.72},
        "handRestLeft": {"x": 0.34, "y": 0.86, "pivotX": 0.34, "pivotY": 0.83, "drawSizeScale": 1.0},
        "handRestRight": {"x": 0.66, "y": 0.86, "pivotX": 0.66, "pivotY": 0.83, "drawSizeScale": 1.0},
        "sweatOriginLeft": {"x": 0.19, "y": 0.35},
        "sweatOriginRight": {"x": 0.81, "y": 0.35},
        "comboAnchor": {"x": 0.10, "y": 0.24},
    },
    "arm": {
        "leftColor": "#FFE8DA",
        "rightColor": "#FFE8DA",
        "leftSleeveColor": "#F6F8FE",
        "rightSleeveColor": "#F6F8FE",
        "outlineColor": "#3A2C34",
        "strokeDp": 7.0,
        "outlineWidthDp": 1.4,
        "restLengthDp": 24.0,
    },
    "particles": {
        "primaryTint": "#FFD056",
        "secondaryTint": "#8AB4FF",
        "sizeDp": 14.0,
        "useOriginalColors": True,
    },
    "expressions": {
        "hideBaseEyesOnBlink": True,
        "hideBaseEyesOnAngry": True,
        "hideBaseEyesOnShy": False,
        "hideArmsOnShy": True,
    },
}


def px(norm: float) -> float:
    return norm * SC


def new_ss() -> tuple[Image.Image, ImageDraw.ImageDraw]:
    img = Image.new("RGBA", (SC, SC), (0, 0, 0, 0))
    return img, ImageDraw.Draw(img)


def finalize(img: Image.Image) -> Image.Image:
    return img.resize((CANVAS, CANVAS), Image.Resampling.LANCZOS)


def draw_rounded_poly_outline(draw: ImageDraw.ImageDraw, pts, fill, outline, width):
    draw.polygon(pts, fill=fill)
    if outline and width > 0:
        draw.line(pts + [pts[0]], fill=outline, width=width, joint="curve")


def draw_star(draw: ImageDraw.ImageDraw, cx, cy, outer_r, inner_r, points=4, fill=STAR_GOLD, outline=STAR_OUTLINE, width=6):
    verts = []
    for i in range(points * 2):
        angle = -math.pi / 2 + i * math.pi / points
        r = outer_r if i % 2 == 0 else inner_r
        verts.append((cx + math.cos(angle) * r, cy + math.sin(angle) * r))
    draw.polygon(verts, fill=fill)
    if outline and width > 0:
        draw.line(verts + [verts[0]], fill=outline, width=width, joint="curve")


def make_body() -> Image.Image:
    img, d = new_ss()
    ow = int(10 * SS / 2)  # ~10px at 2x = 5px on 512 canvas

    # Back hair silhouette
    d.ellipse([px(0.16), px(0.14), px(0.84), px(0.73)], fill=HAIR_SHADOW, outline=OUTLINE, width=ow)
    # Cute side hair tails / bob flares
    d.polygon(
        [(px(0.18), px(0.45)), (px(0.13), px(0.70)), (px(0.28), px(0.68)), (px(0.25), px(0.46))],
        fill=HAIR_SHADOW,
    )
    d.line([(px(0.18), px(0.45)), (px(0.13), px(0.70)), (px(0.28), px(0.68))], fill=OUTLINE, width=ow, joint="curve")
    d.polygon(
        [(px(0.82), px(0.45)), (px(0.87), px(0.70)), (px(0.72), px(0.68)), (px(0.75), px(0.46))],
        fill=HAIR_SHADOW,
    )
    d.line([(px(0.82), px(0.45)), (px(0.87), px(0.70)), (px(0.72), px(0.68))], fill=OUTLINE, width=ow, joint="curve")

    # Small ahoge (top hair tuft)
    d.arc([px(0.45), px(0.05), px(0.58), px(0.20)], start=165, end=330, fill=OUTLINE, width=ow * 2 + 4)
    d.arc([px(0.45), px(0.05), px(0.58), px(0.20)], start=168, end=325, fill=HAIR_DARK, width=ow + 6)

    # Torso / sailor-collar chibi cape sitting cleanly at y = 0.80
    torso_pts = [
        (px(0.32), px(0.66)),
        (px(0.68), px(0.66)),
        (px(0.75), px(0.80)),
        (px(0.25), px(0.80)),
    ]
    draw_rounded_poly_outline(d, torso_pts, SHIRT, OUTLINE, ow)
    # Sailor collar V-shape
    d.polygon(
        [(px(0.35), px(0.66)), (px(0.65), px(0.66)), (px(0.50), px(0.77))],
        fill=SHIRT_TRIM,
        outline=OUTLINE,
        width=max(2, ow - 3),
    )
    # Small bow ribbon
    d.polygon([(px(0.50), px(0.725)), (px(0.43), px(0.70)), (px(0.43), px(0.75))], fill=RIBBON, outline=OUTLINE, width=max(2, ow - 4))
    d.polygon([(px(0.50), px(0.725)), (px(0.57), px(0.70)), (px(0.57), px(0.75))], fill=RIBBON, outline=OUTLINE, width=max(2, ow - 4))
    d.ellipse([px(0.48), px(0.705), px(0.52), px(0.745)], fill=RIBBON, outline=OUTLINE, width=max(2, ow - 4))

    # Head / Face oval
    d.ellipse([px(0.23), px(0.24), px(0.77), px(0.68)], fill=SKIN, outline=OUTLINE, width=ow)

    # Soft cheek blush (subtle base)
    blush_layer, bd = new_ss()
    bd.ellipse([px(0.28), px(0.54), px(0.36), px(0.585)], fill=BLUSH)
    bd.ellipse([px(0.64), px(0.54), px(0.72), px(0.585)], fill=BLUSH)
    img = Image.alpha_composite(img, blush_layer)
    d = ImageDraw.Draw(img)

    # Tiny neutral cat/chibi smile mouth
    d.arc([px(0.46), px(0.575), px(0.50), px(0.605)], start=10, end=170, fill=OUTLINE, width=max(3, ow - 3))
    d.arc([px(0.50), px(0.575), px(0.54), px(0.605)], start=10, end=170, fill=OUTLINE, width=max(3, ow - 3))

    # Top & front hair bangs as one seamless polygon (no overlapping X seams)
    d.pieslice([px(0.18), px(0.14), px(0.82), px(0.54)], start=180, end=360, fill=HAIR_DARK)
    d.rectangle([px(0.185), px(0.29), px(0.815), px(0.35)], fill=HAIR_DARK)
    zigzag = [
        (px(0.185), px(0.34)),
        (px(0.23), px(0.50)),
        (px(0.29), px(0.35)),
        (px(0.34), px(0.43)),
        (px(0.40), px(0.34)),
        (px(0.47), px(0.44)),
        (px(0.52), px(0.34)),
        (px(0.56), px(0.42)),
        (px(0.62), px(0.34)),
        (px(0.67), px(0.43)),
        (px(0.72), px(0.35)),
        (px(0.77), px(0.50)),
        (px(0.815), px(0.34)),
    ]
    bang_poly = [(px(0.185), px(0.30))] + zigzag + [(px(0.815), px(0.30))]
    d.polygon(bang_poly, fill=HAIR_DARK)
    # Outer crown outline only on top arc
    d.arc([px(0.18), px(0.14), px(0.82), px(0.54)], start=180, end=360, fill=OUTLINE, width=ow)
    # Single crisp bottom zigzag edge
    d.line(zigzag, fill=OUTLINE, width=max(3, ow - 2), joint="curve")

    # Hair gloss band
    d.arc([px(0.27), px(0.21), px(0.73), px(0.40)], start=205, end=335, fill=HAIR_HIGHLIGHT, width=16)

    # Small decorative hair clip on left bang
    d.rounded_rectangle([px(0.26), px(0.33), px(0.34), px(0.36)], radius=10, fill=RIBBON, outline=OUTLINE, width=max(2, ow - 4))

    return finalize(img)


def make_eye_white() -> Image.Image:
    img, d = new_ss()
    ow = 7
    for key in ("eyeLeft", "eyeRight"):
        a = MANIFEST["anchors"][key]
        cx, cy = px(a["x"]), px(a["y"])
        rx, ry = px(a["clipRx"]), px(a["clipRy"])
        d.ellipse([cx - rx, cy - ry, cx + rx, cy + ry], fill=WHITE)
        # Upper thick anime lash line
        d.arc([cx - rx * 1.08, cy - ry * 1.02, cx + rx * 1.08, cy + ry * 0.90], start=192, end=348, fill=OUTLINE, width=ow * 2 + 2)
        # Subtle lower rim
        d.arc([cx - rx * 0.85, cy - ry * 0.85, cx + rx * 0.85, cy + ry * 0.98], start=35, end=145, fill=(130, 114, 122, 180), width=4)
    return finalize(img)


def make_pupil(anchor_key: str) -> Image.Image:
    img, d = new_ss()
    a = MANIFEST["anchors"][anchor_key]
    cx, cy = px(a["x"]), px(a["y"])
    rx = px(0.042)
    ry = px(0.052)

    # Outer iris
    d.ellipse([cx - rx, cy - ry, cx + rx, cy + ry], fill=IRIS_MAIN, outline=IRIS_DARK, width=5)
    # Upper shadow crescent
    d.pieslice([cx - rx, cy - ry, cx + rx, cy + ry * 0.5], start=180, end=360, fill=IRIS_DARK)
    # Lower bright bounce light
    d.ellipse([cx - rx * 0.65, cy + ry * 0.12, cx + rx * 0.65, cy + ry * 0.80], fill=IRIS_LIGHT)
    # Core dark pupil
    d.ellipse([cx - rx * 0.42, cy - ry * 0.36, cx + rx * 0.42, cy + ry * 0.36], fill=IRIS_DARK)
    # Two anime catchlights
    d.ellipse([cx - rx * 0.58, cy - ry * 0.62, cx - rx * 0.08, cy - ry * 0.16], fill=WHITE)
    d.ellipse([cx + rx * 0.18, cy + ry * 0.18, cx + rx * 0.44, cy + ry * 0.42], fill=WHITE)
    return finalize(img)


def make_expr_blink() -> Image.Image:
    img, d = new_ss()
    ow = 14
    for key in ("eyeLeft", "eyeRight"):
        a = MANIFEST["anchors"][key]
        cx, cy = px(a["x"]), px(a["y"])
        rx = px(0.068)
        d.arc([cx - rx, cy - px(0.032), cx + rx, cy + px(0.028)], start=16, end=164, fill=OUTLINE, width=ow)
        # Tiny outer lash flick
        sign = -1 if key == "eyeLeft" else 1
        d.line([(cx + sign * rx * 0.92, cy + px(0.008)), (cx + sign * rx * 1.15, cy - px(0.010))], fill=OUTLINE, width=10)
    return finalize(img)


def make_expr_angry() -> Image.Image:
    img, d = new_ss()
    ow = 9
    for idx, key in enumerate(("eyeLeft", "eyeRight")):
        sign = -1 if idx == 0 else 1
        a = MANIFEST["anchors"][key]
        cx, cy = px(a["x"]), px(a["y"])
        rx, ry = px(0.065), px(0.056)

        # Narrowed sclera + sharp smaller pupil
        d.ellipse([cx - rx, cy - ry * 0.72, cx + rx, cy + ry * 0.92], fill=WHITE, outline=OUTLINE, width=ow - 2)
        prx, pry = px(0.030), px(0.038)
        d.ellipse([cx - prx, cy - pry * 0.6 + px(0.008), cx + prx, cy + pry + px(0.008)], fill=IRIS_MAIN, outline=IRIS_DARK, width=4)
        d.ellipse([cx - prx * 0.4, cy - pry * 0.1 + px(0.006), cx + prx * 0.4, cy + pry * 0.5 + px(0.006)], fill=IRIS_DARK)

        # Skin lid wedge covering upper inner eye corner (padded slightly to avoid white slivers)
        if sign == -1:
            lid_pts = [(cx - rx * 1.20, cy - ry * 1.25), (cx + rx * 1.20, cy - ry * 1.25), (cx + rx * 1.20, cy + px(0.008)), (cx - rx * 1.20, cy - px(0.028))]
            brow_start = (cx - rx * 1.05, cy - px(0.036))
            brow_end = (cx + rx * 1.05, cy + px(0.006))
        else:
            lid_pts = [(cx - rx * 1.20, cy - ry * 1.25), (cx + rx * 1.20, cy - ry * 1.25), (cx + rx * 1.20, cy - px(0.028)), (cx - rx * 1.20, cy + px(0.008))]
            brow_start = (cx + rx * 1.05, cy - px(0.036))
            brow_end = (cx - rx * 1.05, cy + px(0.006))
        d.polygon(lid_pts, fill=SKIN)
        d.line([brow_start, brow_end], fill=OUTLINE, width=15)

    # Classic anime anger vein mark on top-right hair
    vx, vy = px(0.77), px(0.24)
    s = px(0.030)
    d.arc([vx - s * 1.5, vy - s * 1.5, vx - s * 0.1, vy - s * 0.1], start=0, end=90, fill=(242, 74, 92, 255), width=10)
    d.arc([vx + s * 0.1, vy - s * 1.5, vx + s * 1.5, vy - s * 0.1], start=90, end=180, fill=(242, 74, 92, 255), width=10)
    d.arc([vx - s * 1.5, vy + s * 0.1, vx - s * 0.1, vy + s * 1.5], start=270, end=360, fill=(242, 74, 92, 255), width=10)
    d.arc([vx + s * 0.1, vy + s * 0.1, vx + s * 1.5, vy + s * 1.5], start=180, end=270, fill=(242, 74, 92, 255), width=10)
    return finalize(img)


def make_expr_shy() -> Image.Image:
    """Optional shy overlay: stronger rosy blush + cute hands raised over eyes."""
    img, d = new_ss()
    # Stronger blush ovals
    blush_layer, bd = new_ss()
    bd.ellipse([px(0.26), px(0.525), px(0.39), px(0.59)], fill=BLUSH_STRONG)
    bd.ellipse([px(0.61), px(0.525), px(0.74), px(0.59)], fill=BLUSH_STRONG)
    for cx_n in (0.30, 0.325, 0.35, 0.65, 0.675, 0.70):
        bd.line([(px(cx_n), px(0.545)), (px(cx_n - 0.012), px(0.575))], fill=(255, 92, 128, 220), width=5)
    img = Image.alpha_composite(img, blush_layer)
    d = ImageDraw.Draw(img)

    # Stylized arms rising seamlessly from bottom cape edge (y=0.79) up to cover eye anchors
    for is_right in (False, True):
        sign = 1 if is_right else -1
        eye_a = MANIFEST["anchors"]["eyeRight" if is_right else "eyeLeft"]
        sx = px(0.33 if not is_right else 0.67)
        sy = px(0.79)
        ex = px(eye_a["x"] + sign * 0.002)
        ey = px(eye_a["y"] - 0.004)
        # Sleeve outline polygon with rounded ends
        dx, dy = ex - sx, ey - sy
        length = math.hypot(dx, dy)
        nx, ny = -dy / length, dx / length
        hw = px(0.045)
        sleeve = [
            (sx + nx * hw, sy + ny * hw),
            (sx - nx * hw, sy - ny * hw),
            (ex - nx * (hw * 0.85), ey - ny * (hw * 0.85)),
            (ex + nx * (hw * 0.85), ey + ny * (hw * 0.85)),
        ]
        draw_rounded_poly_outline(d, sleeve, SHIRT, OUTLINE, 8)
        # Larger rounded mitten fully covering the eye white + upper lash
        hrx, hry = px(0.078), px(0.074)
        d.ellipse([ex - hrx, ey - hry, ex + hrx, ey + hry], fill=SKIN, outline=OUTLINE, width=8)
    return finalize(img)


def make_hand(anchor_key: str, is_right: bool) -> Image.Image:
    """
    Aligned 512x512 hand sprite positioned right at its resting anchor,
    pointing straight downward (+Y) with wrist pivot at (pivotX, pivotY).
    """
    img, d = new_ss()
    a = MANIFEST["anchors"][anchor_key]
    pvx, pvy = px(a["pivotX"]), px(a["pivotY"])
    cx, cy = px(a["x"]), px(a["y"])

    ow = 8
    # Sleeve cuff collar right around wrist pivot
    d.rounded_rectangle([pvx - px(0.044), pvy - px(0.032), pvx + px(0.044), pvy + px(0.014)], radius=18, fill=SHIRT, outline=OUTLINE, width=ow)
    # Main rounded chibi mitten palm extending downward (+Y)
    d.ellipse([cx - px(0.048), cy - px(0.038), cx + px(0.048), cy + px(0.056)], fill=SKIN, outline=OUTLINE, width=ow)
    # Cute inward thumb
    tx_sign = -1 if is_right else 1
    d.ellipse(
        [cx + tx_sign * px(0.022) - px(0.024), cy - px(0.010), cx + tx_sign * px(0.022) + px(0.024), cy + px(0.034)],
        fill=SKIN,
        outline=OUTLINE,
        width=ow - 1,
    )
    # Clean inner palm crease
    d.ellipse([cx - px(0.038), cy - px(0.026), cx + px(0.038), cy + px(0.042)], fill=SKIN)
    d.arc([cx - px(0.022), cy + px(0.002), cx + px(0.022), cy + px(0.032)], start=20, end=160, fill=SKIN_SHADOW, width=5)
    return finalize(img)


def make_particle() -> Image.Image:
    """Centered 512x512 sparkle/star particle replacing cat paw prints."""
    img, d = new_ss()
    cx, cy = px(0.5), px(0.5)
    draw_star(d, cx, cy, outer_r=px(0.32), inner_r=px(0.11), points=4, fill=STAR_GOLD, outline=STAR_OUTLINE, width=18)
    # Tiny inner bright core
    draw_star(d, cx, cy, outer_r=px(0.14), inner_r=px(0.05), points=4, fill=STAR_HIGHLIGHT, outline=None, width=0)
    # Two micro accent dots
    d.ellipse([px(0.70), px(0.18), px(0.80), px(0.28)], fill=STAR_GOLD, outline=STAR_OUTLINE, width=8)
    d.ellipse([px(0.19), px(0.72), px(0.27), px(0.80)], fill=STAR_HIGHLIGHT, outline=STAR_OUTLINE, width=7)
    return finalize(img)


def checkerboard(size: tuple[int, int], tile: int = 16) -> Image.Image:
    w, h = size
    bg = Image.new("RGBA", (w, h), (235, 238, 245, 255))
    d = ImageDraw.Draw(bg)
    alt = (218, 222, 232, 255)
    for y in range(0, h, tile):
        for x in range(0, w, tile):
            if ((x // tile) + (y // tile)) % 2 == 1:
                d.rectangle([x, y, x + tile - 1, y + tile - 1], fill=alt)
    return bg


def sample_quad_bezier(p0, p1, p2, steps=24):
    pts = []
    for i in range(steps + 1):
        t = i / steps
        mt = 1.0 - t
        x = mt * mt * p0[0] + 2 * mt * t * p1[0] + t * t * p2[0]
        y = mt * mt * p0[1] + 2 * mt * t * p1[1] + t * t * p2[1]
        pts.append((x, y))
    return pts


def composite_state(layers: dict[str, Image.Image], state: str, gaze=(0.0, 0.0), strike_target=None) -> Image.Image:
    base = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
    anchors = MANIFEST["anchors"]

    # Draw curved Bezier whip arm demo when simulating strike
    if strike_target is not None:
        arm_layer = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
        ad = ImageDraw.Draw(arm_layer)
        sh = anchors["shoulderRight"]
        sx, sy = sh["x"] * CANVAS, sh["y"] * CANVAS
        tx, ty = strike_target
        ctrl = ((sx + tx) * 0.5 + 34, (sy + ty) * 0.5 - 6)
        pts = sample_quad_bezier((sx, sy), ctrl, (tx, ty), steps=28)
        ad.line(pts, fill=OUTLINE, width=30, joint="curve")
        ad.line(pts, fill=SKIN, width=20, joint="curve")
        base = Image.alpha_composite(base, arm_layer)

    # Rest hands behind body/torso edge when not shy
    if state != "shy":
        base = Image.alpha_composite(base, layers["handLeft"])
        if strike_target is None:
            base = Image.alpha_composite(base, layers["handRight"])

    base = Image.alpha_composite(base, layers["body"])

    if state in ("normal", "strike"):
        base = Image.alpha_composite(base, layers["eyeWhite"])
        for pkey, akey in (("pupilLeft", "eyeLeft"), ("pupilRight", "eyeRight")):
            a = anchors[akey]
            dx = int(gaze[0] * a["maxShiftX"] * CANVAS)
            dy = int(gaze[1] * a["maxShiftY"] * CANVAS)
            mask = Image.new("L", (CANVAS, CANVAS), 0)
            md = ImageDraw.Draw(mask)
            cx, cy = a["x"] * CANVAS, a["y"] * CANVAS
            rx, ry = a["clipRx"] * CANVAS, a["clipRy"] * CANVAS
            md.ellipse([cx - rx, cy - ry, cx + rx, cy + ry], fill=255)
            shifted = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
            shifted.alpha_composite(layers[pkey], (dx, dy))
            clipped = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
            clipped.paste(shifted, (0, 0), mask)
            base = Image.alpha_composite(base, clipped)

    if state == "blink":
        base = Image.alpha_composite(base, layers["exprBlink"])
    elif state == "angry":
        base = Image.alpha_composite(base, layers["exprAngry"])
    elif state == "shy":
        base = Image.alpha_composite(base, layers["exprShy"])

    if strike_target is not None:
        a = anchors["handRestRight"]
        sh = anchors["shoulderRight"]
        sx, sy = sh["x"] * CANVAS, sh["y"] * CANVAS
        tx, ty = strike_target
        ctrl = ((sx + tx) * 0.5 + 34, (sy + ty) * 0.5 - 6)
        # Tangent at t=1 points from control point to tip
        angle_deg = math.degrees(math.atan2(ty - ctrl[1], tx - ctrl[0])) - 90.0
        piv_x, piv_y = int(a["pivotX"] * CANVAS), int(a["pivotY"] * CANVAS)
        hand_crop = Image.new("RGBA", (220, 220), (0, 0, 0, 0))
        hand_crop.alpha_composite(layers["handRight"], (110 - piv_x, 110 - piv_y))
        rotated = hand_crop.rotate(-angle_deg, resample=Image.Resampling.BICUBIC)
        base.alpha_composite(rotated, (int(tx) - 110, int(ty) - 110))

        fx = ImageDraw.Draw(base)
        sx0, sy0 = anchors["sweatOriginLeft"]["x"] * CANVAS, anchors["sweatOriginLeft"]["y"] * CANVAS
        fx.polygon([(sx0, sy0 - 16), (sx0 + 11, sy0 + 4), (sx0, sy0 + 14), (sx0 - 11, sy0 + 4)], fill=SWEAT_BLUE, outline=OUTLINE, width=2)
        pt = layers["particle"].resize((54, 54), Image.Resampling.LANCZOS)
        base.alpha_composite(pt, (int(tx) - 52, int(ty) - 52))

    return base


def get_font(size: int) -> ImageFont.FreeTypeFont | ImageFont.ImageFont:
    candidates = [
        "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
        "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf",
    ]
    for path in candidates:
        if os.path.exists(path):
            return ImageFont.truetype(path, size)
    return ImageFont.load_default()


def make_guide_overlay(layers: dict[str, Image.Image]) -> Image.Image:
    bg = checkerboard((CANVAS, CANVAS), tile=16)
    comp = composite_state(layers, "normal")
    bg = Image.alpha_composite(bg, comp)
    d = ImageDraw.Draw(bg)

    # 10% normalized grid
    for i in range(1, 10):
        pos = int(i * 0.1 * CANVAS)
        color = (70, 120, 220, 85) if i != 5 else (230, 70, 90, 120)
        d.line([(pos, 0), (pos, CANVAS)], fill=color, width=1)
        d.line([(0, pos), (CANVAS, pos)], fill=color, width=1)

    # Safe margin box (12%..88%)
    d.rectangle([int(0.12 * CANVAS), int(0.06 * CANVAS), int(0.88 * CANVAS), int(0.92 * CANVAS)], outline=(42, 160, 102, 200), width=2)

    # Anchor Y resting line (keyboardPane.top = 0.80)
    ay = int(MANIFEST["display"]["anchorY"] * CANVAS)
    d.line([(0, ay), (CANVAS, ay)], fill=(238, 120, 30, 235), width=3)
    font = get_font(11)
    ay_label = "anchorY = 0.80 (kb top)"
    tb = d.textbbox((0, 0), ay_label, font=font)
    d.rectangle([6, ay - 20, 6 + (tb[2] - tb[0]) + 10, ay - 2], fill=(238, 120, 30, 230))
    d.text((11, ay - 18), ay_label, fill=(255, 255, 255, 255), font=font)

    # Anchor crosshairs with exact measured pill boxes
    markers = [
        ("eyeLeft", (220, 48, 84, 255), (-68, -28)),
        ("eyeRight", (220, 48, 84, 255), (-6, -28)),
        ("shoulderLeft", (40, 118, 220, 255), (-118, -10)),
        ("shoulderRight", (40, 118, 220, 255), (10, -10)),
        ("handRestLeft", (142, 68, 173, 255), (-82, 24)),
        ("handRestRight", (142, 68, 173, 255), (-60, 24)),
        ("sweatOriginLeft", (24, 168, 224, 255), (-66, -24)),
        ("comboAnchor", (240, 140, 24, 255), (10, -8)),
    ]
    for name, color, (ox, oy) in markers:
        a = MANIFEST["anchors"][name]
        x, y = int(a["x"] * CANVAS), int(a["y"] * CANVAS)
        d.line([(x - 10, y), (x + 10, y)], fill=color, width=2)
        d.line([(x, y - 10), (x, y + 10)], fill=color, width=2)
        d.ellipse([x - 3, y - 3, x + 3, y + 3], fill=color)
        label = f"{name} ({a['x']:.2f},{a['y']:.2f})"
        tb = d.textbbox((0, 0), label, font=font)
        tw, th = tb[2] - tb[0], tb[3] - tb[1]
        lx = max(4, min(CANVAS - tw - 12, x + ox))
        ly = max(4, min(CANVAS - th - 8, y + oy))
        d.rectangle([lx, ly, lx + tw + 8, ly + th + 6], fill=(255, 255, 255, 232), outline=color, width=1)
        d.text((lx + 4, ly + 2), label, fill=color, font=font)

    return bg


def make_preview_sheet(layers: dict[str, Image.Image]) -> Image.Image:
    card = 300
    pad = 24
    title_h = 54
    cols = 5
    w = pad + cols * (card + pad)
    h = title_h + card + 48
    sheet = Image.new("RGBA", (w, h), (247, 249, 252, 255))
    d = ImageDraw.Draw(sheet)
    title_font = get_font(20)
    label_font = get_font(14)
    d.text((pad, 16), "keyboard-companion 512x512 Placeholder Pack — Runtime States", fill=(30, 36, 48, 255), font=title_font)

    specs = [
        ("NORMAL (idle)", "normal", (0.0, 0.0), None),
        ("BLINK", "blink", (0.0, 0.0), None),
        ("ANGRY_DELETE", "angry", (0.0, 0.0), None),
        ("PASSWORD_SHY", "shy", (0.0, 0.0), None),
        ("STRIKE + GAZE", "strike", (0.85, 0.85), (412, 462)),
    ]
    for i, (label, state, gaze, target) in enumerate(specs):
        x0 = pad + i * (card + pad)
        y0 = title_h
        bg = checkerboard((card, card), tile=15)
        comp = composite_state(layers, state, gaze=gaze, strike_target=target).resize((card, card), Image.Resampling.LANCZOS)
        bg = Image.alpha_composite(bg, comp)
        sheet.alpha_composite(bg, (x0, y0))
        d.rectangle([x0, y0, x0 + card, y0 + card], outline=(205, 212, 224, 255), width=2)
        d.line([(x0, y0 + int(card * 0.80)), (x0 + card, y0 + int(card * 0.80))], fill=(238, 120, 30, 140), width=1)
        d.text((x0 + 6, y0 + card + 10), label, fill=(45, 52, 66, 255), font=label_font)
    return sheet


def make_layer_breakdown(layers: dict[str, Image.Image]) -> Image.Image:
    cell = 180
    pad = 18
    title_h = 50
    cols = 5
    rows = 2
    w = pad + cols * (cell + pad)
    h = title_h + rows * (cell + 34 + pad)
    sheet = Image.new("RGBA", (w, h), (247, 249, 252, 255))
    d = ImageDraw.Draw(sheet)
    title_font = get_font(18)
    label_font = get_font(13)
    d.text((pad, 14), "Individual 512x512 Transparent Layers (Aligned Origin)", fill=(30, 36, 48, 255), font=title_font)

    order = [
        ("body", "body.webp"),
        ("eyeWhite", "eye_white.webp"),
        ("pupilLeft", "pupil_l.webp"),
        ("pupilRight", "pupil_r.webp"),
        ("exprBlink", "expr_blink.webp"),
        ("exprAngry", "expr_angry.webp"),
        ("exprShy", "expr_shy.webp"),
        ("handLeft", "hand_l.webp"),
        ("handRight", "hand_r.webp"),
        ("particle", "particle.webp"),
    ]
    for idx, (key, fname) in enumerate(order):
        r, c = divmod(idx, cols)
        x0 = pad + c * (cell + pad)
        y0 = title_h + r * (cell + 34 + pad)
        bg = checkerboard((cell, cell), tile=12)
        thumb = layers[key].resize((cell, cell), Image.Resampling.LANCZOS)
        bg = Image.alpha_composite(bg, thumb)
        sheet.alpha_composite(bg, (x0, y0))
        d.rectangle([x0, y0, x0 + cell, y0 + cell], outline=(205, 212, 224, 255), width=2)
        d.text((x0 + 4, y0 + cell + 6), fname, fill=(45, 52, 66, 255), font=label_font)
    return sheet


def main():
    out_root = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("./out")
    pack_dir = out_root / "template_placeholder"
    prev_dir = out_root / "previews"
    pack_dir.mkdir(parents=True, exist_ok=True)
    prev_dir.mkdir(parents=True, exist_ok=True)

    layers = {
        "body": make_body(),
        "eyeWhite": make_eye_white(),
        "pupilLeft": make_pupil("eyeLeft"),
        "pupilRight": make_pupil("eyeRight"),
        "exprBlink": make_expr_blink(),
        "exprAngry": make_expr_angry(),
        "exprShy": make_expr_shy(),
        "handLeft": make_hand("handRestLeft", is_right=False),
        "handRight": make_hand("handRestRight", is_right=True),
        "particle": make_particle(),
    }

    # Save manifest.json
    manifest_path = pack_dir / "manifest.json"
    manifest_path.write_text(json.dumps(MANIFEST, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    # Save all 10 WebP layers (lossless RGBA for razor-sharp anime lineart)
    total_bytes = 0
    for key, fname in MANIFEST["layers"].items():
        path = pack_dir / fname
        layers[key].save(path, format="WEBP", lossless=True, method=6)
        size = path.stat().st_size
        total_bytes += size
        print(f"wrote {path} ({size:,} bytes)")

    # Save calibration guide & preview sheets
    guide = make_guide_overlay(layers)
    guide.save(prev_dir / "guide_overlay.png")
    preview = make_preview_sheet(layers)
    preview.save(prev_dir / "preview_sheet.png")
    breakdown = make_layer_breakdown(layers)
    breakdown.save(prev_dir / "layer_breakdown.png")

    print(f"\nTotal WebP pack size: {total_bytes:,} bytes ({total_bytes / 1024:.1f} KiB)")
    print(f"Previews saved in: {prev_dir}")


if __name__ == "__main__":
    main()
