# -*- coding: utf-8 -*-
"""从图集 HTML 中拆出 6 个自包含的独立 SVG 文件（补 marker 定义与固定尺寸）。"""
import os
import re

BASE = os.path.dirname(os.path.abspath(__file__))
HTML = os.path.join(BASE, "项目架构与信息流转图集.html")

DEFS = ('<defs><marker id="arrow" viewBox="0 0 10 10" refX="8" refY="5" '
        'markerWidth="6" markerHeight="6" orient="auto-start-reverse">'
        '<path d="M2 1L8 5L2 9" fill="none" stroke="context-stroke" '
        'stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round"/>'
        '</marker></defs>')

NAMES = [
    "01-总体架构分层",
    "02-鉴权与多端分流",
    "03-下单三段式与Outbox",
    "04-订单状态机",
    "05-派单调度与三策略",
    "06-RabbitMQ事件拓扑",
]

html = open(HTML, encoding="utf-8").read()
svgs = re.findall(r"<svg\b.*?</svg>", html, re.S)
if len(svgs) != 6:
    raise SystemExit("expected 6 svg blocks, got %d" % len(svgs))

for i, svg in enumerate(svgs):
    m = re.search(r'viewBox="0 0 680 (\d+)"', svg)
    height = int(m.group(1))
    out = svg.replace('width="100%"', 'width="680" height="%d"' % height, 1)
    if "<defs>" not in out:
        pos = out.find(">") + 1
        out = out[:pos] + "\n" + DEFS + out[pos:]
    path = os.path.join(BASE, NAMES[i] + ".svg")
    with open(path, "w", encoding="utf-8") as f:
        f.write('<?xml version="1.0" encoding="UTF-8"?>\n' + out + "\n")
    print("%-28s H=%-4d bytes=%d" % (NAMES[i] + ".svg", height, len(out)))

print("done ->", BASE)
