"""The winter banners, from the film's first shot: the flight's mountain under a clear sky, the words
centred in the sky above it, the same warmth and grade as the film.

    python3 banners.py <video> <out dir>

Writes eliane-winter-tg.png (Telegram post, 1280x720) and eliane-winter-readme.webp (README header, 1600x640).
"""
import os
import subprocess
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "../sky"))
sys.path.insert(0, HERE)
from film import font, tracked  # noqa: E402
from look import Grade  # noqa: E402
from snow import ACTIVE  # noqa: E402

FROM = 0.5   # seconds into the flight
WHITE = (255, 255, 255)


def still(video):
    raw = subprocess.run(["ffmpeg", "-v", "quiet", "-ss", str(FROM), "-i", video, "-frames:v", "1",
                          "-vf", f"crop=2560:{ACTIVE[1]}:0:{ACTIVE[0]}", "-f", "rawvideo", "-pix_fmt", "rgb24", "-"],
                         capture_output=True, check=True).stdout
    return Image.fromarray(np.frombuffer(raw, np.uint8).reshape(ACTIVE[1], 2560, 3))


def banner(src, W, H, fy, lines):
    """The frame cut to W x H (fy: where the window sits, 0 top, 1 bottom), then the lines from the top."""
    sw, sh = src.size
    s = max(W / sw, H / sh)
    cw, ch = W / s, H / s
    x0, y0 = (sw - cw) / 2, (sh - ch) * fy
    im = src.resize((W, H), Image.LANCZOS, box=(x0, y0, x0 + cw, y0 + ch)).filter(ImageFilter.UnsharpMask(1.2, 40, 2))
    a = np.asarray(im, np.float32) * np.array([1.04, 1.0, 0.95], np.float32) + np.array([4, 2, 0], np.float32)
    yy = np.linspace(0, 1, H, dtype=np.float32)[:, None, None]
    a *= 1 - 0.3 * np.clip(1 - yy / 0.55, 0, 1) ** 1.6
    img = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8)).convert("RGBA")
    d = ImageDraw.Draw(img)
    for s_, kind, size, y, alpha, track in lines:
        tracked(d, (W / 2, y), s_, font(kind, size), WHITE + (alpha,), track, "mm")
    return Grade(W, H, seed=5)(np.asarray(img.convert("RGB"), np.float32))


def main(video, out):
    src = still(video)
    tg = banner(src, 1280, 720, 0.0, [
        ("eliane", "mark", 150, 150, 255, -0.035),
        ("The winter update.", "inter6", 44, 252, 200, -0.03),
    ])
    Image.fromarray(tg).save(os.path.join(out, "eliane-winter-tg.png"))
    rd = banner(src, 1600, 640, 0.0, [
        ("eliane", "mark", 136, 112, 255, -0.035),
        ("OpenCode on your phone and computer.", "inter6", 38, 206, 200, -0.03),
    ])
    Image.fromarray(rd).save(os.path.join(out, "eliane-winter-readme.webp"), quality=88)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
