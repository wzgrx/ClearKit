#!/usr/bin/env python3
"""
SVG → Android VectorDrawable（主题图标 ic_launcher_monochrome.xml、快速设置磁贴、通知小图标用）。只用 Python 标准库。

    python3 tools/svg2vector.py 线稿.svg -o ic_launcher_monochrome.xml               # 自适应图标：108dp 画布，内容缩进中间 60%
    python3 tools/svg2vector.py 线稿.svg -o ic_tile.xml --size 24 --fit 0.9          # 24dp 小图标
    python3 tools/svg2vector.py --batch-dir icons/svg -o app/src/main/res/drawable   # 整目录批量转换

支持：<path>（含 SVGO 紧凑弧线标志位）、<rect>（含 SVG 规范半径限幅）、<circle>、<ellipse>、<line>、<polygon>、<polyline>、
<defs> + <use href="#id" x y> 引用展开、<g> 级联 translate / scale 与 opacity / fill-opacity / stroke-opacity 透明度。
颜色一律输出成黑色（主题图标和磁贴由系统上色）；fill="none" 的只保留描边。
不支持：渐变、滤镜、蒙版、文字、旋转变换（先在绘图软件里“转为路径”）。
"""
import argparse
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET

SVG_NS = '{http://www.w3.org/2000/svg}'
XLINK_NS = '{http://www.w3.org/1999/xlink}'
NUM_RE = re.compile(r'[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?')
CMD_RE = re.compile(r'[MmLlHhVvCcSsQqTtAaZz]')
FLAG_RE = re.compile(r'[01]')
SEP_RE = re.compile(r'[\s,]+')
ARGC = {'M': 2, 'L': 2, 'H': 1, 'V': 1, 'C': 6, 'S': 4, 'Q': 4, 'T': 2, 'A': 7, 'Z': 0}


def num(v, default=0.0):
    if v is None:
        return default
    m = re.match(r'\s*([-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?)', str(v))
    return float(m.group(1)) if m else default


def fmt(x):
    s = f'{x:.3f}'.rstrip('0').rstrip('.')
    return s if s not in ('-0', '') else '0'


def parse_transform(t):
    """只认 translate 和 scale，返回 (sx, sy, tx, ty)。"""
    sx = sy = 1.0
    tx = ty = 0.0
    for kind, args in re.findall(r'(translate|scale|rotate|matrix|skew\w*)\s*\(([^)]*)\)', t or ''):
        vals = [float(x) for x in NUM_RE.findall(args)]
        if kind == 'translate' and vals:
            tx += vals[0] * sx
            ty += (vals[1] if len(vals) > 1 else 0.0) * sy
        elif kind == 'scale' and vals:
            sx *= vals[0]
            sy *= vals[1] if len(vals) > 1 else vals[0]
        elif kind not in ('translate', 'scale'):
            sys.exit(f'不支持 {kind} 变换：先在绘图软件里把形状转成路径、去掉变换')
    return sx, sy, tx, ty


def _skip_sep(s, pos):
    m = SEP_RE.match(s, pos)
    return m.end() if m else pos


def _read_number(s, pos):
    pos = _skip_sep(s, pos)
    m = NUM_RE.match(s, pos)
    if not m:
        return None, pos
    return float(m.group(0)), m.end()


def _read_flag(s, pos):
    pos = _skip_sep(s, pos)
    m = FLAG_RE.match(s, pos)
    if not m:
        return None, pos
    return int(m.group(0)), m.end()


def transform_path(d, sx, sy, tx, ty):
    """把路径里的坐标按 (sx, sy, tx, ty) 变换（首条相对 m 按绝对原点平移，后续隐式坐标保留相对 l；支持紧凑弧线标志位与镜像翻转）。"""
    out = []
    pos = 0
    length = len(d)
    cmd = None
    first_cmd = True
    need_emit_implicit_l = False
    flip_sweep = (sx * sy) < 0

    while True:
        pos = _skip_sep(d, pos)
        if pos >= length:
            break
        start_pos = pos
        cm = CMD_RE.match(d, pos)
        explicit_cmd = False
        if cm:
            explicit_cmd = True
            cmd = cm.group(0)
            pos = cm.end()
            need_emit_implicit_l = False
            if cmd in 'Zz':
                out.append(cmd)
                cmd = None
                first_cmd = False
                continue
        if cmd is None:
            sys.exit('路径数据格式不对：' + d[pos : pos + 40])

        up = cmd.upper()
        rel = cmd.islower()
        if explicit_cmd:
            if first_cmd and cmd == 'm':
                # SVG 规范：首条相对 m 的首组坐标视为绝对坐标（需叠加画布平移），后续隐式坐标仍为相对 l
                out.append('M')
                rel = False
                need_emit_implicit_l = True
            else:
                out.append(cmd)
        elif need_emit_implicit_l:
            out.append('l')
            need_emit_implicit_l = False
        first_cmd = False

        if up == 'A':
            rx, pos = _read_number(d, pos)
            ry, pos = _read_number(d, pos)
            rot, pos = _read_number(d, pos)
            large, pos = _read_flag(d, pos)
            sweep, pos = _read_flag(d, pos)
            x, pos = _read_number(d, pos)
            y, pos = _read_number(d, pos)
            if None in (rx, ry, rot, large, sweep, x, y):
                sys.exit('路径弧线参数不足或格式错误：' + d[start_pos : start_pos + 40])
            final_rot = -rot if flip_sweep else rot
            final_sweep = (1 - sweep) if flip_sweep else sweep
            out += [
                fmt(rx * abs(sx)), fmt(ry * abs(sy)), fmt(final_rot),
                str(large), str(final_sweep),
                fmt(x * sx + (0 if rel else tx)), fmt(y * sy + (0 if rel else ty)),
            ]
        else:
            n = ARGC[up]
            args = []
            for _ in range(n):
                val, pos = _read_number(d, pos)
                if val is None:
                    break
                args.append(val)
            if len(args) < n:
                sys.exit(f'路径命令 {cmd} 参数不足或格式错误：' + d[start_pos : start_pos + 40])
            if up in 'MLT':
                x, y = args
                out += [fmt(x * sx + (0 if rel else tx)), fmt(y * sy + (0 if rel else ty))]
            elif up == 'H':
                out.append(fmt(args[0] * sx + (0 if rel else tx)))
            elif up == 'V':
                out.append(fmt(args[0] * sy + (0 if rel else ty)))
            elif up in 'CSQ':
                for k in range(0, n, 2):
                    out += [fmt(args[k] * sx + (0 if rel else tx)), fmt(args[k + 1] * sy + (0 if rel else ty))]

        if pos <= start_pos:
            sys.exit('路径数据格式不对：' + d[start_pos : start_pos + 40])

        if up == 'M':
            cmd = 'l' if cmd.islower() else 'L'
    return ' '.join(out)


def shape_to_d(el):
    tag = el.tag.replace(SVG_NS, '')
    g = el.get
    if tag == 'path':
        return g('d')
    if tag == 'rect':
        x, y, w, h = num(g('x')), num(g('y')), num(g('width')), num(g('height'))
        if w <= 0 or h <= 0:
            return None
        rx = min(max(0.0, num(g('rx'), num(g('ry')))), w / 2.0)
        ry = min(max(0.0, num(g('ry'), rx)), h / 2.0)
        if rx <= 0 or ry <= 0:
            return f'M{x},{y} H{x + w} V{y + h} H{x} Z'
        return (
            f'M{x + rx},{y} H{x + w - rx} A{rx},{ry} 0 0 1 {x + w},{y + ry} '
            f'V{y + h - ry} A{rx},{ry} 0 0 1 {x + w - rx},{y + h} '
            f'H{x + rx} A{rx},{ry} 0 0 1 {x},{y + h - ry} '
            f'V{y + ry} A{rx},{ry} 0 0 1 {x + rx},{y} Z'
        )
    if tag in ('circle', 'ellipse'):
        cx, cy = num(g('cx')), num(g('cy'))
        rx = num(g('r')) if tag == 'circle' else num(g('rx'))
        ry = num(g('r')) if tag == 'circle' else num(g('ry'))
        if rx <= 0 or ry <= 0:
            return None
        return f'M{cx - rx},{cy} A{rx},{ry} 0 1 0 {cx + rx},{cy} A{rx},{ry} 0 1 0 {cx - rx},{cy} Z'
    if tag == 'line':
        return f'M{num(g("x1"))},{num(g("y1"))} L{num(g("x2"))},{num(g("y2"))}'
    if tag in ('polygon', 'polyline'):
        pts = NUM_RE.findall(g('points') or '')
        if len(pts) < 2:
            return None
        if len(pts) % 2 != 0:
            sys.exit(f'{tag} 的 points 坐标数量必须为偶数：{g("points")}')
        pairs = [f'{pts[k]},{pts[k + 1]}' for k in range(0, len(pts), 2)]
        return 'M' + ' L'.join(pairs) + (' Z' if tag == 'polygon' else '')
    return None


def style_of(el, inherited):
    st = dict(inherited)
    base_opacity = float(st.get('_opacity', 1.0))
    # 先应用 SVG 展示属性，再应用更高优先级的内联 style 属性，且同一元素的 opacity 只乘一次
    elem_opacity = el.get('opacity')
    for k in ('fill', 'stroke', 'stroke-width', 'stroke-linecap', 'stroke-linejoin', 'fill-rule', 'fill-opacity', 'stroke-opacity'):
        v = el.get(k)
        if v is not None:
            st[k] = v.strip()
    inline = dict(re.findall(r'([\w-]+)\s*:\s*([^;]+)', el.get('style') or ''))
    for k, v in inline.items():
        key = k.strip().lower()
        val = v.strip()
        if key == 'opacity':
            elem_opacity = val
        else:
            st[key] = val
    if elem_opacity is not None:
        base_opacity *= max(0.0, min(1.0, num(elem_opacity, 1.0)))
    st['_opacity'] = base_opacity
    return st


def index_ids(root):
    mapping = {}
    for el in root.iter():
        eid = el.get('id')
        if eid:
            mapping[eid] = el
    return mapping


def walk(el, inherited, xf, out, ids, depth=0):
    if depth > 16:
        return
    tag = el.tag.replace(SVG_NS, '')
    if tag in ('defs', 'title', 'desc', 'metadata'):
        return
    st = style_of(el, inherited)
    sx, sy, tx, ty = xf
    a, b, c, d = parse_transform(el.get('transform'))
    xf2 = (sx * a, sy * b, tx + c * sx, ty + d * sy)
    if tag == 'use':
        href = (el.get('href') or el.get(XLINK_NS + 'href') or '').strip()
        if href.startswith('#'):
            target = ids.get(href[1:])
            if target is not None:
                ux, uy = num(el.get('x')), num(el.get('y'))
                xf_use = (xf2[0], xf2[1], xf2[2] + ux * xf2[0], xf2[3] + uy * xf2[1])
                walk(target, st, xf_use, out, ids, depth + 1)
        return
    dd = shape_to_d(el)
    if dd:
        if tag == 'line':
            st = dict(st, fill='none')
        out.append((transform_path(dd, *xf2), st, xf2))
    for child in el:
        walk(child, st, xf2, out, ids, depth + 1)


def convert(svg_path, size, fit, viewport=None):
    root = ET.parse(svg_path).getroot()
    vb = root.get('viewBox')
    if vb:
        vb_vals = [float(x) for x in NUM_RE.findall(vb)]
        if len(vb_vals) != 4:
            sys.exit(f'SVG viewBox 格式不对：{vb}')
        vx, vy, vw, vh = vb_vals
    else:
        vx, vy, vw, vh = 0.0, 0.0, num(root.get('width'), 24.0), num(root.get('height'), 24.0)
    if vw <= 0 or vh <= 0:
        sys.exit('SVG 画布宽高必须大于 0')
    box = viewport or size
    s = box * fit / max(vw, vh)
    ox = (box - vw * s) / 2 - vx * s
    oy = (box - vh * s) / 2 - vy * s
    shapes = []
    ids = index_ids(root)
    walk(root, {'fill': '#000', '_opacity': 1.0}, (s, s, ox, oy), shapes, ids)
    if not shapes:
        sys.exit('SVG 里没有能用的形状')
    lines = [
        '<?xml version="1.0" encoding="utf-8"?>',
        '<!-- 由 clear-kit/tools/svg2vector.py 生成 -->',
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
        f'    android:width="{fmt(size)}dp" android:height="{fmt(size)}dp"',
        f'    android:viewportWidth="{fmt(box)}" android:viewportHeight="{fmt(box)}">',
    ]
    for d, st, xf in shapes:
        attrs = []
        fill = st.get('fill', '#000')
        stroke = st.get('stroke')
        group_alpha = float(st.get('_opacity', 1.0))
        if fill and fill != 'none':
            attrs.append('android:fillColor="#FF000000"')
            fa = max(0.0, min(1.0, group_alpha * num(st.get('fill-opacity'), 1.0)))
            if fa < 0.999:
                attrs.append(f'android:fillAlpha="{fmt(fa)}"')
            if st.get('fill-rule') == 'evenodd':
                attrs.append('android:fillType="evenOdd"')
        if stroke and stroke != 'none':
            attrs.append('android:strokeColor="#FF000000"')
            sa = max(0.0, min(1.0, group_alpha * num(st.get('stroke-opacity'), 1.0)))
            if sa < 0.999:
                attrs.append(f'android:strokeAlpha="{fmt(sa)}"')
            scale_avg = (abs(xf[0]) + abs(xf[1])) / 2.0
            attrs.append(f'android:strokeWidth="{fmt(num(st.get("stroke-width"), 1) * scale_avg)}"')
            cap = st.get('stroke-linecap')
            if cap in ('round', 'square', 'butt'):
                attrs.append(f'android:strokeLineCap="{cap}"')
            join = st.get('stroke-linejoin')
            if join in ('round', 'bevel', 'miter'):
                attrs.append(f'android:strokeLineJoin="{join}"')
        if not attrs:
            continue
        lines.append('    <path ' + ' '.join(attrs))
        lines.append(f'        android:pathData="{d}" />')
    lines.append('</vector>')
    return '\n'.join(lines) + '\n'


def convert_batch(in_dir: Path, out_dir: Path, size: float, fit: float) -> list[Path]:
    svgs = sorted(p for p in in_dir.iterdir() if p.is_file() and p.suffix.lower() == '.svg') if in_dir.is_dir() else []
    if not svgs:
        sys.exit(f'目录 {in_dir} 下未找到任何 .svg 文件')
    # 先构造全部目标映射并检测大小写不敏感重名冲突，避免静默覆盖
    plan: list[tuple[Path, Path]] = []
    seen: dict[str, Path] = {}
    for svg in svgs:
        safe_name = re.sub(r'[^a-z0-9_]+', '_', svg.stem.lower()).strip('_') or 'icon'
        if not safe_name.startswith('ic_'):
            safe_name = f'ic_{safe_name}'
        dest = out_dir / f'{safe_name}.xml'
        key = dest.name.lower()
        if key in seen:
            sys.exit(f'批量转换输出文件重名冲突：{seen[key].name} 与 {svg.name} 均映射到 {dest.name}')
        seen[key] = svg
        plan.append((svg, dest))
    out_dir.mkdir(parents=True, exist_ok=True)
    written = []
    for svg, dest in plan:
        dest.write_text(convert(str(svg), size, fit), encoding='utf-8', newline='\n')
        written.append(dest)
    return written


def main():
    ap = argparse.ArgumentParser(description='SVG → Android VectorDrawable')
    ap.add_argument('svg', nargs='?', help='单个输入 SVG 文件路径（与 --batch-dir 二选一）')
    ap.add_argument('--batch-dir', help='批量转换整个目录下的全部 .svg 文件')
    ap.add_argument('-o', '--out', required=True, help='输出 XML 文件路径，或 --batch-dir 时的输出目录')
    ap.add_argument('--size', type=float, default=108, help='输出尺寸（dp），自适应图标用 108，小图标用 24')
    ap.add_argument('--fit', type=float, default=None, help='内容占画布的比例；108 默认 0.6（安全区），其它默认 0.9')
    a = ap.parse_args()
    fit = a.fit if a.fit is not None else (0.6 if a.size == 108 else 0.9)
    if a.batch_dir:
        written = convert_batch(Path(a.batch_dir), Path(a.out), a.size, fit)
        print(f'已批量生成 {len(written)} 个矢量文件到 {a.out}')
    elif a.svg:
        xml = convert(a.svg, a.size, fit)
        out_path = Path(a.out)
        out_path.parent.mkdir(parents=True, exist_ok=True)
        out_path.write_text(xml, encoding='utf-8', newline='\n')
        print('已写入', out_path)
    else:
        ap.error('请提供单个 SVG 文件，或使用 --batch-dir 指定目录')


if __name__ == '__main__':
    main()
