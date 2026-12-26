#!/usr/bin/env python3
"""
Genera el Kit Gráfico Oficial de Google Play Store para Mis Finanzas (Diseño Norte):
- icon-512x512.png (512x512 RGB full-bleed PNG, <1MB, Google Play Hi-Res Icon spec)
- feature-graphic-1024x500.png (1024x500 RGB PNG, Google Play Feature Graphic)
- screenshot-1-resumen.png (1080x1920 RGB PNG, 9:16 Phone Screenshot)
- screenshot-2-creditos.png (1080x1920 RGB PNG, 9:16 Phone Screenshot)
- screenshot-3-onboarding.png (1080x1920 RGB PNG, 9:16 Phone Screenshot)
- screenshot-4-captura-widgets.png (1080x1920 RGB PNG, 9:16 Phone Screenshot)
"""

import os
from PIL import Image, ImageDraw, ImageFont

FONTS_DIR = "/home/antigravity/finanzas-widget-android/android-app/assets/fonts"
OUT_DIR = "/home/antigravity/finanzas-widget-android/play-store-kit"
os.makedirs(OUT_DIR, exist_ok=True)


def font(name, size):
    path = os.path.join(FONTS_DIR, name)
    return ImageFont.truetype(path, size)


F_REG = lambda sz: font("IBMPlexSans-Regular.ttf", sz)
F_MED = lambda sz: font("IBMPlexSans-Medium.ttf", sz)
F_BOLD = lambda sz: font("IBMPlexSans-SemiBold.ttf", sz)
F_MONO = lambda sz: font("IBMPlexMono-Medium.ttf", sz)

# Norte Dark Tokens
BG = "#070C17"
SURFACE = "#0F1829"
SURFACE2 = "#18253C"
HERO = "#16233C"
LINE = "#22314B"
INK = "#F1F5F9"
INK2 = "#CBD5E1"
MUTED = "#94A3B8"
PRIMARY = "#8AA6FF"
PRIMARY_SOFT = "#1B2A48"
ON_PRIMARY = "#070C17"
ACCENT = "#E0B25C"
ACCENT_SOFT = "#2A2417"
POSITIVE = "#4FD1A1"
POSITIVE_SOFT = "#102C26"
NEGATIVE = "#F58C8C"


def make_icon_512():
    # Google Play requires 512x512 full-bleed (no transparent corners; Play masks it automatically)
    img = Image.new("RGB", (512, 512), "#0B1324")
    d = ImageDraw.Draw(img)

    # Subtle radial-feel layered frame inside safe zone
    d.rounded_rectangle((46, 46, 466, 466), radius=108, fill="#13203A", outline="#283B60", width=4)

    # Rising sparkline / financial bars motif
    bars = [
        (124, 310, 172, 376, "#2A3F68"),
        (196, 262, 244, 376, "#4A67A8"),
        (268, 206, 316, 376, PRIMARY),
        (340, 146, 388, 376, POSITIVE),
    ]
    for x1, y1, x2, y2, col in bars:
        d.rounded_rectangle((x1, y1, x2, y2), radius=16, fill=col)

    # Upward trend line with accent node
    pts = [(148, 286), (220, 238), (292, 182), (364, 122)]
    d.line(pts, fill=ACCENT, width=10, joint="curve")
    for px, py in pts[:-1]:
        d.ellipse((px - 8, py - 8, px + 8, py + 8), fill=ACCENT)
    lx, ly = pts[-1]
    d.ellipse((lx - 13, ly - 13, lx + 13, ly + 13), fill=ACCENT, outline="#0B1324", width=4)

    # Clean currency badge top-left inside safe area
    d.rounded_rectangle((112, 108, 198, 168), radius=20, fill=PRIMARY_SOFT, outline="#304878", width=2)
    d.text((155, 137), "$", font=F_BOLD(38), fill=PRIMARY, anchor="mm")

    out = os.path.join(OUT_DIR, "icon-512x512.png")
    img.save(out, "PNG", optimize=True)
    return out


def make_feature_graphic_1024x500():
    img = Image.new("RGB", (1024, 500), BG)
    d = ImageDraw.Draw(img)

    # Subtle background grid accent cards
    d.rounded_rectangle((560, 44, 976, 456), radius=30, fill=HERO, outline=LINE, width=2)

    # Left column: Branding & Value Prop
    d.rounded_rectangle((56, 56, 260, 92), radius=18, fill=PRIMARY_SOFT, outline="#2C426E", width=1)
    d.text((158, 74), "DISEÑO NORTE · MXN", font=F_MONO(14), fill=PRIMARY, anchor="mm")

    d.text((56, 122), "Mis Finanzas", font=F_BOLD(54), fill=INK)
    d.text((56, 190), "Control personal de liquidez,", font=F_REG(24), fill=INK2)
    d.text((56, 224), "presupuesto, créditos e inversiones.", font=F_REG(24), fill=INK2)

    pills = [
        ("Privacidad Keystore AES-256", POSITIVE_SOFT, POSITIVE, 290),
        ("Alertas bancarias 100% locales", PRIMARY_SOFT, PRIMARY, 340),
        ("Widgets 4×2 y 4×1 + Modo Claro/Oscuro", ACCENT_SOFT, ACCENT, 390),
    ]
    for txt, bgc, fgc, y in pills:
        d.rounded_rectangle((56, y, 476, y + 38), radius=19, fill=bgc)
        d.text((76, y + 19), "•  " + txt, font=F_MED(16), fill=fgc, anchor="lm")

    # Right column: Mock Norte Hero Card
    d.text((596, 82), "DISPONIBLE TOTAL", font=F_MONO(14), fill=MUTED)
    d.text((596, 112), "$42,850.00", font=F_BOLD(44), fill="#F8FAFC")
    d.rounded_rectangle((596, 174, 718, 206), radius=16, fill=POSITIVE_SOFT)
    d.text((657, 190), "+12.4% mes", font=F_BOLD(15), fill=POSITIVE, anchor="mm")

    # Sparkline inside Hero Card
    sp = [(596, 272), (656, 258), (716, 265), (776, 236), (836, 240), (896, 212), (940, 198)]
    d.line(sp, fill=PRIMARY, width=5)
    d.ellipse((933, 191, 947, 205), fill=ACCENT)

    # Mini cards inside right preview
    d.rounded_rectangle((592, 304, 760, 424), radius=20, fill=SURFACE, outline=LINE, width=2)
    d.text((612, 326), "RITMO DEL MES", font=F_MONO(12), fill=MUTED)
    d.text((612, 352), "64%", font=F_BOLD(28), fill=POSITIVE)
    d.rounded_rectangle((612, 394, 740, 406), radius=6, fill=SURFACE2)
    d.rounded_rectangle((612, 394, 694, 406), radius=6, fill=POSITIVE)

    d.rounded_rectangle((776, 304, 944, 424), radius=20, fill=SURFACE, outline=LINE, width=2)
    d.text((796, 326), "NO INTERESES", font=F_MONO(12), fill=MUTED)
    d.text((796, 352), "$4,200", font=F_BOLD(26), fill=INK)
    d.text((796, 392), "Corte en 11 días", font=F_REG(14), fill=ACCENT)

    out = os.path.join(OUT_DIR, "feature-graphic-1024x500.png")
    img.save(out, "PNG", optimize=True)
    return out


def draw_phone_shell(title_top, subtitle_top):
    img = Image.new("RGB", (1080, 1920), BG)
    d = ImageDraw.Draw(img)

    # Top marketing caption
    d.rounded_rectangle((340, 66, 740, 114), radius=24, fill=PRIMARY_SOFT, outline="#2E4575", width=2)
    d.text((540, 90), "MIS FINANZAS · NORTE", font=F_MONO(20), fill=PRIMARY, anchor="mm")
    d.text((540, 170), title_top, font=F_BOLD(48), fill=INK, anchor="mm")
    d.text((540, 232), subtitle_top, font=F_REG(26), fill=MUTED, anchor="mm")

    # Phone frame
    d.rounded_rectangle((84, 296, 996, 1844), radius=64, fill=BG, outline="#2B3E63", width=6)
    return img, d


def make_screenshots():
    paths = []

    # Screenshot 1: Resumen + 3 Quick Actions
    img, d = draw_phone_shell("Tu liquidez en un vistazo", "Saldo real, ritmo mensual y 3 acciones clave")
    d.text((140, 366), "Mis Finanzas", font=F_BOLD(36), fill=INK)
    d.rounded_rectangle((140, 424, 340, 474), radius=25, fill=SURFACE, outline=LINE, width=2)
    d.text((240, 449), "Diciembre 2026 ▾", font=F_BOLD(19), fill=INK, anchor="mm")

    # Hero card
    d.rounded_rectangle((132, 504, 948, 836), radius=38, fill=HERO)
    d.text((178, 548), "Disponible total", font=F_MED(24), fill=MUTED)
    d.text((178, 594), "$42,850.00", font=F_BOLD(58), fill="#F8FAFC")
    d.text((178, 676), "Libre de presupuesto: $27,550", font=F_REG(22), fill=MUTED)
    d.rounded_rectangle((758, 668, 904, 712), radius=22, fill=POSITIVE_SOFT)
    d.text((831, 690), "+12.4%", font=F_BOLD(21), fill=POSITIVE, anchor="mm")
    pts = [(178, 784), (300, 768), (420, 774), (540, 742), (660, 748), (780, 718), (900, 704)]
    d.line(pts, fill=PRIMARY, width=6)

    # 3 Centered Quick Actions (Gasto | Ingreso | Alertas)
    actions = [("−", "Gasto", 268), ("+", "Ingreso", 540), ("!", "Alertas", 812)]
    for sym, lbl, cx in actions:
        d.rounded_rectangle((cx - 52, 876, cx + 52, 980), radius=28, fill=PRIMARY_SOFT)
        d.text((cx, 928), sym, font=F_BOLD(42), fill=PRIMARY, anchor="mm")
        d.text((cx, 1012), lbl, font=F_MED(23), fill=INK, anchor="mm")

    # Ritmo del mes card
    d.text((140, 1084), "Ritmo del mes", font=F_BOLD(28), fill=INK)
    d.rounded_rectangle((132, 1134, 948, 1360), radius=34, fill=SURFACE, outline=LINE, width=2)
    d.text((176, 1176), "$9,790.00", font=F_BOLD(42), fill=INK)
    d.text((430, 1190), "de $15,300.00", font=F_REG(24), fill=MUTED)
    d.rounded_rectangle((176, 1252, 904, 1274), radius=11, fill=SURFACE2)
    d.rounded_rectangle((176, 1252, 642, 1274), radius=11, fill=PRIMARY)
    d.text((176, 1300), "Restante: $5,510.00", font=F_REG(22), fill=POSITIVE)
    d.text((904, 1300), "64%", font=F_BOLD(22), fill=MUTED, anchor="ra")

    # Inversiones card
    d.text((140, 1410), "Inversiones", font=F_BOLD(28), fill=INK)
    d.rounded_rectangle((132, 1460, 948, 1740), radius=34, fill=SURFACE, outline=LINE, width=2)
    d.rounded_rectangle((166, 1496, 914, 1600), radius=24, fill=SURFACE2)
    d.text((196, 1530), "Cetes Directo · 9.5% anual", font=F_BOLD(24), fill=INK)
    d.text((196, 1564), "+$198.40 proyección mensual", font=F_REG(20), fill=POSITIVE)
    d.text((884, 1548), "$25,198", font=F_BOLD(28), fill=INK, anchor="rm")

    d.rounded_rectangle((166, 1618, 914, 1712), radius=24, fill=SURFACE2)
    d.text((196, 1648), "Nu Cajita · 12.0% anual", font=F_BOLD(24), fill=INK)
    d.text((196, 1680), "+$150.00 proyección mensual", font=F_REG(20), fill=POSITIVE)
    d.text((884, 1664), "$15,150", font=F_BOLD(28), fill=INK, anchor="rm")

    p1 = os.path.join(OUT_DIR, "screenshot-1-resumen.png")
    img.save(p1, "PNG", optimize=True)
    paths.append(p1)

    # Screenshot 2: Créditos y fechas de corte/pago
    img, d = draw_phone_shell("Control total de créditos", "Fechas de corte, pago sin intereses y línea disponible")
    d.rounded_rectangle((132, 366, 948, 636), radius=38, fill=HERO)
    d.text((178, 412), "PAGO PARA NO GENERAR INTERESES", font=F_MONO(20), fill=MUTED)
    d.text((178, 458), "$6,450.00", font=F_BOLD(56), fill="#F8FAFC")
    d.text((178, 540), "Deuda total: $8,200 · Disp.: $56,800 (13% uso)", font=F_REG(21), fill=MUTED)
    d.rounded_rectangle((178, 584, 902, 602), radius=9, fill=SURFACE2)
    d.rounded_rectangle((178, 584, 286, 602), radius=9, fill=POSITIVE)

    cards = [
        ("Banorte Clásica", "Pago en 9 días", ACCENT_SOFT, ACCENT, "$21,550", "$3,450", "Corte día 15 · Pago día 5", 686),
        ("Banorte Gold", "Al corriente ✓", POSITIVE_SOFT, POSITIVE, "$35,250", "$3,000", "Corte día 22 · Pago día 12", 1180),
    ]
    for name, badge, bbg, bfg, disp, debt, meta, top_y in cards:
        d.rounded_rectangle((132, top_y, 948, top_y + 454), radius=36, fill=SURFACE, outline=LINE, width=2)
        d.text((176, top_y + 44), name, font=F_BOLD(32), fill=INK)
        d.rounded_rectangle((670, top_y + 36, 904, top_y + 84), radius=24, fill=bbg)
        d.text((787, top_y + 60), badge, font=F_BOLD(20), fill=bfg, anchor="mm")

        d.rounded_rectangle((176, top_y + 116, 524, top_y + 244), radius=24, fill=SURFACE2)
        d.text((204, top_y + 144), "DISPONIBLE", font=F_MONO(17), fill=MUTED)
        d.text((204, top_y + 182), disp, font=F_BOLD(34), fill=POSITIVE)

        d.rounded_rectangle((556, top_y + 116, 904, top_y + 244), radius=24, fill=SURFACE2)
        d.text((584, top_y + 144), "SALDO FINAL", font=F_MONO(17), fill=MUTED)
        d.text((584, top_y + 182), debt, font=F_BOLD(34), fill=INK)

        d.text((176, top_y + 282), meta, font=F_REG(22), fill=MUTED)
        d.rounded_rectangle((176, top_y + 344, 904, top_y + 414), radius=35, fill=PRIMARY_SOFT)
        d.text((540, top_y + 379), "Registrar pago o abono", font=F_BOLD(23), fill=PRIMARY, anchor="mm")

    p2 = os.path.join(OUT_DIR, "screenshot-2-creditos.png")
    img.save(p2, "PNG", optimize=True)
    paths.append(p2)

    # Screenshot 3: Asistente de bienvenida de 5 pasos (Multiusuario)
    img, d = draw_phone_shell("Tu escenario en 5 pasos", "Personaliza cuentas, categorías, tarjetas e inversiones")
    d.text((140, 360), "PASO 2 DE 5 · ESPACIO PERSONAL", font=F_MONO(20), fill=MUTED)
    for i in range(5):
        x1 = 140 + i * 164
        d.rounded_rectangle((x1, 404, x1 + 148, 418), radius=7, fill=PRIMARY if i < 2 else SURFACE2)

    d.text((140, 452), "2. Categorías y presupuesto", font=F_BOLD(38), fill=INK)
    d.text((140, 510), "Define cuánto planeas destinar al mes por rubro.", font=F_REG(22), fill=MUTED)

    d.rounded_rectangle((132, 570, 948, 724), radius=34, fill=HERO)
    d.text((176, 606), "PRESUPUESTO MENSUAL TOTAL", font=F_MONO(18), fill=MUTED)
    d.text((176, 646), "$15,300.00", font=F_BOLD(48), fill="#F8FAFC")

    cats = [
        ("Comida y despensa", "$5,000"),
        ("Servicios del hogar", "$3,000"),
        ("Transporte y gasolina", "$1,800"),
        ("Hogar y familia", "$3,500"),
        ("Salud y bienestar", "$2,000"),
    ]
    y = 764
    for cname, cbud in cats:
        d.rounded_rectangle((132, y, 948, y + 144), radius=28, fill=SURFACE, outline=LINE, width=2)
        d.text((174, y + 42), cname, font=F_BOLD(26), fill=INK)
        d.text((174, y + 84), "Límite mensual configurable", font=F_REG(20), fill=MUTED)
        d.rounded_rectangle((684, y + 36, 908, y + 108), radius=20, fill=SURFACE2, outline=LINE, width=2)
        d.text((796, y + 72), cbud, font=F_BOLD(28), fill=PRIMARY, anchor="mm")
        y += 166

    d.rounded_rectangle((132, 1656, 420, 1764), radius=54, fill=SURFACE2, outline=LINE, width=2)
    d.text((276, 1710), "Anterior", font=F_BOLD(25), fill=INK, anchor="mm")
    d.rounded_rectangle((452, 1656, 948, 1764), radius=54, fill=PRIMARY)
    d.text((700, 1710), "Siguiente →", font=F_BOLD(26), fill=ON_PRIMARY, anchor="mm")

    p3 = os.path.join(OUT_DIR, "screenshot-3-onboarding.png")
    img.save(p3, "PNG", optimize=True)
    paths.append(p3)

    # Screenshot 4: Widgets Norte (Full 4x2 + Privado 4x1) y Captura Rápida
    img, d = draw_phone_shell("Widgets Norte y captura en 2 s", "Registra desde tu pantalla de inicio con privacidad")
    d.text((140, 366), "WIDGET 4×2 · RESUMEN COMPLETO", font=F_MONO(19), fill=MUTED)
    d.rounded_rectangle((132, 412, 948, 760), radius=40, fill=SURFACE, outline=LINE, width=2)
    d.text((176, 456), "DISPONIBLE TOTAL", font=F_MONO(18), fill=MUTED)
    d.text((176, 496), "$42,850.00", font=F_BOLD(48), fill=INK)
    d.rounded_rectangle((176, 580, 904, 598), radius=9, fill=SURFACE2)
    d.rounded_rectangle((176, 580, 620, 598), radius=9, fill=PRIMARY)
    d.rounded_rectangle((176, 636, 476, 718), radius=24, fill=NEGATIVE + "22" if False else "#331B1D")
    d.text((326, 677), "− Gasto", font=F_BOLD(24), fill=NEGATIVE, anchor="mm")
    d.rounded_rectangle((504, 636, 804, 718), radius=24, fill=POSITIVE_SOFT)
    d.text((654, 677), "+ Ingreso", font=F_BOLD(24), fill=POSITIVE, anchor="mm")
    d.rounded_rectangle((824, 636, 904, 718), radius=24, fill=PRIMARY_SOFT)
    d.text((864, 677), "!", font=F_BOLD(28), fill=ACCENT, anchor="mm")

    d.text((140, 816), "WIDGET 4×1 · MODO PRIVADO (SIN MONTOS)", font=F_MONO(19), fill=MUTED)
    d.rounded_rectangle((132, 862, 948, 1020), radius=36, fill=SURFACE, outline=LINE, width=2)
    d.rounded_rectangle((164, 896, 412, 986), radius=24, fill="#331B1D")
    d.text((288, 941), "− Gasto", font=F_BOLD(23), fill=NEGATIVE, anchor="mm")
    d.rounded_rectangle((432, 896, 680, 986), radius=24, fill=POSITIVE_SOFT)
    d.text((556, 941), "+ Ingreso", font=F_BOLD(23), fill=POSITIVE, anchor="mm")
    d.rounded_rectangle((700, 896, 916, 986), radius=24, fill=PRIMARY_SOFT)
    d.text((808, 941), "Alertas", font=F_BOLD(23), fill=PRIMARY, anchor="mm")

    # Quick Capture Bottom Sheet preview
    d.rounded_rectangle((132, 1084, 948, 1790), radius=44, fill=SURFACE, outline=LINE, width=2)
    d.text((540, 1146), "CAPTURA RÁPIDA + AUTOCOMPLETADO BANCARIO", font=F_MONO(18), fill=PRIMARY, anchor="mm")
    d.text((540, 1236), "$385.00", font=F_BOLD(64), fill=INK, anchor="mm")
    d.rounded_rectangle((176, 1312, 904, 1392), radius=22, fill=ACCENT_SOFT)
    d.text((540, 1352), "Detectado: Compra Starbucks · Banorte Clásica", font=F_MED(21), fill=ACCENT, anchor="mm")

    chips = [("Comida", True, 176), ("Transporte", False, 376), ("Servicios", False, 616)]
    for cl, act, cx in chips:
        d.rounded_rectangle((cx, 1436, cx + 180, 1504), radius=34, fill=PRIMARY_SOFT if act else SURFACE2)
        d.text((cx + 90, 1470), cl, font=F_BOLD(21), fill=PRIMARY if act else MUTED, anchor="mm")

    d.rounded_rectangle((176, 1650, 904, 1746), radius=28, fill=PRIMARY)
    d.text((540, 1698), "Guardar gasto", font=F_BOLD(28), fill=ON_PRIMARY, anchor="mm")

    p4 = os.path.join(OUT_DIR, "screenshot-4-captura-widgets.png")
    img.save(p4, "PNG", optimize=True)
    paths.append(p4)
    return paths


if __name__ == "__main__":
    ic = make_icon_512()
    fg = make_feature_graphic_1024x500()
    sc = make_screenshots()
    print("Generated Play Store Graphic Kit:")
    for p in [ic, fg] + sc:
        im = Image.open(p)
        print(f" - {os.path.basename(p)}: {im.size[0]}x{im.size[1]} ({im.mode}), {os.path.getsize(p)//1024} KB")
