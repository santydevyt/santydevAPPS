#!/usr/bin/env python3
"""Genera iconos de lanzador para la app Lista del Mercado."""
from PIL import Image, ImageDraw

S = 1024  # se dibuja en grande y se reduce para suavizar bordes
BG = (30, 86, 49, 255)      # #1e5631
FG = (255, 255, 255, 255)

img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
d = ImageDraw.Draw(img)

# Fondo redondeado (esquinas ~22%)
r = int(S * 0.22)
d.rounded_rectangle([0, 0, S - 1, S - 1], radius=r, fill=BG)

# Asa de la bolsa
d.arc([S * 0.30, S * 0.16, S * 0.70, S * 0.52], start=180, end=360, fill=FG, width=int(S * 0.055))

# Cuerpo de la bolsa
d.rounded_rectangle(
    [S * 0.24, S * 0.34, S * 0.76, S * 0.82],
    radius=int(S * 0.08),
    fill=FG,
)

# Detalle verde dentro de la bolsa
d.rounded_rectangle(
    [S * 0.34, S * 0.46, S * 0.66, S * 0.50],
    radius=int(S * 0.02),
    fill=BG,
)
d.rounded_rectangle(
    [S * 0.34, S * 0.57, S * 0.58, S * 0.61],
    radius=int(S * 0.02),
    fill=BG,
)

sizes = {
    "mipmap-mdpi": 48,
    "mipmap-hdpi": 72,
    "mipmap-xhdpi": 96,
    "mipmap-xxhdpi": 144,
    "mipmap-xxxhdpi": 192,
}

for folder, px in sizes.items():
    out = img.resize((px, px), Image.LANCZOS)
    out.save(f"res/{folder}/ic_launcher.png", "PNG")
    print(f"res/{folder}/ic_launcher.png ({px}x{px})")
