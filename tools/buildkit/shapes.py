"""Shapes a place is drawn from, on a canvas.Canvas or anything with its `put`, `get`, `spawn` and `children`: a place
brings its own blocks. `roots` are the Server/Prefabs folders a spawned prefab is read from, the game's own first.
"""
from .canvas import Canvas, child_bounds, child_cells, free_row_over, ground_row, pick


def column(cv, x, z, y0, y1, block, rot=0):
    for y in range(y0, y1 + 1):
        cv.put(x, y, z, block, rot)


def pillar(cv, x, z, height, base, middle, cap=None, light=None, y=1):
    """A pillar standing on the floor at Y `y`: its base, middle blocks up to `height`, a cap, and a light on top."""
    cv.put(x, y, z, base)
    column(cv, x, z, y + 1, y + height - 1, middle)
    top = y + height
    if cap:
        cv.put(x, top, z, cap)
        top += 1
    if light:
        cv.put(x, top, z, light)


def outline(x0, z0, x1, z1):
    """[(x, z, turn)] round a rectangle, each cell once: `turn` the rotation a wall, fence or rail there needs. Such a
    piece runs along X unturned and keeps the turn it is drawn with (the game joins them only when a player places
    one), so the west and east sides' are turned a quarter to run along theirs."""
    rows = [(x, z, 0) for z in sorted({z0, z1}) for x in range(x0, x1 + 1)]
    return rows + [(x, z, 1) for x in sorted({x0, x1}) for z in range(z0 + 1, z1)]


def scatter(cv, roots, x0, z0, x1, z1, options, salt, density, y=1, only_on=None):
    """Props on the floor at Y `y` over a rectangle, a stable share of the free cells (`density` out of 100)."""
    roll = pick([(True, density), (False, 100 - density)], salt + "/roll")
    choose = pick(options, salt)
    for z in range(min(z0, z1), max(z0, z1) + 1):
        for x in range(min(x0, x1), max(x0, x1) + 1):
            if not cv.inside(x, y, z) or (x, y, z) in cv.cells or not roll(x, y, z) or near_prefab(cv, roots, x, z):
                continue
            if only_on and cv.get(x, y - 1, z) not in only_on:
                continue
            cv.put(x, y, z, choose(x, y, z))


def near_prefab(cv, roots, x, z, margin=1):
    """Does a prefab `cv` spawns stand over the column (x, z) (its footprint, `margin` wider)? Moss and flowers
    leave its footing alone, so a spawned prefab never lands on them."""
    for (cx, _, cz), (key, turns) in cv.children.items():
        b = child_bounds(roots, key, turns)
        if b and cx + b[0][0] - margin <= x <= cx + b[1][0] + margin \
                and cz + b[0][2] - margin <= z <= cz + b[1][2] + margin:
            return True
    return False


def patches(salt, options, size=5):
    """A block per cell that changes in patches about `size` blocks across, not cell by cell."""
    chooser = pick(options, salt)

    def at(x, y, z):
        return chooser(x // size, 0, z // size) if pick([(True, 3), (False, 1)], salt + "/keep")(x, y, z) \
            else chooser(x, y, z)
    return at


def keys(fmt, numbers):
    return tuple(fmt % n for n in numbers)


def one_of(options, salt, x, y, z):
    """One of `options`, the same on every run for the same salt and place."""
    return pick([(o, 1) for o in options], salt)(x, y, z)


LOOSE_PATH = ("Soil_Pathway", "Soil_Gravel")     # the path a piece brings to drape over a slope


def loose_path(roots, key):
    """The cells of the game's prefab `key`, from its anchor, that hold loose path above its own ground row. The game's
    world generator lays such path only where there is soil already (the Mask round Houses_Small and Houses_Large), but
    a marker paints every row, which would leave it standing as a bank before the door."""
    ground = ground_row(roots, key)
    return sorted(c for c, b in child_cells(roots, key, (0, 0, 0), 0).items()
                  if b and b[0] in LOOSE_PATH and c[1] > ground)


def clearing(info, roots, key, stamp):
    """The prefab of air that clears the loose path of the game's prefab `key`, drawn from the game's own file: one cell
    of air for each cell of `loose_path`, seen from the marker `stand` puts over the piece's own."""
    over = free_row_over(roots, key)
    cells = [(x, y - over, z) for x, y, z in loose_path(roots, key)]
    reach = max(max(abs(v) for v in c) for c in cells)
    cv = Canvas(info, 0, key.split(".")[-1], stamp, below=reach, above=reach, bounds=(-reach, -reach, reach, reach),
                compact=True)
    for c in cells:
        cv.clear(*c)
    return cv


def clearing_key(clearings, key):
    """The name of the `clearing` of the prefab `key` in the folder `clearings` (dot form)."""
    return "%s.%s" % (clearings, key.split(".")[-1])


def stand(cv, roots, clearings, x, z, key, turns=0, y=0):
    """The game's prefab `key` standing on the floor whose blocks are in row `y`, its anchor's column on (x, z): its
    own ground row (canvas.ground_row) lies in that row whatever row its anchor is in, so no caller types a height.

    A piece with loose path above its ground takes a second marker, for the prefab of air that clears it (`clearing`,
    which the place's script writes to its folder `clearings` for every such piece it spawns). It must be painted
    after the piece. The painter expands markers in the order the engine's buffer lists them, which within one column
    is bottom to top (PrefabBuffer.buildColumn; between columns it is a hash order, no order at all), so it stands in
    the piece's own column, in the first row over its marker the piece leaves empty."""
    at = y - ground_row(roots, key)
    done = cv.spawn(x, at, z, key, turns)
    if done and loose_path(roots, key):
        cv.spawn(x, at + free_row_over(roots, key), z, clearing_key(clearings, key), turns)
    return done
