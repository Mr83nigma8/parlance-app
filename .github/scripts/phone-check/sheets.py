"""Prints the phone check's pictures into the log as contact sheets, small enough to look through."""
import base64
import glob
import os
import subprocess
import sys

subprocess.run(["sudo", sys.executable, "-m", "pip", "install", "--quiet", "--break-system-packages", "pillow"], check=True)
from PIL import Image, ImageDraw  # noqa: E402

out = sys.argv[1]


def sheet(name, files, width, columns):
    pictures = []
    for file in files:
        try:
            picture = Image.open(file).convert("RGB")
        except OSError:
            continue
        picture = picture.resize((width, round(picture.height * width / picture.width)))
        tile = Image.new("RGB", (width, picture.height + 16), "white")
        ImageDraw.Draw(tile).text((2, 2), os.path.basename(file), fill="black")
        tile.paste(picture, (0, 16))
        pictures.append(tile)
    for part in range(0, len(pictures), columns * 2):
        some = pictures[part:part + columns * 2]
        rows = [some[i:i + columns] for i in range(0, len(some), columns)]
        canvas = Image.new("RGB", (columns * (width + 4), sum(max(p.height for p in row) + 4 for row in rows)), "gray")
        y = 0
        for row in rows:
            for x, picture in enumerate(row):
                canvas.paste(picture, (x * (width + 4), y))
            y += max(p.height for p in row) + 4
        file = os.path.join(out, "sheet.jpg")
        canvas.save(file, quality=72)
        print(f"SHEET-BEGIN {name}{part // (columns * 2)}")
        print(base64.encodebytes(open(file, "rb").read()).decode(), end="")
        print("SHEET-END")


sheet("phone", sorted(glob.glob(os.path.join(out, "pictures", "**", "*.png"), recursive=True)), 380, 4)
sheet("sent", sorted(glob.glob(os.path.join(out, "sent", "*.jpg"))), 300, 5)
for file in sorted(glob.glob(os.path.join(out, "sent", "*.txt"))):
    print("==", os.path.basename(file))
    print(open(file).read()[-1500:])
