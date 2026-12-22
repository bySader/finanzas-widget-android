#!/usr/bin/env python3
"""Generate crisp raster PNG launcher icons (mdpi..xxxhdpi) and widget_preview.png."""

import os
from PIL import Image, ImageDraw, ImageFont

APP_DIR = os.path.dirname(os.path.abspath(__file__))
RES_DIR = os.path.join(APP_DIR, "res")

MIPMAP_SIZES = {
    "mipmap-mdpi": 48,
    "mipmap-hdpi": 72,
    "mipmap-xhdpi": 96,
    "mipmap-xxhdpi": 144,
    "mipmap-xxxhdpi": 192,
}

COL_SLATE_DARK = (11, 19, 30, 255)      # #0B131E
COL_SLATE_INNER = (22, 37, 56, 255)     # #162538
COL_SLATE_BORDER = (36, 54, 78, 255)    # #24364E
COL_EMERALD = (16, 185, 129, 255)       # #10B981
COL_COIN = (52, 211, 153, 255)          # #34D399


def load_font(size: int, bold: bool = False) -> ImageFont.FreeTypeFont:
    candidates = (
        [
            "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
            "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf",
        ]
        if bold
        else [
            "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
            "/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf",
        ]
    )
    for path in candidates:
        if os.path.exists(path):
            return ImageFont.truetype(path, size)
    return ImageFont.load_default()


def render_launcher_icon(size: int, is_round: bool) -> Image.Image:
    scale = 4
    canvas_px = size * scale
    img = Image.new("RGBA", (canvas_px, canvas_px), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)

    def c(val: float) -> int:
        return int(round(val * canvas_px / 108.0))

    if is_round:
        draw.ellipse(
            [c(4), c(4), c(104), c(104)],
            fill=COL_SLATE_DARK,
            outline=COL_SLATE_BORDER,
            width=max(1, c(1.5)),
        )
        draw.rounded_rectangle(
            [c(21), c(27), c(87), c(81)],
            radius=c(9),
            fill=COL_SLATE_INNER,
        )
        bars = [
            (28, 57, 38, 73),
            (43, 46, 53, 73),
            (58, 35, 68, 73),
        ]
        for x0, y0, x1, y1 in bars:
            draw.rounded_rectangle(
                [c(x0), c(y0), c(x1), c(y1)],
                radius=max(1, c(2.4)),
                fill=COL_EMERALD,
            )
        cx, cy, r = 76.0, 43.0, 5.8
        draw.ellipse(
            [c(cx - r), c(cy - r), c(cx + r), c(cy + r)],
            fill=COL_COIN,
        )
    else:
        draw.rounded_rectangle(
            [c(6), c(6), c(102), c(102)],
            radius=c(20),
            fill=COL_SLATE_DARK,
            outline=COL_SLATE_BORDER,
            width=max(1, c(1.5)),
        )
        draw.rounded_rectangle(
            [c(15), c(23), c(93), c(85)],
            radius=c(9),
            fill=COL_SLATE_INNER,
        )
        bars = [
            (23, 60, 35, 76),
            (41, 47, 53, 76),
            (59, 35, 71, 76),
        ]
        for x0, y0, x1, y1 in bars:
            draw.rounded_rectangle(
                [c(x0), c(y0), c(x1), c(y1)],
                radius=max(1, c(2.6)),
                fill=COL_EMERALD,
            )
        cx, cy, r = 81.0, 44.0, 6.5
        draw.ellipse(
            [c(cx - r), c(cy - r), c(cx + r), c(cy + r)],
            fill=COL_COIN,
        )

    return img.resize((size, size), Image.Resampling.LANCZOS)


def render_widget_preview(width: int = 320, height: int = 180) -> Image.Image:
    s = 3
    w, h = width * s, height * s
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)

    # Outer widget card (#0E1726, border #22324A)
    draw.rounded_rectangle(
        [2 * s, 2 * s, w - 3 * s, h - 3 * s],
        radius=20 * s,
        fill=(14, 23, 38, 255),
        outline=(34, 50, 74, 255),
        width=1 * s,
    )

    f_title = load_font(12 * s, bold=True)
    f_small = load_font(9 * s, bold=False)
    f_label = load_font(9 * s, bold=True)
    f_kpi_lg = load_font(17 * s, bold=True)
    f_kpi_md = load_font(15 * s, bold=True)
    f_alert = load_font(10 * s, bold=True)
    f_btn = load_font(12 * s, bold=True)

    # Header
    draw.ellipse([14 * s, 16 * s, 21 * s, 23 * s], fill=COL_COIN)
    draw.text((25 * s, 12 * s), "Mis Finanzas", font=f_title, fill=COL_COIN)
    draw.text((212 * s, 14 * s), "En vivo", font=f_small, fill=(148, 163, 184, 255))
    draw.rounded_rectangle(
        [278 * s, 10 * s, 306 * s, 31 * s],
        radius=8 * s,
        fill=(24, 38, 59, 255),
        outline=(43, 62, 90, 255),
        width=1 * s,
    )
    draw.text((287 * s, 13 * s), "↻", font=f_title, fill=(226, 232, 240, 255))

    # Left column: Liquidez
    draw.text((14 * s, 40 * s), "LIQUIDEZ ACTUAL", font=f_label, fill=(148, 163, 184, 255))
    draw.text((14 * s, 54 * s), "$18,450.00", font=f_kpi_lg, fill=(248, 250, 252, 255))
    draw.text((14 * s, 77 * s), "Nóm. $8.5k · Efec. $2.8k", font=f_small, fill=(148, 163, 184, 255))

    # Right column: Presupuesto Libre
    rx = 166 * s
    draw.text((rx, 40 * s), "PRESUPUESTO LIBRE", font=f_label, fill=(148, 163, 184, 255))
    draw.text((rx, 54 * s), "$5,240.00", font=f_kpi_md, fill=COL_COIN)

    # Progress bar
    bar_y = 75 * s
    bar_w = 138 * s
    draw.rounded_rectangle(
        [rx, bar_y, rx + bar_w, bar_y + 6 * s],
        radius=3 * s,
        fill=(28, 44, 66, 255),
    )
    draw.rounded_rectangle(
        [rx, bar_y, rx + int(bar_w * 0.72), bar_y + 6 * s],
        radius=3 * s,
        fill=COL_EMERALD,
    )
    draw.text((rx, 84 * s), "Gastado $14.2k / $19.5k", font=f_small, fill=(148, 163, 184, 255))

    # Alert banner
    draw.rounded_rectangle(
        [14 * s, 104 * s, 306 * s, 127 * s],
        radius=8 * s,
        fill=(17, 46, 40, 255),
        outline=(29, 89, 74, 255),
        width=1 * s,
    )
    draw.text(
        (22 * s, 109 * s),
        "✓ Presupuesto mensual bajo control",
        font=f_alert,
        fill=(167, 243, 208, 255),
    )

    # Bottom action buttons
    draw.rounded_rectangle(
        [14 * s, 136 * s, 155 * s, 166 * s],
        radius=10 * s,
        fill=COL_EMERALD,
    )
    draw.text((57 * s, 143 * s), "+ Gasto", font=f_btn, fill=(4, 36, 25, 255))

    draw.rounded_rectangle(
        [165 * s, 136 * s, 306 * s, 166 * s],
        radius=10 * s,
        fill=(24, 38, 59, 255),
        outline=(43, 62, 90, 255),
        width=1 * s,
    )
    draw.text((203 * s, 143 * s), "+ Ingreso", font=f_btn, fill=(226, 232, 240, 255))

    return img.resize((width, height), Image.Resampling.LANCZOS)


def main() -> None:
    for folder, px in MIPMAP_SIZES.items():
        out_dir = os.path.join(RES_DIR, folder)
        os.makedirs(out_dir, exist_ok=True)
        render_launcher_icon(px, is_round=False).save(
            os.path.join(out_dir, "ic_launcher.png"), format="PNG", optimize=True
        )
        render_launcher_icon(px, is_round=True).save(
            os.path.join(out_dir, "ic_launcher_round.png"), format="PNG", optimize=True
        )

    nodpi_dir = os.path.join(RES_DIR, "drawable-nodpi")
    os.makedirs(nodpi_dir, exist_ok=True)
    render_widget_preview(320, 180).save(
        os.path.join(nodpi_dir, "widget_preview.png"), format="PNG", optimize=True
    )
    print("Generated mipmap PNG icons (48..192px) and drawable-nodpi/widget_preview.png (320x180).")


if __name__ == "__main__":
    main()
