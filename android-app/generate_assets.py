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

    # Outer Norte surface (#0F1829, border #22314B)
    draw.rounded_rectangle(
        [2 * s, 2 * s, w - 3 * s, h - 3 * s],
        radius=22 * s,
        fill=(15, 24, 41, 255),
        outline=(34, 49, 75, 255),
        width=1 * s,
    )

    f_title = load_font(11 * s, bold=True)
    f_small = load_font(9 * s, bold=False)
    f_label = load_font(9 * s, bold=True)
    f_kpi_lg = load_font(20 * s, bold=True)
    f_alert = load_font(10 * s, bold=True)
    f_btn = load_font(12 * s, bold=True)

    # Top row
    draw.ellipse([14 * s, 15 * s, 20 * s, 21 * s], fill=(148, 163, 184, 255))
    draw.text((24 * s, 11 * s), "Diciembre 2026", font=f_title, fill=(148, 163, 184, 255))
    draw.rounded_rectangle(
        [182 * s, 10 * s, 248 * s, 26 * s],
        radius=8 * s,
        fill=(224, 178, 92, 255),
    )
    draw.text((215 * s, 18 * s), "Alertas · 2", font=load_font(8 * s, bold=True), fill=(26, 18, 5, 255), anchor="mm")
    draw.text((254 * s, 12 * s), "14:32", font=f_small, fill=(148, 163, 184, 255))
    draw.rounded_rectangle(
        [282 * s, 9 * s, 308 * s, 29 * s],
        radius=9 * s,
        fill=(24, 37, 60, 255),
        outline=(34, 49, 75, 255),
        width=1 * s,
    )
    draw.text((295 * s, 19 * s), "↻", font=f_title, fill=(203, 213, 225, 255), anchor="mm")

    # Inner Hero box (#16233C)
    draw.rounded_rectangle(
        [12 * s, 35 * s, 308 * s, 105 * s],
        radius=16 * s,
        fill=(22, 35, 60, 255),
    )
    draw.text((24 * s, 43 * s), "DISPONIBLE TOTAL", font=f_label, fill=(176, 248, 250, 252))
    draw.text((24 * s, 56 * s), "$18,450.00", font=f_kpi_lg, fill=(248, 250, 252, 255))
    draw.text((24 * s, 81 * s), "Nóm. $8.5k · Efec. $2.8k · Libre $5.2k", font=f_small, fill=(176, 248, 250, 252))
    draw.rounded_rectangle([24 * s, 94 * s, 296 * s, 99 * s], radius=3 * s, fill=(38, 55, 87, 255))
    draw.rounded_rectangle([24 * s, 94 * s, 210 * s, 99 * s], radius=3 * s, fill=(138, 166, 255, 255))

    # Amber pending strip
    draw.rounded_rectangle(
        [12 * s, 111 * s, 308 * s, 132 * s],
        radius=10 * s,
        fill=(42, 36, 23, 255),
        outline=(92, 69, 26, 255),
        width=1 * s,
    )
    draw.text((22 * s, 116 * s), "2 movimientos por revisar", font=f_alert, fill=(224, 178, 92, 255))
    draw.text((254 * s, 116 * s), "Revisar ›", font=f_alert, fill=(224, 178, 92, 255))

    # Bottom action buttons
    draw.rounded_rectangle(
        [12 * s, 138 * s, 155 * s, 168 * s],
        radius=12 * s,
        fill=(24, 37, 60, 255),
        outline=(34, 49, 75, 255),
        width=1 * s,
    )
    draw.text((83 * s, 153 * s), "− Gasto", font=f_btn, fill=(241, 245, 249, 255), anchor="mm")

    draw.rounded_rectangle(
        [165 * s, 138 * s, 308 * s, 168 * s],
        radius=12 * s,
        fill=(138, 166, 255, 255),
    )
    draw.text((236 * s, 153 * s), "+ Ingreso", font=f_btn, fill=(7, 12, 23, 255), anchor="mm")

    return img.resize((width, height), Image.Resampling.LANCZOS)


def render_quick_widget_preview(width: int = 320, height: int = 78) -> Image.Image:
    s = 3
    w, h = width * s, height * s
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)

    # Outer Norte surface (#0F1829, border #22314B)
    draw.rounded_rectangle(
        [2 * s, 2 * s, w - 3 * s, h - 3 * s],
        radius=22 * s,
        fill=(15, 24, 41, 255),
        outline=(34, 49, 75, 255),
        width=1 * s,
    )

    f_btn = load_font(12 * s, bold=True)
    pad = 12 * s
    gap = 8 * s
    inner_w = w - 2 * pad - 2 * gap
    bw = inner_w // 3
    y0, y1 = 16 * s, h - 16 * s

    # Button 1: − Gasto
    x0 = pad
    draw.rounded_rectangle(
        [x0, y0, x0 + bw, y1],
        radius=12 * s,
        fill=(24, 37, 60, 255),
        outline=(34, 49, 75, 255),
        width=1 * s,
    )
    draw.text((x0 + bw // 2, (y0 + y1) // 2), "− Gasto", font=f_btn, fill=(241, 245, 249, 255), anchor="mm")

    # Button 2: + Ingreso (positive green)
    x1 = x0 + bw + gap
    draw.rounded_rectangle(
        [x1, y0, x1 + bw, y1],
        radius=12 * s,
        fill=(79, 209, 161, 255),
    )
    draw.text((x1 + bw // 2, (y0 + y1) // 2), "+ Ingreso", font=f_btn, fill=(7, 12, 23, 255), anchor="mm")

    # Button 3: Alertas (amber strip style)
    x2 = x1 + bw + gap
    draw.rounded_rectangle(
        [x2, y0, x2 + bw, y1],
        radius=12 * s,
        fill=(42, 36, 23, 255),
        outline=(92, 69, 26, 255),
        width=1 * s,
    )
    draw.text((x2 + bw // 2, (y0 + y1) // 2), "Alertas (2)", font=f_btn, fill=(224, 178, 92, 255), anchor="mm")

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
    render_quick_widget_preview(320, 78).save(
        os.path.join(nodpi_dir, "quick_widget_preview.png"), format="PNG", optimize=True
    )
    print("Generated mipmap PNG icons, widget_preview.png (320x180), and quick_widget_preview.png (320x78).")


if __name__ == "__main__":
    main()
