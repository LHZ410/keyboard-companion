#!/usr/bin/env python3
"""
Builds the 11-layer 512x512 lossless transparent WebP character pack for `tsubasa` (翼)
from the generated chibi base art (`tsubasa_chibi_base`) and feather particle art
(`tsubasa_feather_particle`), matching keyboard-companion manifest.json v1 (+ optional `foreground`).
"""

from __future__ import annotations

import json
import math
import os
import sys
from collections import deque
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

CANVAS = 512
SS = 2
SC = CANVAS * SS

# Source art paths (can also be overridden via argv)
DEFAULT_BASE = "/home/antigravity/.gemini/jetski/brain/v1/default/jetski_remote_agents_3p_devbox/17d0236a-72f5-4c8f-a304-d9efd0b1fcf0/tsubasa_chibi_base_1798810608408.jpg"
DEFAULT_FEATHER = "/home/antigravity/.gemini/jetski/brain/v1/default/jetski_remote_agents_3p_devbox/17d0236a-72f5-4c8f-a304-d9efd0b1fcf0/tsubasa_feather_particle_1798810650918.jpg"

# Character palette sampled directly from tsubasa_chibi_base
OUTLINE = (58, 36, 26, 255)          # #3A241A
GLASSES_COL = (84, 52, 38, 255)      # #543426
SKIN = (252, 226, 201, 255)          # #FCE2C9
SKIN_SHADOW = (232, 192, 162, 255)
BLUSH_STRONG = (244, 134, 130, 205)
SLEEVE_BROWN = (124, 71, 40, 255)    # #7C4728
SLEEVE_LIGHT = (146, 86, 50, 255)
CORAL_VEST = (241, 148, 133, 255)    # #F19485
IRIS_DARK = (61, 32, 22, 255)
IRIS_MID = (142, 86, 44, 255)
IRIS_LIGHT = (212, 144, 78, 255)
WHITE = (255, 255, 255, 255)
SWEAT_BLUE = (123, 200, 255, 232)

# Exact measured source geometry on 1024x1024 base image
SRC_W, SRC_H = 1024, 1024
SRC_BBOX_TOP = 75
SRC_BBOX_BOT = 949
SRC_CENTER_X = 512

# Target placement on 512x512 canvas so top ~= 0.06 and flat bottom == anchorY (0.80)
ANCHOR_Y_NORM = 0.80
TARGET_TOP_NORM = 0.06
SRC_SCALE = ((ANCHOR_Y_NORM - TARGET_TOP_NORM) * CANVAS) / (SRC_BBOX_BOT - SRC_BBOX_TOP)
TARGET_TOP_PX = TARGET_TOP_NORM * CANVAS
TARGET_CX_PX = 0.50 * CANVAS


def src_to_canvas(sx: float, sy: float) -> tuple[float, float]:
    cx = TARGET_CX_PX + (sx - SRC_CENTER_X) * SRC_SCALE
    cy = TARGET_TOP_PX + (sy - SRC_BBOX_TOP) * SRC_SCALE
    return cx, cy


def src_norm_to_canvas_norm(snx: float, sny: float) -> tuple[float, float]:
    cx, cy = src_to_canvas(snx * SRC_W, sny * SRC_H)
    return round(cx / CANVAS, 4), round(cy / CANVAS, 4)


def s_len(src_norm: float) -> float:
    return round((src_norm * SRC_W * SRC_SCALE) / CANVAS, 4)


# Compute exact normalized coordinates on the 512x512 artboard!
EYE_L_X, EYE_L_Y = src_norm_to_canvas_norm(0.388, 0.478)
EYE_R_X, EYE_R_Y = src_norm_to_canvas_norm(0.612, 0.478)
SH_L_X, SH_L_Y = src_norm_to_canvas_norm(0.285, 0.840)
SH_R_X, SH_R_Y = src_norm_to_canvas_norm(0.715, 0.840)
HAND_L_X, HAND_L_Y = SH_L_X, 0.870
HAND_R_X, HAND_R_Y = SH_R_X, 0.870
SWEAT_L_X, SWEAT_L_Y = src_norm_to_canvas_norm(0.180, 0.310)
SWEAT_R_X, SWEAT_R_Y = src_norm_to_canvas_norm(0.820, 0.310)

MANIFEST = {
    "schemaVersion": 1,
    "id": "tsubasa",
    "name": "翼",
    "author": "LHZ410 / keyboard-companion",
    "version": "1.0.0",
    "canvasSize": CANVAS,
    "display": {
        "baseSizeDp": 72,
        "anchorY": ANCHOR_Y_NORM,
        "defaultDarkOutlineColor": "#F2DFC8",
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
        "foreground": "foreground.webp",
        "handLeft": "hand_l.webp",
        "handRight": "hand_r.webp",
        "particle": "particle.webp",
    },
    "anchors": {
        "eyeLeft": {
            "x": EYE_L_X,
            "y": EYE_L_Y,
            "maxShiftX": 0.015,
            "maxShiftY": 0.012,
            "clipRx": s_len(0.062),
            "clipRy": s_len(0.050),
        },
        "eyeRight": {
            "x": EYE_R_X,
            "y": EYE_R_Y,
            "maxShiftX": 0.015,
            "maxShiftY": 0.012,
            "clipRx": s_len(0.062),
            "clipRy": s_len(0.050),
        },
        "shoulderLeft": {"x": SH_L_X, "y": SH_L_Y},
        "shoulderRight": {"x": SH_R_X, "y": SH_R_Y},
        "handRestLeft": {"x": HAND_L_X, "y": HAND_L_Y, "pivotX": HAND_L_X, "pivotY": 0.835, "drawSizeScale": 1.0},
        "handRestRight": {"x": HAND_R_X, "y": HAND_R_Y, "pivotX": HAND_R_X, "pivotY": 0.835, "drawSizeScale": 1.0},
        "sweatOriginLeft": {"x": SWEAT_L_X, "y": SWEAT_L_Y},
        "sweatOriginRight": {"x": SWEAT_R_X, "y": SWEAT_R_Y},
        "comboAnchor": {"x": 0.14, "y": 0.22},
    },
    "arm": {
        "leftColor": "#7C4728",
        "rightColor": "#7C4728",
        "leftSleeveColor": "#7C4728",
        "rightSleeveColor": "#7C4728",
        "outlineColor": "#3A241A",
        "strokeDp": 7.6,
        "outlineWidthDp": 1.4,
        "restLengthDp": 24.0,
    },
    "particles": {
        "primaryTint": "#FFF7E2",
        "secondaryTint": "#F5D06A",
        "sizeDp": 18.0,
        "useOriginalColors": True,
    },
    "expressions": {
        "hideBaseEyesOnBlink": True,
        "hideBaseEyesOnAngry": True,
        "hideBaseEyesOnShy": False,
        "hideArmsOnShy": True,
    },
}


def flood_remove_white_bg(rgb_img: Image.Image, threshold: int = 236, soft: int = 18) -> Image.Image:
    """
    Flood-fills connected near-white background starting from all image borders.
    Preserves interior white pixels (like eye sclera and cream highlights).
    """
    rgba = rgb_img.convert("RGBA")
    w, h = rgba.size
    px = rgba.load()
    visited = [[False] * w for _ in range(h)]
    q = deque()

    def is_bg_candidate(r, g, b):
        return r >= threshold and g >= threshold and b >= threshold

    for x in range(w):
        for y in (0, h - 1):
            r, g, b, _ = px[x, y]
            if is_bg_candidate(r, g, b) and not visited[y][x]:
                visited[y][x] = True
                q.append((x, y))
    for y in range(h):
        for x in (0, w - 1):
            r, g, b, _ = px[x, y]
            if is_bg_candidate(r, g, b) and not visited[y][x]:
                visited[y][x] = True
                q.append((x, y))

    while q:
        cx, cy = q.popleft()
        px[cx, cy] = (255, 255, 255, 0)
        for nx, ny in ((cx + 1, cy), (cx - 1, cy), (cx, cy + 1), (cx, cy - 1)):
            if 0 <= nx < w and 0 <= ny < h and not visited[ny][nx]:
                r, g, b, _ = px[nx, ny]
                if is_bg_candidate(r, g, b):
                    visited[ny][nx] = True
                    q.append((nx, ny))

    # Anti-alias 1px fringe pixels directly touching transparent background
    edge_updates = []
    for y in range(1, h - 1):
        for x in range(1, w - 1):
            r, g, b, a = px[x, y]
            if a == 0:
                continue
            lum = (r + g + b) / 3.0
            if lum > threshold - soft:
                touches_bg = (
                    px[x - 1, y][3] == 0
                    or px[x + 1, y][3] == 0
                    or px[x, y - 1][3] == 0
                    or px[x, y + 1][3] == 0
                )
                if touches_bg:
                    alpha = int(max(0, min(255, (threshold + 6 - lum) / (soft + 6) * 255)))
                    edge_updates.append((x, y, (r, g, b, alpha)))
    for x, y, val in edge_updates:
        px[x, y] = val
    return rgba


def place_source_on_canvas(src_rgba: Image.Image) -> Image.Image:
    out = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
    new_w = int(round(SRC_W * SRC_SCALE))
    new_h = int(round(SRC_H * SRC_SCALE))
    resized = src_rgba.resize((new_w, new_h), Image.Resampling.LANCZOS)
    ox = int(round(TARGET_CX_PX - SRC_CENTER_X * SRC_SCALE))
    oy = int(round(TARGET_TOP_PX - SRC_BBOX_TOP * SRC_SCALE))
    out.alpha_composite(resized, (ox, oy))
    return out


def extract_src_iris(src_rgb: Image.Image, center_norm: tuple[float, float], rx_norm: float, ry_norm: float) -> Image.Image:
    """
    Extracts the original amber-brown anime iris directly from the 1024x1024 base image
    using a crisp feathered oval mask, then places it onto the aligned 512x512 canvas.
    """
    mask = Image.new("L", (SRC_W, SRC_H), 0)
    md = ImageDraw.Draw(mask)
    cx, cy = center_norm[0] * SRC_W, center_norm[1] * SRC_H
    rx, ry = rx_norm * SRC_W, ry_norm * SRC_H
    md.ellipse([cx - rx, cy - ry, cx + rx, cy + ry], fill=255)
    mask = mask.filter(ImageFilter.GaussianBlur(radius=1.2))
    layer = Image.new("RGBA", (SRC_W, SRC_H), (0, 0, 0, 0))
    layer.paste(src_rgb.convert("RGBA"), (0, 0), mask)
    return place_source_on_canvas(layer)


def make_body_clean(src_no_bg: Image.Image) -> Image.Image:
    """
    Places the cleaned chibi character onto 512x512 and paints clean flat skin tone
    inside ONLY the two eye openings (keeping hair, lashes, blush, braid, and clothes intact).
    """
    work = src_no_bg.copy()
    d = ImageDraw.Draw(work)
    # Cover interior of both eyes with matching skin tone so blink/angry never leaks old pupils
    for cx_n, cy_n, rx_n, ry_n in (
        (0.388, 0.478, 0.062, 0.050),
        (0.612, 0.478, 0.062, 0.050),
    ):
        cx, cy = cx_n * SRC_W, cy_n * SRC_H
        rx, ry = rx_n * SRC_W, ry_n * SRC_H
        d.ellipse([cx - rx, cy - ry, cx + rx, cy + ry], fill=SKIN)
    return place_source_on_canvas(work)


def make_eye_white(src_rgb: Image.Image) -> Image.Image:
    """
    Pure bright white sclera ovals positioned inside the exact eye openings,
    preserving crisp warm dark-brown upper eyelashes from the base art.
    """
    img = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    anchors = MANIFEST["anchors"]
    for key in ("eyeLeft", "eyeRight"):
        a = anchors[key]
        cx, cy = a["x"] * CANVAS, a["y"] * CANVAS
        rx, ry = a["clipRx"] * CANVAS, a["clipRy"] * CANVAS
        d.ellipse([cx - rx, cy - ry, cx + rx, cy + ry], fill=WHITE)
    return img


def make_expr_blink() -> Image.Image:
    img = Image.new("RGBA", (SC, SC), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    for key in ("eyeLeft", "eyeRight"):
        a = MANIFEST["anchors"][key]
        cx, cy = a["x"] * SC, a["y"] * SC
        rx = a["clipRx"] * SC * 1.05
        ry = a["clipRy"] * SC * 0.65
        sign = -1 if key == "eyeLeft" else 1
        # Soft skin backing erasing upper open eye lashes inside glasses
        d.ellipse([cx - rx * 1.02, cy - ry * 1.55, cx + rx * 1.02, cy + ry * 1.45], fill=SKIN)
        # Cute happy-sleepy closed eyelash curve
        d.arc([cx - rx * 0.92, cy - ry * 0.55, cx + rx * 0.92, cy + ry * 0.58], start=15, end=165, fill=OUTLINE, width=13)
        # Tiny outer lash flick
        d.line([(cx + sign * rx * 0.84, cy + ry * 0.16), (cx + sign * rx * 1.08, cy - ry * 0.08)], fill=OUTLINE, width=9)
    return img.resize((CANVAS, CANVAS), Image.Resampling.LANCZOS)


def make_expr_angry() -> Image.Image:
    img = Image.new("RGBA", (SC, SC), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    for idx, key in enumerate(("eyeLeft", "eyeRight")):
        sign = -1 if idx == 0 else 1
        a = MANIFEST["anchors"][key]
        cx, cy = a["x"] * SC, a["y"] * SC
        rx = a["clipRx"] * SC
        ry = a["clipRy"] * SC

        # Clear eye zone with skin fill first
        d.ellipse([cx - rx * 1.08, cy - ry * 1.15, cx + rx * 1.08, cy + ry * 1.10], fill=SKIN)
        # Narrowed glare eye white
        d.ellipse([cx - rx * 0.92, cy - ry * 0.56, cx + rx * 0.92, cy + ry * 0.82], fill=WHITE, outline=OUTLINE, width=6)
        # Sharp smaller amber iris
        irx, iry = rx * 0.48, ry * 0.62
        d.ellipse([cx - irx, cy - iry * 0.45 + 6, cx + irx, cy + iry + 6], fill=IRIS_MID, outline=IRIS_DARK, width=5)
        d.ellipse([cx - irx * 0.46, cy - iry * 0.1 + 8, cx + irx * 0.46, cy + iry * 0.58 + 8], fill=IRIS_DARK)
        d.ellipse([cx - irx * 0.42, cy - iry * 0.30 + 6, cx - irx * 0.08, cy + 4], fill=WHITE)

        # Slanted upper eyelid wedge + crisp angry brow
        if sign == -1:
            lid = [(cx - rx * 1.15, cy - ry * 1.25), (cx + rx * 1.15, cy - ry * 1.25), (cx + rx * 1.15, cy + ry * 0.05), (cx - rx * 1.15, cy - ry * 0.52)]
            b0, b1 = (cx - rx * 0.98, cy - ry * 0.62), (cx + rx * 0.98, cy + ry * 0.04)
        else:
            lid = [(cx - rx * 1.15, cy - ry * 1.25), (cx + rx * 1.15, cy - ry * 1.25), (cx + rx * 1.15, cy - ry * 0.52), (cx - rx * 1.15, cy + ry * 0.05)]
            b0, b1 = (cx + rx * 0.98, cy - ry * 0.62), (cx - rx * 0.98, cy + ry * 0.04)
        d.polygon(lid, fill=SKIN)
        d.line([b0, b1], fill=OUTLINE, width=13)

    # Classic anime anger mark on upper-right hair (viewer's right)
    vx, vy = 0.72 * SC, 0.24 * SC
    s = 22
    col = (238, 72, 86, 255)
    d.arc([vx - s * 1.5, vy - s * 1.5, vx - s * 0.1, vy - s * 0.1], start=0, end=90, fill=col, width=9)
    d.arc([vx + s * 0.1, vy - s * 1.5, vx + s * 1.5, vy - s * 0.1], start=90, end=180, fill=col, width=9)
    d.arc([vx - s * 1.5, vy + s * 0.1, vx - s * 0.1, vy + s * 1.5], start=270, end=360, fill=col, width=9)
    d.arc([vx + s * 0.1, vy + s * 0.1, vx + s * 1.5, vy + s * 1.5], start=180, end=270, fill=col, width=9)
    return img.resize((CANVAS, CANVAS), Image.Resampling.LANCZOS)


def make_foreground_glasses() -> Image.Image:
    """
    Crisp round thin dark-brown eyeglasses placed on the optional `foreground` layer
    so tracked pupils slide naturally *behind* the lenses and password shy hands cover *outside*.
    """
    img = Image.new("RGBA", (SC, SC), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)

    # Map source glasses circle centers/radii into SC coords
    lcx, lcy = src_to_canvas(0.386 * SRC_W, 0.485 * SRC_H)
    rcx, rcy = src_to_canvas(0.614 * SRC_W, 0.485 * SRC_H)
    rx = 0.081 * SRC_W * SRC_SCALE * SS
    ry = 0.077 * SRC_H * SRC_SCALE * SS
    lcx *= SS; lcy *= SS; rcx *= SS; rcy *= SS
    mid_x = (lcx + rcx) * 0.5
    mid_y = (lcy + rcy) * 0.5

    # Soft subtle lens sheen inside glass (barely visible translucent white glint)
    glint_layer = Image.new("RGBA", (SC, SC), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glint_layer)
    for cx, cy in ((lcx, lcy), (rcx, rcy)):
        gd.ellipse([cx - rx, cy - ry, cx + rx, cy + ry], fill=(255, 252, 248, 22))
        gd.arc([cx - rx * 0.80, cy - ry * 0.80, cx + rx * 0.80, cy + ry * 0.80], start=210, end=250, fill=(255, 255, 255, 130), width=7)
    img = Image.alpha_composite(img, glint_layer)
    d = ImageDraw.Draw(img)

    rim_w = 10
    # Left & right round frames
    d.ellipse([lcx - rx, lcy - ry, lcx + rx, lcy + ry], outline=GLASSES_COL, width=rim_w)
    d.ellipse([rcx - rx, rcy - ry, rcx + rx, rcy + ry], outline=GLASSES_COL, width=rim_w)
    # Bridge arc between lenses
    bw = (rcx - rx) - (lcx + rx) + 12
    d.arc([mid_x - bw * 0.55, mid_y - 26, mid_x + bw * 0.55, mid_y + 20], start=195, end=345, fill=GLASSES_COL, width=rim_w)
    # Outer temples toward ears
    d.line([(lcx - rx + 2, lcy - 10), (lcx - rx - 22, lcy - 12)], fill=GLASSES_COL, width=rim_w + 1)
    d.line([(rcx + rx - 2, rcy - 10), (rcx + rx + 22, rcy - 12)], fill=GLASSES_COL, width=rim_w + 1)

    return img.resize((CANVAS, CANVAS), Image.Resampling.LANCZOS)


def draw_poly_outline(draw: ImageDraw.ImageDraw, pts, fill, outline, width):
    draw.polygon(pts, fill=fill)
    if outline and width > 0:
        draw.line(pts + [pts[0]], fill=outline, width=width, joint="curve")


def make_expr_shy() -> Image.Image:
    """
    Raised brown sweater sleeves + soft chibi hands covering OUTSIDE the round glasses!
    """
    img = Image.new("RGBA", (SC, SC), (0, 0, 0, 0))
    # Stronger rosy shy blush on lower cheeks
    blush = Image.new("RGBA", (SC, SC), (0, 0, 0, 0))
    bd = ImageDraw.Draw(blush)
    for cx_n in (0.36, 0.64):
        cx, cy = cx_n * SC, 0.49 * SC
        bd.ellipse([cx - 56, cy - 26, cx + 56, cy + 26], fill=BLUSH_STRONG)
    img = Image.alpha_composite(img, blush)
    d = ImageDraw.Draw(img)

    anchors = MANIFEST["anchors"]
    for is_right in (False, True):
        eye = anchors["eyeRight" if is_right else "eyeLeft"]
        sh = anchors["shoulderRight" if is_right else "shoulderLeft"]
        sx = sh["x"] * SC
        sy = ANCHOR_Y_NORM * SC - 6
        ex = eye["x"] * SC
        ey = eye["y"] * SC

        dx, dy = ex - sx, ey - sy
        length = math.hypot(dx, dy)
        nx, ny = -dy / length, dx / length
        hw = 46
        sleeve_pts = [
            (sx + nx * hw, sy + ny * hw),
            (sx - nx * hw, sy - ny * hw),
            (ex - nx * (hw * 0.86), ey - ny * (hw * 0.86)),
            (ex + nx * (hw * 0.86), ey + ny * (hw * 0.86)),
        ]
        draw_poly_outline(d, sleeve_pts, SLEEVE_BROWN, OUTLINE, 10)
        # Cute sleeve cuff band near wrist
        cx0 = sx + dx * 0.72
        cy0 = sy + dy * 0.72
        cuff_pts = [
            (cx0 + nx * (hw * 0.96), cy0 + ny * (hw * 0.96)),
            (cx0 - nx * (hw * 0.96), cy0 - ny * (hw * 0.96)),
            (cx0 + dx * 0.10 - nx * (hw * 0.94), cy0 + dy * 0.10 - ny * (hw * 0.94)),
            (cx0 + dx * 0.10 + nx * (hw * 0.94), cy0 + dy * 0.10 + ny * (hw * 0.94)),
        ]
        draw_poly_outline(d, cuff_pts, SLEEVE_LIGHT, OUTLINE, 8)
        # Rounded skin mitten covering the full round glasses lens cleanly!
        hrx, hry = 92, 86
        d.ellipse([ex - hrx, ey - hry, ex + hrx, ey + hry], fill=SKIN, outline=OUTLINE, width=10)
        # Cute tiny finger creases on top
        for offset in (-28, 0, 28):
            d.arc([ex + offset - 12, ey - hry + 16, ex + offset + 12, ey - hry + 44], start=200, end=340, fill=SKIN_SHADOW, width=5)

    return img.resize((CANVAS, CANVAS), Image.Resampling.LANCZOS)


def make_hand(anchor_key: str, is_right: bool) -> Image.Image:
    """
    Aligned 512x512 hand sprite pointing straight downward (+Y) with wrist pivot at (pivotX, pivotY).
    Brown sweater cuff matches Tsubasa's cardigan sleeves (#7C4728).
    """
    img = Image.new("RGBA", (SC, SC), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    a = MANIFEST["anchors"][anchor_key]
    pvx, pvy = a["pivotX"] * SC, a["pivotY"] * SC
    cx, cy = a["x"] * SC, a["y"] * SC

    # Brown knit sleeve cuff right around wrist pivot
    d.rounded_rectangle([pvx - 42, pvy - 34, pvx + 42, pvy + 14], radius=18, fill=SLEEVE_BROWN, outline=OUTLINE, width=9)
    # Soft cuff rib line
    d.line([(pvx - 32, pvy - 10), (pvx + 32, pvy - 10)], fill=SLEEVE_LIGHT, width=6)
    # Plump rounded chibi hand extending downward (+Y)
    d.ellipse([cx - 44, cy - 36, cx + 44, cy + 52], fill=SKIN, outline=OUTLINE, width=9)
    # Subtle inward thumb
    tx_sign = -1 if is_right else 1
    d.ellipse([cx + tx_sign * 20 - 22, cy - 10, cx + tx_sign * 20 + 22, cy + 32], fill=SKIN, outline=OUTLINE, width=8)
    # Seamless palm interior + dainty knuckle shadow
    d.ellipse([cx - 34, cy - 26, cx + 34, cy + 38], fill=SKIN)
    d.arc([cx - 20, cy + 2, cx + 20, cy + 28], start=20, end=160, fill=SKIN_SHADOW, width=5)
    return img.resize((CANVAS, CANVAS), Image.Resampling.LANCZOS)


def make_particle_from_feather(feather_path: str) -> Image.Image:
    im = Image.open(feather_path).convert("RGB")
    rgba = flood_remove_white_bg(im, threshold=240, soft=22)
    # Crop tightly around non-transparent content and re-center with comfortable padding
    bbox = rgba.getbbox()
    if bbox:
        cropped = rgba.crop(bbox)
    else:
        cropped = rgba
    cw, ch = cropped.size
    side = max(cw, ch)
    target = int(CANVAS * 0.80)
    scale = target / side
    nw, nh = int(round(cw * scale)), int(round(ch * scale))
    resized = cropped.resize((nw, nh), Image.Resampling.LANCZOS)
    out = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
    out.alpha_composite(resized, ((CANVAS - nw) // 2, (CANVAS - nh) // 2))
    return out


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


def sample_quad_bezier(p0, p1, p2, steps=28):
    pts = []
    for i in range(steps + 1):
        t = i / steps
        mt = 1.0 - t
        pts.append((mt * mt * p0[0] + 2 * mt * t * p1[0] + t * t * p2[0],
                    mt * mt * p0[1] + 2 * mt * t * p1[1] + t * t * p2[1]))
    return pts


def composite_state(layers: dict[str, Image.Image], state: str, gaze=(0.0, 0.0), strike_target=None) -> Image.Image:
    base = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
    anchors = MANIFEST["anchors"]

    if strike_target is not None:
        arm_layer = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
        ad = ImageDraw.Draw(arm_layer)
        sh = anchors["shoulderRight"]
        sx, sy = sh["x"] * CANVAS, sh["y"] * CANVAS
        tx, ty = strike_target
        ctrl = ((sx + tx) * 0.5 + 32, (sy + ty) * 0.5 - 6)
        pts = sample_quad_bezier((sx, sy), ctrl, (tx, ty))
        ad.line(pts, fill=OUTLINE, width=32, joint="curve")
        ad.line(pts, fill=SLEEVE_BROWN, width=22, joint="curve")
        base = Image.alpha_composite(base, arm_layer)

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

    # Foreground layer: round glasses worn OVER tracked eyes / blink / angry
    base = Image.alpha_composite(base, layers["foreground"])

    # Password shy covers OUTSIDE the glasses!
    if state == "shy":
        base = Image.alpha_composite(base, layers["exprShy"])

    if strike_target is not None:
        a = anchors["handRestRight"]
        sh = anchors["shoulderRight"]
        sx, sy = sh["x"] * CANVAS, sh["y"] * CANVAS
        tx, ty = strike_target
        ctrl = ((sx + tx) * 0.5 + 32, (sy + ty) * 0.5 - 6)
        angle_deg = math.degrees(math.atan2(ty - ctrl[1], tx - ctrl[0])) - 90.0
        piv_x, piv_y = int(a["pivotX"] * CANVAS), int(a["pivotY"] * CANVAS)
        hand_crop = Image.new("RGBA", (220, 220), (0, 0, 0, 0))
        hand_crop.alpha_composite(layers["handRight"], (110 - piv_x, 110 - piv_y))
        rotated = hand_crop.rotate(-angle_deg, resample=Image.Resampling.BICUBIC)
        base.alpha_composite(rotated, (int(tx) - 110, int(ty) - 110))

        fx = ImageDraw.Draw(base)
        sx0, sy0 = anchors["sweatOriginLeft"]["x"] * CANVAS, anchors["sweatOriginLeft"]["y"] * CANVAS
        fx.polygon([(sx0, sy0 - 16), (sx0 + 11, sy0 + 4), (sx0, sy0 + 14), (sx0 - 11, sy0 + 4)], fill=SWEAT_BLUE, outline=OUTLINE, width=2)
        pt = layers["particle"].resize((68, 68), Image.Resampling.LANCZOS)
        base.alpha_composite(pt, (int(tx) - 62, int(ty) - 64))

    return base


def get_font(size: int):
    for p in (
        "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
        "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf",
    ):
        if os.path.exists(p):
            return ImageFont.truetype(p, size)
    return ImageFont.load_default()


def make_preview_sheet(layers: dict[str, Image.Image]) -> Image.Image:
    card = 300
    pad = 24
    title_h = 56
    cols = 5
    w = pad + cols * (card + pad)
    h = title_h + card + 48
    sheet = Image.new("RGBA", (w, h), (250, 247, 244, 255))
    d = ImageDraw.Draw(sheet)
    title_font = get_font(20)
    label_font = get_font(14)
    d.text((pad, 16), "tsubasa (Tsubasa) 512x512 11-Layer Pack - Runtime Preview", fill=(58, 36, 26, 255), font=title_font)

    specs = [
        ("NORMAL (idle)", "normal", (0.0, 0.0), None),
        ("BLINK", "blink", (0.0, 0.0), None),
        ("ANGRY_DELETE", "angry", (0.0, 0.0), None),
        ("PASSWORD_SHY", "shy", (0.0, 0.0), None),
        ("STRIKE + GAZE", "strike", (0.85, 0.85), (420, 464)),
    ]
    for i, (label, state, gaze, target) in enumerate(specs):
        x0 = pad + i * (card + pad)
        y0 = title_h
        bg = checkerboard((card, card), tile=15)
        comp = composite_state(layers, state, gaze=gaze, strike_target=target).resize((card, card), Image.Resampling.LANCZOS)
        bg = Image.alpha_composite(bg, comp)
        sheet.alpha_composite(bg, (x0, y0))
        d.rectangle([x0, y0, x0 + card, y0 + card], outline=(218, 204, 192, 255), width=2)
        d.line([(x0, y0 + int(card * ANCHOR_Y_NORM)), (x0 + card, y0 + int(card * ANCHOR_Y_NORM))], fill=(238, 120, 30, 150), width=1)
        d.text((x0 + 6, y0 + card + 10), label, fill=(58, 36, 26, 255), font=label_font)
    return sheet


def make_layer_breakdown(layers: dict[str, Image.Image]) -> Image.Image:
    cell = 165
    pad = 16
    title_h = 50
    cols = 6
    rows = 2
    w = pad + cols * (cell + pad)
    h = title_h + rows * (cell + 32 + pad)
    sheet = Image.new("RGBA", (w, h), (250, 247, 244, 255))
    d = ImageDraw.Draw(sheet)
    d.text((pad, 14), "tsubasa (Tsubasa) - 11 Individual 512x512 Transparent Layers", fill=(58, 36, 26, 255), font=get_font(18))
    label_font = get_font(12)

    order = [
        ("body", "body.webp"),
        ("eyeWhite", "eye_white.webp"),
        ("pupilLeft", "pupil_l.webp"),
        ("pupilRight", "pupil_r.webp"),
        ("exprBlink", "expr_blink.webp"),
        ("exprAngry", "expr_angry.webp"),
        ("foreground", "foreground.webp"),
        ("exprShy", "expr_shy.webp"),
        ("handLeft", "hand_l.webp"),
        ("handRight", "hand_r.webp"),
        ("particle", "particle.webp"),
    ]
    for idx, (key, fname) in enumerate(order):
        r, c = divmod(idx, cols)
        x0 = pad + c * (cell + pad)
        y0 = title_h + r * (cell + 32 + pad)
        bg = checkerboard((cell, cell), tile=12)
        thumb = layers[key].resize((cell, cell), Image.Resampling.LANCZOS)
        bg = Image.alpha_composite(bg, thumb)
        sheet.alpha_composite(bg, (x0, y0))
        d.rectangle([x0, y0, x0 + cell, y0 + cell], outline=(218, 204, 192, 255), width=2)
        d.text((x0 + 4, y0 + cell + 6), fname, fill=(58, 36, 26, 255), font=label_font)
    return sheet


def main():
    out_dir = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("./tsubasa_out")
    preview_dir = Path(sys.argv[2]) if len(sys.argv) > 2 else out_dir.parent / "previews"
    base_path = sys.argv[3] if len(sys.argv) > 3 else DEFAULT_BASE
    feather_path = sys.argv[4] if len(sys.argv) > 4 else DEFAULT_FEATHER

    out_dir.mkdir(parents=True, exist_ok=True)
    preview_dir.mkdir(parents=True, exist_ok=True)

    src_rgb = Image.open(base_path).convert("RGB")
    src_no_bg = flood_remove_white_bg(src_rgb, threshold=236, soft=20)

    layers = {
        "body": make_body_clean(src_no_bg),
        "eyeWhite": make_eye_white(src_rgb),
        "pupilLeft": extract_src_iris(src_rgb, (0.390, 0.478), 0.044, 0.050),
        "pupilRight": extract_src_iris(src_rgb, (0.610, 0.478), 0.044, 0.050),
        "exprBlink": make_expr_blink(),
        "exprAngry": make_expr_angry(),
        "foreground": make_foreground_glasses(),
        "exprShy": make_expr_shy(),
        "handLeft": make_hand("handRestLeft", is_right=False),
        "handRight": make_hand("handRestRight", is_right=True),
        "particle": make_particle_from_feather(feather_path),
    }

    (out_dir / "manifest.json").write_text(json.dumps(MANIFEST, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    total = 0
    for key, fname in MANIFEST["layers"].items():
        path = out_dir / fname
        layers[key].save(path, format="WEBP", lossless=True, method=6)
        sz = path.stat().st_size
        total += sz
        print(f"wrote {path.name}: {sz:,} bytes")
    print(f"Total tsubasa WebP size: {total:,} bytes ({total / 1024:.1f} KiB)")

    preview = make_preview_sheet(layers)
    preview.save(preview_dir / "tsubasa_preview.png")
    breakdown = make_layer_breakdown(layers)
    breakdown.save(preview_dir / "tsubasa_layers.png")
    print(f"Saved previews in {preview_dir}")


if __name__ == "__main__":
    main()
