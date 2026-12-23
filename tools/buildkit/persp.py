"""Perspective pictures of a scene as a player standing in it would see it, for review (never shipped): the temple's
sky behind, distance fog, every face shaded by its side, darker under cover, brighter near a lamp.

Standard library only; run every tool here with `python -I`. The scene is cells {(x, y, z): (name, rotation)} in
blocks over the hub's floor (Y 0 the floor's own layer), as iso.Scene holds them; `Faces` gathers what can be seen
once, `render` draws one view of it, `write_png` saves the pixels and `svg` frames them under a title.

- A full block shows the faces no opaque full block hides; any other block is the boxes its hitbox fills (blockinfo),
  turned by its rotation, except grass, flowers, ferns and bushes, drawn as a small tuft so a meadow reads as one.
- Colour is the game's own computed one (TextureComputedColor). A face whose open side has an opaque block somewhere
  above it is under cover and darker, lifted again within LIGHT_RADIUS blocks of a block that gives light; a block
  that gives light is drawn bright in its light's colour.
- The sky runs from the weather's fog colour at the horizon to its top colour overhead, a warm band low on the
  horizon from its sunset colour; fog thickens linearly over the weather's FogDistance.
- It cannot draw the game's textures, clouds, the sun or moon, particles (the temple's sparks), shadows the sun casts,
  or light spreading the way the game spreads it: those are described in words where a picture needs them.
"""
import base64
import html
import math
import struct
import zlib

from .iso import seen

DIRS = ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1))
SIDE_SHADE = (0.80, 0.70, 1.0, 0.5, 0.88, 0.64)
COVER = 0.55
LIGHT_RADIUS = 7
TUFTS = ("Plant_Grass", "Plant_Flower", "Plant_Fern", "Plant_Bush")
TUFT = ((0.25, 0.0, 0.25), (0.75, 0.55, 0.75))
NEAR = 0.05

# The Forgotten Temple's weather (Server/Weathers/Forgotten_Temple.json) at the hub's fixed hour, 08:00: its sky top,
# its fog colour, its sunset colour half faded, and its FogDistance.
TEMPLE_SKY = {"top": (28, 48, 157), "fog": (150, 203, 247), "glow": (255, 139, 74), "fog_near": -32.0,
              "fog_far": 512.0}


def _mix(a, b, t):
    return tuple(int(round(a[i] + (b[i] - a[i]) * t)) for i in range(3))


class Faces:
    """Every face of the scene that can be seen from somewhere, with its shaded colour, built once for many views."""

    def __init__(self, info, cells, light_radius=LIGHT_RADIUS):
        drawn = {name: seen(info, name) for name in {b[0] for b in cells.values()}}
        cells = {c: b for c, b in cells.items() if drawn[b[0]]}
        opaque = set()
        tops = {}
        lights = []
        for c, (name, _) in cells.items():
            blk = info.get(name)
            if blk.opaque:
                opaque.add(c)
                k = (c[0], c[2])
                if tops.get(k, -10 ** 9) < c[1]:
                    tops[k] = c[1]
            if blk.light:
                lights.append(c)
        offsets = []
        r = light_radius
        for dx in range(-r, r + 1):
            for dy in range(-r, r + 1):
                for dz in range(-r, r + 1):
                    d = math.sqrt(dx * dx + dy * dy + dz * dz)
                    if d <= r:
                        offsets.append((dx, dy, dz, 1.0 - d / r))
        lit = {}
        for lx, ly, lz in lights:
            for dx, dy, dz, v in offsets:
                k = (lx + dx, ly + dy, lz + dz)
                if lit.get(k, 0.0) < v:
                    lit[k] = v
        self.faces = faces = []
        for (x, y, z), (name, rot) in cells.items():
            blk = info.get(name)
            if blk.light:
                rgb = _mix(blk.rgb, blk.light, 0.6)
                glow = True
            else:
                rgb = blk.rgb
                glow = False
            if blk.full:
                for i, (dx, dy, dz) in enumerate(DIRS):
                    n = (x + dx, y + dy, z + dz)
                    if n in opaque:
                        continue
                    f = 1.0 if glow else SIDE_SHADE[i] * _cover(n, tops, lit)
                    faces.append((i, x, y, z, x + 1, y + 1, z + 1) + _shade(rgb, f))
                continue
            boxes = [TUFT] if name.startswith(TUFTS) else blk.turned(rot)
            f_cover = 1.0 if glow else _cover((x, y, z), tops, lit)
            for (bx0, by0, bz0), (bx1, by1, bz1) in boxes:
                for i in range(6):
                    f = f_cover * (1.0 if glow else SIDE_SHADE[i])
                    faces.append((i, x + bx0, y + by0, z + bz0, x + bx1, y + by1, z + bz1) + _shade(rgb, f))


def _cover(cell, tops, lit):
    """The light on a face whose open side is `cell`: full outdoors, less under cover unless a lamp is near."""
    if tops.get((cell[0], cell[2]), -10 ** 9) <= cell[1]:
        return 1.0
    return COVER + (1.0 - COVER) * lit.get(cell, 0.0)


def _shade(rgb, f):
    return tuple(max(0, min(255, int(c * f))) for c in rgb)


def _corners(i, x0, y0, z0, x1, y1, z1):
    """The face's four corners and its outward normal."""
    if i == 0:
        return ((x1, y0, z0), (x1, y1, z0), (x1, y1, z1), (x1, y0, z1)), (1, 0, 0)
    if i == 1:
        return ((x0, y0, z0), (x0, y0, z1), (x0, y1, z1), (x0, y1, z0)), (-1, 0, 0)
    if i == 2:
        return ((x0, y1, z0), (x0, y1, z1), (x1, y1, z1), (x1, y1, z0)), (0, 1, 0)
    if i == 3:
        return ((x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1)), (0, -1, 0)
    if i == 4:
        return ((x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1)), (0, 0, 1)
    return ((x0, y0, z0), (x0, y1, z0), (x1, y1, z0), (x1, y0, z0)), (0, 0, -1)


def _clip_near(cam):
    """The polygon `cam` (camera space) cut to the part in front of the near plane."""
    out = []
    n = len(cam)
    for j in range(n):
        a = cam[j]
        b = cam[(j + 1) % n]
        ina, inb = a[2] >= NEAR, b[2] >= NEAR
        if ina:
            out.append(a)
        if ina != inb:
            t = (NEAR - a[2]) / (b[2] - a[2])
            out.append((a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, NEAR))
    return out


def render(faces, eye, yaw, pitch, width=1280, height=720, fov=70.0, sky=TEMPLE_SKY, outline=True):
    """One view: the eye at `eye` (blocks), looking along `yaw` (0 north, 90 west, 180 south, 270 east, as a spot's
    Yaw reads) tipped up by `pitch` degrees, `fov` across. Returns the pixels, RGB rows top down, as a bytearray."""
    ex, ey, ez = eye
    cyw, syw = math.cos(math.radians(yaw)), math.sin(math.radians(yaw))
    cp, sp = math.cos(math.radians(pitch)), math.sin(math.radians(pitch))
    fx, fy, fz = -syw * cp, sp, -cyw * cp
    rl = math.hypot(fz, fx)
    rx, rz = -fz / rl, fx / rl
    ux, uy, uz = -rz * fy, rz * fx - rx * fz, rx * fy
    hw, hh = width / 2.0, height / 2.0
    focal = hw / math.tan(math.radians(fov) / 2.0)
    tanx, tany = hw / focal, hh / focal
    fog = sky["fog"]
    fog_near, fog_far = sky["fog_near"], sky["fog_far"]
    far = fog_far + 32.0
    buf = bytearray(width * height * 3)
    for row in range(height):
        wy = uy * (hh - row - 0.5) / focal + fy
        wl = math.sqrt((ux * (hh - row - 0.5) / focal + fx) ** 2 + wy * wy
                       + (uz * (hh - row - 0.5) / focal + fz) ** 2)
        elev = math.asin(max(-1.0, min(1.0, wy / wl)))
        if elev < 0:
            c = _mix(fog, (0, 0, 0), min(0.2, -elev * 0.5))
        else:
            c = _mix(fog, sky["top"], min(1.0, elev / 1.2) ** 0.6)
        c = _mix(c, sky["glow"], 0.3 * max(0.0, 1.0 - abs(elev) / 0.2))
        buf[row * width * 3:(row + 1) * width * 3] = bytes(c) * width
    zb = [0.0] * (width * height)
    for face in faces.faces:
        i, x0, y0, z0, x1, y1, z1, r, g, b = face
        if i == 0:
            if ex <= x1:
                continue
            cx, cy, cz = x1, (y0 + y1) * 0.5, (z0 + z1) * 0.5
        elif i == 1:
            if ex >= x0:
                continue
            cx, cy, cz = x0, (y0 + y1) * 0.5, (z0 + z1) * 0.5
        elif i == 2:
            if ey <= y1:
                continue
            cx, cy, cz = (x0 + x1) * 0.5, y1, (z0 + z1) * 0.5
        elif i == 3:
            if ey >= y0:
                continue
            cx, cy, cz = (x0 + x1) * 0.5, y0, (z0 + z1) * 0.5
        elif i == 4:
            if ez <= z1:
                continue
            cx, cy, cz = (x0 + x1) * 0.5, (y0 + y1) * 0.5, z1
        else:
            if ez >= z0:
                continue
            cx, cy, cz = (x0 + x1) * 0.5, (y0 + y1) * 0.5, z0
        vx, vy, vz = cx - ex, cy - ey, cz - ez
        dz = vx * fx + vy * fy + vz * fz
        if dz < -1.5 or dz > far:
            continue
        lim = dz * tanx + 1.5
        dx = vx * rx + vz * rz
        if dx > lim or -dx > lim:
            continue
        lim = dz * tany + 1.5
        dy = vx * ux + vy * uy + vz * uz
        if dy > lim or -dy > lim:
            continue
        quad, (nx, ny, nz) = _corners(i, x0, y0, z0, x1, y1, z1)
        cam = []
        for qx, qy, qz in quad:
            wx, wy, wz = qx - ex, qy - ey, qz - ez
            cam.append((wx * rx + wz * rz, wx * ux + wy * uy + wz * uz, wx * fx + wy * fy + wz * fz))
        if min(p[2] for p in cam) < NEAR:
            cam = _clip_near(cam)
            if len(cam) < 3:
                continue
        ncx = nx * rx + nz * rz
        ncy = nx * ux + ny * uy + nz * uz
        ncz = nx * fx + ny * fy + nz * fz
        k = ncx * cam[0][0] + ncy * cam[0][1] + ncz * cam[0][2]
        if -1e-9 < k < 1e-9:
            continue
        A = ncx / (focal * k)
        B = -ncy / (focal * k)
        C = (ncz - ncx * hw / focal + ncy * hh / focal) / k
        pts = [(hw + p[0] / p[2] * focal, hh - p[1] / p[2] * focal) for p in cam]
        dist = math.sqrt(vx * vx + vy * vy + vz * vz)
        t = (dist - fog_near) / (fog_far - fog_near)
        t = 0.0 if t < 0 else (1.0 if t > 1 else t)
        cr = int(r + (fog[0] - r) * t)
        cg = int(g + (fog[1] - g) * t)
        cb = int(b + (fog[2] - b) * t)
        ys = [p[1] for p in pts]
        ymin = max(0, int(math.ceil(min(ys) - 0.5)))
        ymax = min(height - 1, int(math.floor(max(ys) - 0.5)))
        n = len(pts)
        for row in range(ymin, ymax + 1):
            yc = row + 0.5
            xl, xr = 1e18, -1e18
            for j in range(n):
                ax, ay = pts[j]
                bx, by = pts[j - 1]
                if (ay <= yc < by) or (by <= yc < ay):
                    xi = ax + (yc - ay) * (bx - ax) / (by - ay)
                    if xi < xl:
                        xl = xi
                    if xi > xr:
                        xr = xi
            if xl > xr:
                continue
            c0 = max(0, int(math.ceil(xl - 0.5)))
            c1 = min(width - 1, int(math.floor(xr - 0.5)))
            if c0 > c1:
                continue
            base = row * width
            iz = A * (c0 + 0.5) + B * yc + C
            for col in range(c0, c1 + 1):
                idx = base + col
                if iz > zb[idx]:
                    zb[idx] = iz
                    o = idx * 3
                    buf[o] = cr
                    buf[o + 1] = cg
                    buf[o + 2] = cb
                iz += A
    if outline:
        _outline(buf, zb, width, height)
    return buf


def _outline(buf, zb, width, height, edge=0.03):
    """Darken every pixel where the surface bends or breaks off, so the edges of things read as lines. The inverse
    depth of one flat face runs straight across the screen, so its second difference is zero on a face, however
    steeply it is seen, and large where one face meets another or ends against the sky."""
    for row in range(1, height - 1):
        base = row * width
        for col in range(1, width - 1):
            idx = base + col
            a = zb[idx]
            if a <= 0:
                continue
            lim = edge * a
            d2x = zb[idx - 1] - a - a + zb[idx + 1]
            d2y = zb[idx - width] - a - a + zb[idx + width]
            if d2x > lim or -d2x > lim or d2y > lim or -d2y > lim:
                o = idx * 3
                buf[o] = buf[o] * 7 // 10
                buf[o + 1] = buf[o + 1] * 7 // 10
                buf[o + 2] = buf[o + 2] * 7 // 10


def png_bytes(width, height, rgb):
    """The pixels as a PNG file's bytes (8-bit RGB, no interlace)."""
    stride = width * 3
    raw = bytearray()
    for row in range(height):
        raw.append(0)
        raw += rgb[row * stride:(row + 1) * stride]

    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(bytes(raw), 9)) + chunk(b"IEND", b""))


def write_png(path, width, height, rgb):
    with open(path, "wb") as f:
        f.write(png_bytes(width, height, rgb))


def svg(width, height, rgb, title="", subtitle=""):
    """The pixels framed under a title, as SVG text (the picture embedded)."""
    head = 46 if title else 0
    data = base64.b64encode(png_bytes(width, height, rgb)).decode("ascii")
    out = ['<svg xmlns="http://www.w3.org/2000/svg" width="%d" height="%d" viewBox="0 0 %d %d" '
           'font-family="sans-serif">' % (width, height + head, width, height + head),
           '<rect x="0" y="0" width="%d" height="%d" fill="#f4f1ea"/>' % (width, height + head)]
    if title:
        out.append('<text x="14" y="21" font-size="16" fill="#222">%s</text>' % html.escape(title))
    if subtitle:
        out.append('<text x="14" y="38" font-size="11" fill="#555">%s</text>' % html.escape(subtitle))
    out.append('<image x="0" y="%d" width="%d" height="%d" href="data:image/png;base64,%s"/>' % (
        head, width, height, data))
    out.append("</svg>")
    return "\n".join(out) + "\n"
