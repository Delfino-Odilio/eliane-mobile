#!/usr/bin/env python3
"""Баннер к eliane 0.0.2 beta-3 для Telegram-канала: 1600×900, бумажный лист как у w0y beta-5.

Лист, шрифт и штрихи берутся из texfi-w0y/tools/paper/make_paper.py. Слева облачко eliane от руки
(тот же силуэт, что у маскота: ступенька сверху, два глаза-черты), справа жук, перечёркнутый синим.

    python3 tools/promo/render_banner_b7.py out.png
"""
import os
import sys

sys.path.insert(0, os.path.expanduser("~/Проекты/texfi-w0y/tools/paper"))
import make_paper as mp  # noqa: E402

mp.W, mp.H = 1600, 900
mp.init()


def mascot(x, y, k):
    """Силуэт маскота (пиксельная форма 748×428 из баннера beta-2), обведённый от руки."""
    def p(pts):
        return [(x + a * k, y + b * k) for a, b in pts]
    body = p([(14, 108), (14, 34), (62, 34), (62, 0), (200, 0), (200, 34), (236, 34), (236, 136), (14, 136), (14, 100)])
    eyes = [p([(86, 30), (87, 88)]), p([(140, 30), (141, 88)])]
    return [body], eyes


def bug(cx, cy, s):
    """Жук: овальная спинка, голова, по три лапки с боков, усики."""
    out = [mp.ellipse(cx, cy, 70 * s, 92 * s, turn=1.04)[0], mp.ellipse(cx, cy - 112 * s, 32 * s, 26 * s, turn=1.05)[0]]
    out += mp.line(cx, cy - 86 * s, cx, cy + 90 * s, bow=2)
    for i, dy in enumerate((-40, 6, 52)):
        for side in (-1, 1):
            x0 = cx + side * 66 * s
            out += mp.line(x0, cy + dy * s, x0 + side * 52 * s, cy + (dy + 18 * (i - 1)) * s - 14 * s, bow=side * 4)
    for side in (-1, 1):
        out += mp.line(cx + side * 12 * s, cy - 134 * s, cx + side * 44 * s, cy - 178 * s, bow=side * 6)
    return out


body, eyes = mascot(40, 115, 0.86)
notes = [
    "— починили кучу багов и вылетов",
    "— Reflect: твоё время с eliane",
    "— вкладки снизу, группы чатов, новое меню +",
    "— Git, свой сервер, профили, интеграции",
    "— всё настраивается в «Раскладке»",
]
items = [
    mp.Strokes(body, 0, 0, mp.INK, 6),
    mp.Strokes(eyes, 0, 0, mp.INK, 9),
    mp.Text("eliane", 300, 180, 128, 0, 0, anchor="lm", rot=-2),
    mp.Text("beta-3", 130, 345, 92, 0, 0, color=mp.BLUE, anchor="lm", rot=-2),
    mp.Strokes(mp.line(130, 400, 420, 394, bow=4), 0, 0, mp.BLUE, 6),
]
for i, t in enumerate(notes):
    items.append(mp.Text(t, 130, 480 + i * 78, 52, 0, 0, anchor="lm", weight=600, rot=-1 + (i % 2)))

items.append(mp.Strokes(bug(1300, 470, 1.0), 0, 0, mp.INK, 6))
items.append(mp.Strokes(mp.line(1150, 330, 1450, 640, bow=-10) + mp.line(1450, 330, 1150, 640, bow=8), 0, 0, mp.BLUE, 8))
items.append(mp.Text("major\nbug fix", 1300, 175, 64, 0, 0, color=mp.BLUE, anchor="mm", rot=-5, weight=600))
items.append(mp.Text("телефон 0.0.2 beta-3", 1130, 760, 40, 0, 0, anchor="lm", weight=600, rot=-1))
items.append(mp.Text("компьютер 0.0.1 beta-3", 1130, 820, 40, 0, 0, anchor="lm", weight=600, rot=1))

cv = mp.Canvas()
for i, it in enumerate(items):
    it.draw(cv, 1.0, 0, ("banner-b7", i))
img = mp.tape(cv.render(mp.PAPERS[1]), 6)
img.save(sys.argv[1])
print(sys.argv[1])
