#!/usr/bin/env python3
"""生成 README 用的 SVG 图，遵循 Quetzalcoatl design system。

依据：
- design/quetzalcoatl/AGENTS.md       硬性规则（黑底、96/4、发丝线、无粗体）
- design/quetzalcoatl/guidelines/diagrams.md   图的画法（画布、主线、节点、文字）

与规范的唯一适配：README 里的图以 <img> 呈现，无法继承页面的 CSS 变量与字体，
所以本脚本把 Sora / JetBrains Mono 以 base64 内嵌，并把每个值写成字面量。
详见 docs/DESIGN.md。

用法：python3 tools/gen_assets.py
"""

from base64 import b64encode
from pathlib import Path
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "docs" / "assets"
FONTS = ROOT / "design" / "quetzalcoatl" / "fonts"

# ────────────────────────────────────────────── 设计令牌（照抄 tokens/*.css）
VOID = "#000000"
INK = "#FFFFFF"
INK_SOFT = "#D4D4D4"
INK_SUPPORT = "#B5B5B5"
INK_SUBTLE = "#A3A3A3"
INK_SECONDARY = "#8A8A8A"
INK_QUIET = "#666666"
INK_MUTED = "#525252"

GHOST = "rgba(255,255,255,0.045)"
HAIRLINE = "rgba(255,255,255,0.075)"
LINE_CONTROL = "rgba(255,255,255,0.14)"
BORDER_STRONG = "rgba(255,255,255,0.18)"
LINE_MARK = "rgba(255,255,255,0.28)"
NODE_STROKE = "rgba(255,255,255,0.13)"
NODE_FILL = "rgba(255,255,255,0.03)"

ICE = "#BAE6FD"
ICE_RGB = "186,230,253"
AMBER = "#E5A03D"
AMBER_RGB = "229,160,61"
DEVIATE = "#737373"

SPECTRUM = ["#69DD4A", "#F9D343", "#FFAC61", "#FF8D88", "#DE87FE", "#2FC4FF"]

SANS = ("Sora, 'PingFang SC', 'Hiragino Sans GB', 'Noto Sans SC', "
        "'Microsoft YaHei', sans-serif")
MONO = ("'JetBrains Mono', 'PingFang SC', 'Noto Sans SC', ui-monospace, "
        "SFMono-Regular, Menlo, monospace")

_problems: list[str] = []


# ────────────────────────────────────────────────────────────── 字体内嵌
def font_face(weight_map: dict[str, int]) -> str:
    """把需要的字重以内嵌 woff2 + OFL 许可放进 SVG（<img> 里无法引用外部字体）。"""
    files = {
        ("sora", 400): "sora-latin-400-normal.woff2",
        ("sora", 500): "sora-latin-500-normal.woff2",
        ("sora", 600): "sora-latin-600-normal.woff2",
        ("mono", 400): "jetbrains-mono-latin-400-normal.woff2",
        ("mono", 500): "jetbrains-mono-latin-500-normal.woff2",
    }
    out = []
    for (family, weight), name in files.items():
        if weight not in weight_map.get(family, ()):
            continue
        data = b64encode((FONTS / name).read_bytes()).decode()
        face = "Sora" if family == "sora" else "JetBrains Mono"
        out.append(
            f'@font-face{{font-family:"{face}";font-style:normal;font-weight:{weight};'
            f'font-display:block;src:url(data:font/woff2;base64,{data}) format("woff2");}}'
        )
    return "<style>" + "".join(out) + "</style>" if out else ""


# ────────────────────────────────────────────────────────────── 度量与断言
def text_w(s: str, size: float, bold=False) -> float:
    w = 0.0
    for ch in s:
        w += 1.0 if ord(ch) > 0x2E80 else 0.60
    return w * size * (1.02 if bold else 1.0)


def check(label: str, s: str, size: float, limit: float, bold=False) -> None:
    w = text_w(s, size, bold)
    if w > limit:
        _problems.append(f"{label}: '{s}' 需要 {w:.0f}px，只有 {limit:.0f}px")


def esc(s: str) -> str:
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")


# ────────────────────────────────────────────────────────────────── 基本件
def text(x, y, s, size=15, fill=INK, weight=400, anchor="start", family="sans",
         tracking=None, opacity=None):
    fam = SANS if family == "sans" else MONO
    a = f' text-anchor="{anchor}"' if anchor != "start" else ""
    o = f' opacity="{opacity}"' if opacity else ""
    t = f' letter-spacing="{tracking}"' if tracking else ""
    return (f'<text x="{x}" y="{y}" font-family="{fam}" font-size="{size}" '
            f'font-weight="{weight}" fill="{fill}"{a}{t}{o}>{esc(s)}</text>')


def kicker(x, y, s):
    """等宽小标签：句首大写之外的唯一全大写场合。"""
    return text(x, y, s, 10.5, INK_MUTED, 500, family="mono", tracking="1.6")


def hair(y, x1, x2, color=HAIRLINE, w=1):
    y = y + 0.5 if w == 1 else y
    return f'<path d="M{x1} {y} L{x2} {y}" stroke="{color}" stroke-width="{w}"/>'


def vhair(x, y1, y2, color=GHOST, w=1):
    x = x + 0.5 if w == 1 else x
    return f'<path d="M{x} {y1} L{x} {y2}" stroke="{color}" stroke-width="{w}"/>'


def crosshair(x, y, arm=4, color=LINE_MARK, w=1):
    return (f'<path d="M{x - arm} {y} L{x + arm} {y}" stroke="{color}" stroke-width="{w}"/>'
            f'<path d="M{x} {y - arm} L{x} {y + arm}" stroke="{color}" stroke-width="{w}"/>')


def node(x, y, r=5):
    """途经节点：黑填充 + 白 1.8 描边的空心圆。"""
    return (f'<circle cx="{x}" cy="{y}" r="{r}" fill="{VOID}" stroke="{INK}" '
            f'stroke-width="1.8"/>')


def terminal(x, y):
    """终点节点：白色实心 6px + 冰蓝细环 11px。"""
    return (f'<circle cx="{x}" cy="{y}" r="11" fill="none" stroke="{ICE}" '
            f'stroke-opacity="0.45" stroke-width="1"/>'
            f'<circle cx="{x}" cy="{y}" r="6" fill="{INK}"/>')


def led(x, y, r=3):
    return (f'<circle cx="{x}" cy="{y}" r="{r}" fill="{ICE}"/>'
            f'<circle cx="{x}" cy="{y}" r="{r}" fill="{ICE}" filter="url(#soft)"/>')


def box(x, y, w, h, stroke=NODE_STROKE, fill=NODE_FILL, rx=6):
    return (f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{rx}" '
            f'fill="{fill}" stroke="{stroke}" stroke-width="1"/>')


def path(d, color=INK, w=1.8, dash=None, opacity=None, linecap="round"):
    ds = f' stroke-dasharray="{dash}"' if dash else ""
    op = f' opacity="{opacity}"' if opacity else ""
    return (f'<path d="{d}" fill="none" stroke="{color}" stroke-width="{w}" '
            f'stroke-linecap="{linecap}"{ds}{op}/>')


def glow_path(d):
    """图里唯一允许的辉光：冰蓝 4px、0.45、3.5px 高斯模糊。"""
    return (f'<path d="{d}" fill="none" stroke="{ICE}" stroke-opacity="0.45" '
            f'stroke-width="4" stroke-linecap="round" filter="url(#blur)"/>')


def canvas(w, h, body, style=""):
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}" '
        f'width="{w}" height="{h}" role="img">\n'
        f'{style}\n'
        f'<defs>\n'
        f'  <filter id="blur" x="-20%" y="-20%" width="140%" height="140%">'
        f'<feGaussianBlur stdDeviation="3.5"/></filter>\n'
        f'  <filter id="soft" x="-120%" y="-120%" width="340%" height="340%">'
        f'<feGaussianBlur stdDeviation="5"/></filter>\n'
        f'  <radialGradient id="iceBloom" cx="0.5" cy="0.5" r="0.5">'
        f'<stop offset="0" stop-color="rgba({ICE_RGB},0.14)"/>'
        f'<stop offset="0.72" stop-color="rgba({ICE_RGB},0.14)"/>'
        f'<stop offset="1" stop-color="rgba({ICE_RGB},0)"/></radialGradient>\n'
        f'  <radialGradient id="amberBloom" cx="0.5" cy="0.5" r="0.5">'
        f'<stop offset="0" stop-color="rgba({AMBER_RGB},0.11)"/>'
        f'<stop offset="0.74" stop-color="rgba({AMBER_RGB},0.11)"/>'
        f'<stop offset="1" stop-color="rgba({AMBER_RGB},0)"/></radialGradient>\n'
        f'  <linearGradient id="seam" x1="0" y1="0" x2="1" y2="0">'
        f'<stop offset="0" stop-color="rgba({ICE_RGB},0)"/>'
        f'<stop offset="0.3" stop-color="rgba({ICE_RGB},0.45)"/>'
        f'<stop offset="0.5" stop-color="rgba(255,255,255,0.85)"/>'
        f'<stop offset="0.7" stop-color="rgba({AMBER_RGB},0.42)"/>'
        f'<stop offset="1" stop-color="rgba({AMBER_RGB},0)"/></linearGradient>\n'
        f'</defs>\n'
        f'<rect width="{w}" height="{h}" fill="{VOID}"/>\n'
        + "\n".join(body) + "\n</svg>\n"
    )


# ─────────────────────────────────────────────────────────── 1. 品牌横幅
def build_banner() -> str:
    W, H = 1000, 340
    b = [
        f'<ellipse cx="320" cy="197" rx="480" ry="82" fill="url(#iceBloom)"/>',
        f'<ellipse cx="700" cy="197" rx="420" ry="75" fill="url(#amberBloom)"/>',
        hair(0, 0, W, "rgba(255,255,255,0.08)"),
        hair(H - 1, 0, W, "rgba(255,255,255,0.08)"),
    ]

    b.append(kicker(72, 84, "ANDROID · DUAL CAPTURE"))
    b.append(text(72, 112, "原生 Kotlin · 前后同框 · 摄影风格", 13, INK_SUBTLE))

    # 字标：白字打底（clipPath 失效时退化为纯白），上方覆盖六条光谱带
    wm_y = 188
    b.append(text(72, wm_y, "Project.UltraCam", 56, INK, 600, tracking="-1.4"))
    cap_top, cap_bottom = wm_y - 0.78 * 56, wm_y + 0.22 * 56
    band_h = (cap_bottom - cap_top - 5 * 1.4) / 6
    b.append('<g clip-path="url(#wmClip)">')
    y = cap_top
    for c in SPECTRUM:
        b.append(f'<rect x="60" y="{y:.1f}" width="560" height="{band_h:.1f}" fill="{c}"/>')
        y += band_h + 1.4
    b.append('</g>')

    b.append(text(72, 242, "前后同框拍一张 · iPhone 味调色 · 原生 Android", 16.5, INK_SUPPORT))
    b.append(f'<rect x="72" y="266" width="856" height="1" fill="url(#seam)"/>')
    b.append(text(72, 294, "AGPL-3.0 · ANDROID 13+ · CAMERAX 1.7", 10.5, INK_QUIET,
                 500, family="mono", tracking="1.4"))

    # 右侧：两个线框，小的那个是被验证的画中画
    b.append(box(660, 86, 258, 152, LINE_CONTROL, "none", 6))
    b.append(box(690, 150, 120, 84, BORDER_STRONG, NODE_FILL, 4))
    for cx, cy, dx, dy in [(690, 150, 1, 1), (810, 150, -1, 1), (690, 234, 1, -1), (810, 234, -1, -1)]:
        b.append(path(f"M{cx + dx * 12} {cy} L{cx} {cy} L{cx} {cy + dy * 12}", ICE, 1.2))
    b.append(led(760, 120, 3))

    # 字标裁剪路径需要字形本身，放在 defs 之后追加
    body = "\n".join(b)
    clip = ('<clipPath id="wmClip">'
            f'<text x="72" y="{wm_y}" font-family="{SANS}" font-size="56" '
            f'font-weight="600" letter-spacing="-1.4">Project.UltraCam</text></clipPath>')
    svg = canvas(W, H, b, style=font_face({"sora": (400, 500, 600), "mono": (500,)}))
    return svg.replace("<defs>\n", "<defs>\n" + clip + "\n", 1)


# ─────────────────────────────────────────────────────────── 2. 架构全景
def build_architecture() -> str:
    W, H = 1000, 430
    stages = [
        ("01", "能力探测", ["并发能力标志", "可用组合枚举"]),
        ("02", "会话编排", ["双摄 / 单摄", "生命周期 owner"]),
        ("03", "采集", ["Preview ×2", "ImageCapture ×2"]),
        ("04", "合成与风格", ["画中画合成", "3D LUT · 颗粒"]),
        ("05", "落盘与再编辑", ["原图 + 参数", "AGSL 重渲染"]),
    ]
    b = [hair(0, 0, W, "rgba(255,255,255,0.08)"),
         hair(H - 1, 0, W, "rgba(255,255,255,0.08)")]
    b.append(kicker(57, 62, "ARCHITECTURE"))
    b.append(text(57, 104, "架构全景", 24, INK, 500, tracking="-0.8"))
    b.append(text(57, 130, "一次能力探测，两条采集管线，一个渲染内核", 13, INK_SUBTLE))

    bw, bh, top, gap = 150, 120, 172, 34
    for i, (idx, title, lines) in enumerate(stages):
        x = 57 + i * (bw + gap)
        b.append(box(x, top, bw, bh))
        if i == 0:
            b.append(f'<path d="M{x + 1} {top + 0.5} L{x + bw - 1} {top + 0.5}" stroke="{ICE}" '
                     f'stroke-width="1.5" opacity="0.9"/>')
        b.append(text(x + 16, top + 30, idx, 10.5, INK_MUTED, 500, family="mono", tracking="1.2"))
        b.append(text(x + 16, top + 58, title, 15, INK, 500))
        check("arch-title", title, 15, bw - 32, bold=True)
        for j, line in enumerate(lines):
            mono = "ImageCapture" in line or "Preview" in line or "AGSL" in line or "LUT" in line
            b.append(text(x + 16, top + 84 + j * 21, line,
                          11.5 if mono else 12.5, INK_SUPPORT, family="mono" if mono else "sans"))
            check("arch-line", line, 12.5, bw - 30)
        if i < len(stages) - 1:
            cy = top + 56
            b.append(path(f"M{x + bw} {cy} L{x + bw + gap} {cy}", LINE_CONTROL, 1))
            b.append(f'<circle cx="{x + bw + gap / 2}" cy="{cy}" r="2.5" fill="{VOID}" '
                     f'stroke="{INK_SECONDARY}" stroke-width="1"/>')

    # 降级阶梯：一行文字，不用盒子
    b.append(hair(334, 57, 943))
    b.append(text(57, 366, "降级阶梯", 11, INK_QUIET, 500, family="mono", tracking="1.2"))
    steps = [("01", "双摄并发 · 实时风格", False), ("02", "双摄并发 · 后处理", False),
             ("03", "顺序拍摄 · 合成", True), ("04", "单摄 · 说明原因", False)]
    for i, (idx, label, amber) in enumerate(steps):
        x = 149 + i * 205
        if amber:
            b.append(f'<circle cx="{x - 12}" cy="{362}" r="2.5" fill="{AMBER}"/>')
        b.append(text(x, 366, idx, 10.5, INK_MUTED, 500, family="mono", tracking="1.2"))
        b.append(text(x + 22, 366, label, 12.5, AMBER if amber else INK_SUPPORT))
        check("arch-step", label, 12.5, 180)

    b.append(crosshair(57, 334, 4))
    b.append(crosshair(943, 334, 4))
    return canvas(W, H, b, style=font_face({"sora": (400, 500), "mono": (500,)}))


# ─────────────────────────────────────────────────────────── 3. 拍摄流程
def build_flow() -> str:
    W, H = 1000, 430
    b = [hair(0, 0, W, "rgba(255,255,255,0.08)"),
         hair(H - 1, 0, W, "rgba(255,255,255,0.08)")]
    b.append(kicker(72, 62, "CAPTURE FLOW"))
    b.append(text(72, 104, "一次快门的完整旅程", 24, INK, 500, tracking="-0.8"))

    y = 168
    xs = [96, 300, 520, 720, 904]
    labels = ["按下快门", "能力探测", "双摄并发", "GPU 合成", "已保存"]
    anchors = ["start", "middle", "middle", "middle", "end"]

    b.append(path(f"M{xs[0]} {y} L{xs[-1]} {y}", INK, 1.8))
    b.append(glow_path(f"M{xs[1]} {y} L{xs[2]} {y}"))
    for i, (x, label, anchor) in enumerate(zip(xs, labels, anchors)):
        if i == len(xs) - 1:
            b.append(terminal(x, y))
        elif i == 2:
            # 已验证的那一段：6px 冰蓝 LED，图里唯一会发光的东西
            b.append(f'<circle cx="{x}" cy="{y}" r="8" fill="none" stroke="{ICE}" '
                     f'stroke-opacity="0.35" stroke-width="1"/>')
            b.append(led(x, y, 3))
        else:
            b.append(node(x, y))
        b.append(text(x, y - 22, label, 14, INK, 500, anchor=anchor))
        check("flow-title", label, 14, 180, bold=True)

    # 不支持并发时的分支
    bx, by, bw2, bh2 = 200, 286, 200, 72
    b.append(path(f"M{xs[1]} {y + 6} L{xs[1]} {by}", DEVIATE, 1.6, dash="4 4"))
    b.append(text(xs[1] + 12, 236, "不支持", 10.5, INK_MUTED, 500, family="mono", tracking="1.2"))
    b.append(box(bx, by, bw2, bh2, f"rgba({AMBER_RGB},0.35)", "none"))
    b.append(text(bx + 20, by + 30, "顺序拍摄", 14, INK, 500))
    b.append(text(bx + 20, by + 52, "需要你翻转手机", 12, AMBER))
    b.append(path(f"M{bx + bw2} {by + bh2 / 2} L{xs[3]} {by + bh2 / 2}", DEVIATE, 1.6, dash="4 4"))
    b.append(path(f"M{xs[3]} {by + bh2 / 2} L{xs[3]} {y + 8}", DEVIATE, 1.6, dash="4 4"))

    # 图例
    b.append(hair(382, 72, 928))
    b.append(f'<circle cx="76" cy="410" r="2.5" fill="{ICE}"/>')
    b.append(text(88, 414, "已验证 · 自动", 11.5, INK_SUPPORT))
    b.append(f'<circle cx="216" cy="410" r="2.5" fill="{AMBER}"/>')
    b.append(text(228, 414, "需要人介入 · 手动", 11.5, INK_SUPPORT))
    b.append(text(928, 414, "照片两路采集后再合成，视频才走官方合成", 11.5, INK_QUIET, anchor="end"))

    return canvas(W, H, b, style=font_face({"sora": (400, 500), "mono": (500,)}))


# ─────────────────────────────────────────────────────────── 4. 界面示意
def build_ui() -> str:
    W, H = 1000, 600
    b = [hair(0, 0, W, "rgba(255,255,255,0.08)"),
         hair(H - 1, 0, W, "rgba(255,255,255,0.08)")]
    b.append(kicker(72, 62, "INTERFACE"))
    b.append(text(72, 104, "拍摄界面示意", 24, INK, 500, tracking="-0.8"))
    b.append(text(72, 130, "取景、风格、版式同屏完成", 13, INK_SUBTLE))

    px, py, pw, ph = 360, 168, 280, 380
    b.append(box(px, py, pw, ph, BORDER_STRONG, "none", 14))
    sx, sy, sw, sh = px + 12, py + 12, pw - 24, ph - 24
    b.append(box(sx, sy, sw, sh, "rgba(255,255,255,0.09)", "none", 8))

    # 顶部状态：三块文字占位
    x = sx + 14
    for w_ in (46, 26, 38):
        b.append(f'<rect x="{x}" y="{sy + 14}" width="{w_}" height="14" rx="4" '
                 f'fill="rgba(255,255,255,0.10)"/>')
        x += w_ + 8

    # 画中画：四角冰蓝角标框出被验证的区域
    iw, ih = 104, 74
    ix, iy = sx + sw - iw - 20, sy + 176
    b.append(box(ix, iy, iw, ih, LINE_CONTROL, NODE_FILL, 4))
    for cx, cy, dx, dy in [(ix, iy, 1, 1), (ix + iw, iy, -1, 1),
                           (ix, iy + ih, 1, -1), (ix + iw, iy + ih, -1, -1)]:
        b.append(path(f"M{cx + dx * 11} {cy} L{cx} {cy} L{cx} {cy + dy * 11}", ICE, 1.2))

    # 底部控制
    bar = sy + sh - 90
    b.append(hair(bar, sx, sx + sw, HAIRLINE))
    b.append(f'<rect x="{sx + 14}" y="{bar + 16}" width="38" height="12" rx="3" fill="rgba(255,255,255,0.26)"/>')
    b.append(f'<rect x="{sx + 60}" y="{bar + 16}" width="38" height="12" rx="3" fill="rgba(255,255,255,0.09)"/>')

    for i in range(5):
        cx = sx + 14 + i * 24
        cy = bar + 62
        if i == 0:
            b.append(f'<circle cx="{cx}" cy="{cy}" r="11" fill="none" stroke="{ICE}" stroke-width="1"/>')
            b.append(f'<circle cx="{cx}" cy="{cy}" r="6" fill="{ICE}"/>')
        else:
            b.append(f'<circle cx="{cx}" cy="{cy}" r="7" fill="rgba(255,255,255,0.22)"/>')

    # 唯一的实心：快门
    shut = (sx + sw - 46, bar + 58)
    b.append(f'<circle cx="{shut[0]}" cy="{shut[1]}" r="16" fill="{INK}" fill-opacity="0.95"/>')

    # 标注
    callouts = [
        ("01", "状态 · 双摄 / 焦段 / 实测分辨率", 296, 200, sx + 14, sy + 21, "end"),
        ("02", "画中画 · 可拖动 / 圆角 / 描边", 648, 372, ix + iw, iy + 16, "start"),
        ("03", "风格条 · 十款预设 / 强度记忆", 296, 492, sx + 14, bar + 62, "end"),
        ("04", "快门 · 唯一的实心", 648, 486, shut[0] + 18, shut[1], "start"),
    ]
    for idx, label, tx, ty, lx, ly, anchor in callouts:
        dx = -12 if anchor == "end" else 12
        b.append(text(tx + dx, ty - 2, idx, 10, INK_MUTED, 500, anchor=anchor,
                      family="mono", tracking="1.2"))
        b.append(text(tx + dx, ty + 18, label, 12.5, INK_SUPPORT, anchor=anchor))
        check("ui", label, 12.5, 240)
        b.append(path(f"M{lx} {ly} L{tx} {ty + 8}", "rgba(255,255,255,0.18)", 1))

    b.append(text(72, 578, "WIREFRAME · 非真实截图", 10, INK_QUIET, 500,
                  family="mono", tracking="1.2"))
    return canvas(W, H, b, style=font_face({"sora": (400, 500), "mono": (500,)}))


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    for name, fn in [("banner.svg", build_banner),
                     ("architecture.svg", build_architecture),
                     ("flow.svg", build_flow),
                     ("ui.svg", build_ui)]:
        content = fn()
        ET.fromstring(content)
        (OUT / name).write_text(content, encoding="utf-8")
        print(f"wrote docs/assets/{name} ({len(content) // 1024} KiB)")
    if _problems:
        print("\n文本宽度问题：")
        for p in _problems:
            print(" -", p)
        raise SystemExit(1)


if __name__ == "__main__":
    main()
