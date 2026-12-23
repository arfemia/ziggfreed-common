"""Rolls and curves over the ground: every one a pure function of a place and a seed, so a rerun writes the same bytes.

Two value noises on purpose: `noise` hashes its cells by arithmetic from a number, `salted_noise` by crc32 from a word.
Shipped places are drawn from each, so neither may change, nor stand in for the other.
"""
import math
import zlib


def roll(ix, iz, seed):
    n = (ix * 374761393 + iz * 668265263 + seed * 1442695041) & 0xFFFFFFFF
    n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((n ^ (n >> 16)) & 0xFFFFFF) / 16777216.0


def noise(x, z, scale, seed):
    """Smooth value noise, 0 to 1, one hill about every `scale` blocks."""
    x, z = x / scale, z / scale
    ix, iz = math.floor(x), math.floor(z)
    fx, fz = x - ix, z - iz
    fx, fz = fx * fx * (3 - 2 * fx), fz * fz * (3 - 2 * fz)
    a = roll(ix, iz, seed) * (1 - fx) + roll(ix + 1, iz, seed) * fx
    b = roll(ix, iz + 1, seed) * (1 - fx) + roll(ix + 1, iz + 1, seed) * fx
    return a * (1 - fz) + b * fz


def rough(x, z, scale, seed, octaves=3):
    total = weight = 0.0
    part = 1.0
    for i in range(octaves):
        total += part * noise(x, z, scale, seed + i * 101)
        weight += part
        part *= 0.5
        scale *= 0.5
    return total / weight


def crease(x, z, scale, seed, octaves=3):
    """Noise folded into sharp crests, 0 to 1, the look of a worn mountain."""
    total = weight = 0.0
    part = 1.0
    for i in range(octaves):
        total += part * (1.0 - abs(2.0 * noise(x, z, scale, seed + i * 211) - 1.0))
        weight += part
        part *= 0.5
        scale *= 0.5
    return total / weight


def ease(t):
    t = 0.0 if t < 0 else (1.0 if t > 1 else t)
    return t * t * (3 - 2 * t)


def between(pair, t):
    return pair[0] + (pair[1] - pair[0]) * t


def segment_distance(x, z, a, b):
    dx, dz = b[0] - a[0], b[1] - a[1]
    length = dx * dx + dz * dz
    t = 0.0 if length == 0 else max(0.0, min(1.0, ((x - a[0]) * dx + (z - a[1]) * dz) / length))
    return math.hypot(x - a[0] - t * dx, z - a[1] - t * dz)


def salted_noise(x, z, scale, salt):
    """Smooth value noise in 0..1 over the ground, about `scale` blocks between its hills."""
    gx, gz = x / float(scale), z / float(scale)
    ix, iz = int(math.floor(gx)), int(math.floor(gz))
    fx, fz = gx - ix, gz - iz

    def h(a, b):
        return (zlib.crc32(("%s|%d,%d" % (salt, a, b)).encode("utf-8")) & 0xFFFF) / 65535.0
    sx, sz = fx * fx * (3 - 2 * fx), fz * fz * (3 - 2 * fz)
    north = h(ix, iz) + (h(ix + 1, iz) - h(ix, iz)) * sx
    south = h(ix, iz + 1) + (h(ix + 1, iz + 1) - h(ix, iz + 1)) * sx
    return north + (south - north) * sz
