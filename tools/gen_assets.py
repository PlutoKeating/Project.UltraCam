#!/usr/bin/env python3
"""生成 README 用的 SVG 图（架构全景 / 拍摄流程 / 界面示意）。

设计约束：
- 纯矢量、无外链、无脚本，GitHub 可直接渲染；
- 统一深色卡片风格，与 banner.svg 同一色板；
- 所有文本宽度在生成时校验，超宽直接报错，避免上线后溢出。

预览（需要本机有字体）：
  python3 tools/gen_assets.py
用法：python3 tools/gen_assets.py
"""

from pathlib import Path
import xml.etree.ElementTree as ET

OUT = Path(__file__).resolve().parent.parent / "docs" / "assets"

# ---------------------------------------------------------------- 设计系统
BG = "#0C1220"
CARD = "#111A2C"
CARD_2 = "#0E1626"
STROKE = "#1E2B45"
TEXT = "#E8EEF9"
MUTED = "#8FA1BF"
FAINT = "#5D6E8C"
BLUE = "#5AA9FF"
VIOLET = "#9B7BFF"
PINK = "#FF8FA3"
SANS = "'Helvetica Neue', Helvetica, Arial, 'PingFang SC', 'Microsoft YaHei', sans-serif"

_problems: list[str] = []


def text_w(s: str, size: float, bold: bool = False) -> float:
    """保守估算文本像素宽度：CJK 记 1em，其余记 0.55em。"""
    w = 0.0
    for ch in s:
        w += 1.0 if ord(ch) > 0x2E80 else 0.55
    return w * size * (1.06 if bold else 1.0)


def check(label: str, s: str, size: float, limit: float, bold: bool = False) -> None:
    w = text_w(s, size, bold)
    if w > limit:
        _problems.append(f"{label}: '{s}' 需要 {w:.0f}px，只有 {limit:.0f}px")


def esc(s: str) -> str:
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")


def text(x, y, s, size=16, fill=TEXT, bold=False, anchor="start", spacing=None):
    a = f' text-anchor="{anchor}"' if anchor != "start" else ""
    b = ' font-weight="700"' if bold else ""
    sp = f' letter-spacing="{spacing}"' if spacing else ""
    return (f'<text x="{x}" y="{y}" font-size="{size}" fill="{fill}"{b}{a}{sp}>'
            f'{esc(s)}</text>')


def rect(x, y, w, h, rx=16, fill=CARD, stroke=STROKE, sw=1.2, opacity=None):
    o = f' opacity="{opacity}"' if opacity else ""
    return (f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{rx}" '
            f'fill="{fill}" stroke="{stroke}" stroke-width="{sw}"{o}/>')


def arrow(x1, y1, x2, y2, color=FAINT, dashed=False, head=True, sw=1.6):
    d = ' stroke-dasharray="5 6"' if dashed else ""
    h = (f'<path d="M{x2} {y2} l-7 -4 l0 8 z" fill="{color}"/>' if head else "")
    return (f'<path d="M{x1} {y1} L{x2} {y2}" stroke="{color}" stroke-width="{sw}"'
            f' stroke-linecap="round"{d}/>' + h)


def svg(w, h, body: list[str]) -> str:
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}" width="{w}" height="{h}" '
            f'font-family="{SANS}">\n'
            f'<defs>\n'
            f'  <linearGradient id="bg" x1="0" y1="0" x2="1" y2="1">'
            f'<stop offset="0" stop-color="#0A0F1E"/><stop offset="0.6" stop-color="{BG}"/>'
            f'<stop offset="1" stop-color="#141126"/></linearGradient>\n'
            f'  <radialGradient id="glowA" cx="0.5" cy="0.5" r="0.5">'
            f'<stop offset="0" stop-color="{BLUE}" stop-opacity="0.20"/>'
            f'<stop offset="1" stop-color="{BLUE}" stop-opacity="0"/></radialGradient>\n'
            f'  <radialGradient id="glowB" cx="0.5" cy="0.5" r="0.5">'
            f'<stop offset="0" stop-color="{VIOLET}" stop-opacity="0.18"/>'
            f'<stop offset="1" stop-color="{VIOLET}" stop-opacity="0"/></radialGradient>\n'
            f'</defs>\n'
            f'<rect width="{w}" height="{h}" fill="url(#bg)"/>\n'
            + "\n".join(body) + "\n</svg>\n")


# ---------------------------------------------------------------- 1. 架构全景
def build_architecture() -> str:
    W, H = 1600, 820
    b = [f'<circle cx="180" cy="120" r="320" fill="url(#glowA)"/>',
         f'<circle cx="1450" cy="720" r="300" fill="url(#glowB)"/>']
    b.append(text(80, 96, "UltraCam 架构全景", 34, TEXT, bold=True, spacing="-0.5"))
    b.append(text(80, 132, "一次能力探测 · 两条采集管线 · 一个渲染内核 · 三级降级", 18, MUTED))

    cards = [
        ("能力探测", BLUE, [
            "并发能力标志",
            "可用组合枚举",
            "GLES3 探测",
            "Feature Group 查询",
        ]),
        ("会话编排", VIOLET, [
            "双摄并发（非合成）",
            "双摄合成（视频）",
            "单摄顺序降级",
            "生命周期唯一 owner",
        ]),
        ("采集", BLUE, [
            "Preview × 2",
            "ImageCapture × 2",
            "并行曝光编组",
            "720p / 1440p 上限",
        ]),
        ("合成与风格", PINK, [
            "GL 画中画合成器",
            "3D LUT + 色调曲线",
            "柔肤 / 光晕 / 底片",
            "颗粒 · 暗角",
        ]),
        ("落盘与再编辑", BLUE, [
            "MediaStore 写入",
            "原图 + sidecar",
            "AGSL 重渲染",
            "DCIM/UltraCam",
        ]),
    ]

    x0, gap, cw, top = 80, 40, 256, 192
    ch = 300
    for i, (title, accent, items) in enumerate(cards):
        x = x0 + i * (cw + gap)
        b.append(rect(x, top, cw, ch, 22, CARD))
        b.append(f'<rect x="{x}" y="{top}" width="{cw}" height="3" rx="1.5" fill="{accent}" opacity="0.9"/>')
        b.append(f'<circle cx="{x + 30}" cy="{top + 46}" r="9" fill="none" stroke="{accent}" stroke-width="2"/>')
        b.append(f'<circle cx="{x + 30}" cy="{top + 46}" r="3.5" fill="{accent}"/>')
        b.append(text(x + 52, top + 53, f"0{i + 1}", 15, accent, bold=True))
        b.append(text(x + 24, top + 94, title, 23, TEXT, bold=True))
        b.append(f'<path d="M{x + 24} {top + 114} L{x + cw - 24} {top + 114}" stroke="{STROKE}" stroke-width="1"/>')
        y = top + 148
        for it in items:
            check(f"arch-{title}", it, 15.5, cw - 48)
            b.append(f'<circle cx="{x + 30}" cy="{y - 5}" r="2.6" fill="{FAINT}"/>')
            b.append(text(x + 46, y, it, 15.5, MUTED))
            y += 38

        if i < len(cards) - 1:
            ax = x + cw + 8
            b.append(arrow(ax, top + ch / 2, ax + gap - 16, top + ch / 2))

    # 降级阶梯
    b.append(text(80, 588, "降级阶梯", 20, TEXT, bold=True))
    b.append(text(200, 588, "任何一级不可用都会明确告知，而不是悄悄拍出糊图", 15, FAINT))

    steps = ["双摄并发 + 实时风格", "双摄并发 + 后处理", "顺序拍摄合成", "单摄 · 说明原因"]
    sw_, sgap, sy = 320, 56, 628
    for i, s in enumerate(steps):
        x = x0 + i * (sw_ + sgap)
        check("ladder", s, 16.5, sw_ - 44)
        b.append(rect(x, sy, sw_, 76, 18, CARD_2, STROKE))
        b.append(f'<circle cx="{x + 34}" cy="{sy + 38}" r="14" fill="{BLUE}" opacity="{0.9 - i * 0.18}"/>')
        b.append(text(x + 34, sy + 44, str(i + 1), 15, BG, bold=True, anchor="middle"))
        b.append(text(x + 60, sy + 45, s, 16.5, TEXT if i < 2 else MUTED))
        if i < 3:
            b.append(arrow(x + sw_ + 12, sy + 38, x + sw_ + sgap - 12, sy + 38, FAINT))

    b.append(text(W - 80, H - 36, "Photo Capture Pipeline · v1", 14, FAINT, anchor="end"))
    return svg(W, H, b)


# ---------------------------------------------------------------- 2. 拍摄流程
def build_flow() -> str:
    W, H = 1440, 720
    b = [f'<circle cx="220" cy="170" r="280" fill="url(#glowA)"/>',
         f'<circle cx="1260" cy="600" r="260" fill="url(#glowB)"/>']
    b.append(text(80, 96, "一次快门的完整旅程", 32, TEXT, bold=True, spacing="-0.4"))
    b.append(text(80, 130, "照片走两路采集再合成；视频才使用官方合成模式", 17, MUTED))

    top, ch = 232, 120
    cards = [
        ("按下快门", "一次曝光编组", 176),
        ("能力探测", "并发 + 分辨率", 196),
        ("双摄并发拍摄", "两路 ImageCapture", 214),
        ("GPU 合成", "圆角 · 描边", 186),
        ("写入相册", "原图 + sidecar", 196),
    ]
    total = sum(c[2] for c in cards) + 56 * (len(cards) - 1)
    start = (W - total) / 2
    x = start
    for i, (title, sub, cw) in enumerate(cards):
        accent = BLUE if i < 3 else PINK
        b.append(rect(x, top, cw, ch, 20, CARD))
        b.append(f'<rect x="{x}" y="{top}" width="{cw}" height="2.5" rx="1.2" fill="{accent}" opacity="0.85"/>')
        check("flow", title, 19, cw - 34, bold=True)
        check("flow-sub", sub, 14.5, cw - 34)
        b.append(text(x + cw / 2, top + 56, title, 19, TEXT, bold=True, anchor="middle"))
        b.append(text(x + cw / 2, top + 84, sub, 14.5, MUTED, anchor="middle"))
        if i < len(cards) - 1:
            b.append(arrow(x + cw + 10, top + ch / 2, x + cw + 46, top + ch / 2, BLUE))
        x += cw + 56

    # 否分支
    probe_cx = start + cards[0][2] + 56 + cards[1][2] / 2
    by = 470
    b.append(f'<path d="M{probe_cx} {top + ch + 4} L{probe_cx} {by}" stroke="{PINK}" '
             f'stroke-width="1.6" stroke-dasharray="5 6"/>')
    b.append(f'<path d="M{probe_cx} {by} l-4 -7 l8 0 z" fill="{PINK}"/>')
    b.append(text(probe_cx + 12, top + ch + 32, "不支持", 14, PINK))

    bw, bh = 360, 104
    bx = probe_cx - bw / 2
    b.append(rect(bx, by, bw, bh, 20, CARD_2, PINK + "66"))
    b.append(text(bx + bw / 2, by + 44, "顺序拍摄 · 引导翻转", 19, TEXT, bold=True, anchor="middle"))
    b.append(text(bx + bw / 2, by + 72, "两次快门 · 同一合成器", 14.5, MUTED, anchor="middle"))

    # 回接到合成
    comp_cx = start + sum(c[2] + 56 for c in cards[:3]) + cards[3][2] / 2
    b.append(f'<path d="M{bx + bw} {by + bh / 2} L{comp_cx} {by + bh / 2} L{comp_cx} {top + ch + 6}" '
             f'stroke="{PINK}" stroke-width="1.6" stroke-dasharray="5 6" fill="none"/>')
    b.append(f'<path d="M{comp_cx} {top + ch + 4} l-4 7 l8 0 z" fill="{PINK}"/>')

    # 脚注
    b.append(f'<path d="M80 {H - 92} L{W - 80} {H - 92}" stroke="{STROKE}" stroke-width="1"/>')
    notes = [
        (80, BLUE, "并发上限", "单张约 2.7MP，由 HAL 决定"),
        (560, PINK, "顺序模式", "全画幅，代价是两次快门"),
        (1000, VIOLET, "失败处理", "看门狗自动降级并留痕"),
    ]
    for nx, color, head, body in notes:
        b.append(f'<circle cx="{nx + 4}" cy="{H - 58}" r="4" fill="{color}"/>')
        b.append(text(nx + 18, H - 53, head, 15, color, bold=True))
        b.append(text(nx + 92, H - 53, body, 15, MUTED))
    return svg(W, H, b)


# ---------------------------------------------------------------- 3. 界面示意
def build_ui() -> str:
    W, H = 1200, 900
    b = [f'<circle cx="230" cy="170" r="300" fill="url(#glowA)"/>',
         f'<circle cx="1010" cy="720" r="280" fill="url(#glowB)"/>']
    b.append(text(84, 96, "拍摄界面示意", 32, TEXT, bold=True, spacing="-0.4"))
    b.append(text(84, 130, "取景、风格、版式一屏完成", 17, MUTED))

    px, py, pw, ph = 452, 150, 340, 700
    b.append(f'<rect x="{px - 8}" y="{py - 8}" width="{pw + 16}" height="{ph + 16}" rx="52" '
             f'fill="#080D16" stroke="{STROKE}" stroke-width="1.5"/>')
    b.append(f'<rect x="{px}" y="{py}" width="{pw}" height="{ph}" rx="44" fill="#0A1120" stroke="#26344F" stroke-width="1"/>')

    sx, sy, sw, sh = px + 12, py + 12, pw - 24, ph - 24
    sb = sy + sh
    b.append(f'<clipPath id="screen"><rect x="{sx}" y="{sy}" width="{sw}" height="{sh}" rx="34"/></clipPath>')
    b.append('<g clip-path="url(#screen)">')
    b.append(f'<rect x="{sx}" y="{sy}" width="{sw}" height="{sh}" fill="#0B1526"/>')
    b.append(f'<path d="M{sx} {sy + 300} Q{sx + 120} {sy + 190} {sx + sw / 2} {sy + 250} '
             f'T{sx + sw} {sy + 190} L{sx + sw} {sb} L{sx} {sb} Z" fill="#132744" opacity="0.85"/>')
    b.append(f'<path d="M{sx} {sy + 360} Q{sx + 150} {sy + 280} {sx + sw} {sy + 340} '
             f'L{sx + sw} {sb} L{sx} {sb} Z" fill="#0E1B2F" opacity="0.9"/>')

    # 画中画
    iw, ih = 140, 104
    ix, iy = sx + sw - iw - 18, sy + 366
    b.append(rect(ix, iy, iw, ih, 18, "#101A2E", PINK, 2.2))
    b.append(f'<path d="M{ix + 10} {iy + 84} Q{ix + 38} {iy + 42} {ix + 70} {iy + 72} '
             f'T{ix + iw - 10} {iy + 58} L{ix + iw - 10} {iy + ih - 10} L{ix + 10} {iy + ih - 10} Z" '
             f'fill="#1B2C48" opacity="0.9"/>')
    b.append(f'<circle cx="{ix + 46}" cy="{iy + 36}" r="13" fill="#24344F"/>')

    # 顶部状态
    b.append(rect(sx + 16, sy + 18, 58, 26, 13, "#1A2436", "#2C3B58"))
    b.append(text(sx + 45, sy + 36, "双摄", 13, BLUE, bold=True, anchor="middle"))
    b.append(rect(sx + 84, sy + 18, 46, 26, 13, "#1A2436", "#2C3B58"))
    b.append(text(sx + 107, sy + 36, "1×", 13, TEXT, anchor="middle"))
    b.append(rect(sx + 140, sy + 18, 82, 26, 13, "#1A2436", "#2C3B58"))
    b.append(text(sx + 181, sy + 36, "2.7 MP", 12, MUTED, anchor="middle"))

    # 底部控制
    ctrl_top = sb - 190
    b.append(f'<rect x="{sx}" y="{ctrl_top}" width="{sw}" height="190" fill="#070C16" opacity="0.72"/>')

    modes = [("照片", True), ("视频", False)]
    mx = sx + 28
    for label, active in modes:
        if active:
            b.append(rect(mx, ctrl_top + 16, 60, 30, 15, "#22304A", "#33456A"))
        b.append(text(mx + 30, ctrl_top + 36, label, 14, TEXT if active else FAINT, anchor="middle"))
        mx += 68

    sw_y = ctrl_top + 84
    colors = ["#E9C46A", "#E76F51", "#8AB17D", "#6D9DC5", "#B5838D"]
    sw_x0 = sx + 40
    for i, c in enumerate(colors):
        cx = sw_x0 + i * 44
        b.append(f'<circle cx="{cx}" cy="{sw_y}" r="15" fill="{c}" opacity="{1 if i == 0 else 0.55}"/>')
        if i == 0:
            b.append(f'<circle cx="{cx}" cy="{sw_y}" r="20" fill="none" stroke="#FFFFFF" stroke-width="1.6"/>')

    shutter_y = ctrl_top + 148
    b.append(f'<circle cx="{sx + sw / 2}" cy="{shutter_y}" r="34" fill="none" stroke="#FFFFFF" stroke-width="2.4"/>')
    b.append(f'<circle cx="{sx + sw / 2}" cy="{shutter_y}" r="26" fill="#FFFFFF" opacity="0.94"/>')

    lx0, ly0 = sx + sw - 74, ctrl_top + 130
    b.append(rect(lx0, ly0, 52, 34, 12, "#16233A", "#2C3B58"))
    b.append(f'<rect x="{lx0 + 12}" y="{ly0 + 10}" width="18" height="14" rx="3" fill="none" stroke="{BLUE}" stroke-width="1.4"/>')
    b.append(f'<rect x="{lx0 + 24}" y="{ly0 + 16}" width="12" height="9" rx="2" fill="{BLUE}" opacity="0.85"/>')

    b.append('</g>')

    # 标注
    callouts = [
        ("状态栏", "双摄 / 焦段 / 实际分辨率", 250, 232, sx - 2, sy + 30, BLUE),
        ("可拖动画中画", "圆角 · 描边 · 阴影", 250, iy + 30, ix - 4, iy + 30, PINK),
        ("风格条", "10 款预设 · 强度记忆", 250, sw_y + 6, sw_x0, sw_y, VIOLET),
        ("一键换主次", "点小窗即可互换", 900, iy + 30, ix + iw + 4, iy + 30, BLUE),
        ("版式切换", "角落/上下/左右/模板", 900, shutter_y, lx0 + 18, shutter_y, PINK),
    ]
    for head, body, tx, ty, lx, ly, color in callouts:
        anchor = "end" if tx < px else "start"
        offset = -14 if anchor == "end" else 14
        check("ui", head, 16, 190, bold=True)
        check("ui", body, 13.5, 190)
        b.append(f'<circle cx="{lx}" cy="{ly}" r="3.4" fill="{color}"/>')
        b.append(f'<path d="M{lx} {ly} L{tx + offset} {ty}" stroke="{color}" stroke-width="1" opacity="0.45"/>')
        b.append(text(tx + offset, ty - 6, head, 16, TEXT, bold=True, anchor=anchor))
        b.append(text(tx + offset, ty + 16, body, 13.5, MUTED, anchor=anchor))

    return svg(W, H, b)


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    for name, fn in [("architecture.svg", build_architecture),
                     ("flow.svg", build_flow),
                     ("ui.svg", build_ui)]:
        content = fn()
        path = OUT / name
        path.write_text(content, encoding="utf-8")
        ET.fromstring(content)  # 断言 XML 合法
        print(f"wrote {path.relative_to(OUT.parent.parent)} ({len(content)} bytes)")
    if _problems:
        print("\n文本宽度问题：")
        for p in _problems:
            print(" -", p)
        raise SystemExit(1)


if __name__ == "__main__":
    main()
