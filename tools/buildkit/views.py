"""The sky a weather gives at an hour, and many perspective views (persp) of one scene drawn at once."""
import multiprocessing
import traceback
from pathlib import Path

from . import blockinfo as bi
from . import persp
from . import prefabio as pio

CLEAR_SKY = {"top": (62, 120, 210), "fog": (176, 212, 245), "glow": (176, 212, 245), "fog_near": -96.0,
             "fog_far": 1024.0}


# ---------------------------------------------------------------------------------------------------------------
# A weather's sky


def by_hour(rows, hour):
    """The colour a weather's hourly list holds at `hour`: the last row at or before it, wrapping past midnight."""
    rows = sorted(rows, key=lambda r: r["Hour"])
    past = [r for r in rows if r["Hour"] <= hour]
    return (past or rows)[-1]["Color"]


def rgb(text):
    """The colour of "#rrggbb" or "rgba(#rrggbb, a)", its alpha left out."""
    return bi.hex_rgb(text.replace("rgba(", "").split(",")[0])


def find(root, store, name):
    """The files of the asset `name` in the `store` folder of a Server folder, at any depth."""
    return sorted((Path(root) / store).rglob(name + ".json"))


def weather(name, roots):
    """The weather's document over its Parent's, from the first of `roots` (Server folders) that holds it."""
    for root in roots:
        for path in find(root, "Weathers", name):
            doc = pio.load_json(path)
            return {**(weather(doc["Parent"], roots) if "Parent" in doc else {}), **doc}
    raise SystemExit(f"no weather named {name}")


def sky(name, roots, hour):
    """The weather `name` at `hour` as persp.render takes a sky."""
    look = weather(name, roots)
    fog = rgb(by_hour(look["FogColors"], hour))
    near, far = look["FogDistance"]
    return {"top": rgb(by_hour(look["SkyTopColors"], hour)), "fog": fog, "glow": fog, "fog_near": float(near),
            "fog_far": float(far)}


# ---------------------------------------------------------------------------------------------------------------
# Many views at once


def draw_all(jobs, scene, setup, size, fov, workers=8):
    """Draw each (png path, eye, yaw, pitch) of `jobs` and yield its path once written. `scene(*setup)` gives the
    (persp.Faces, sky) they all look at, built once in each of up to `workers` processes: so `scene` is a function at
    the top of a module, and the script that calls this guards its own main. A scene that cannot be built stops the
    script with its error."""
    if not jobs:
        return
    with multiprocessing.Pool(max(1, min(len(jobs), workers)), _start, (scene, setup, size, fov)) as pool:
        try:
            yield from pool.imap(_draw, jobs)
        except SceneError as e:
            raise SystemExit(f"the scene could not be built: {e}") from None


class SceneError(Exception):
    pass


def _start(scene, setup, size, fov):
    """Builds the scene in a new worker. A pool replaces a worker that dies here with another, for ever, so an error is
    kept for the worker's first picture to raise."""
    global DRAW
    try:
        DRAW = scene(*setup) + (size, fov)
    except (Exception, SystemExit) as e:
        DRAW = "".join(traceback.format_exception_only(type(e), e)).strip()


def _draw(job):
    if isinstance(DRAW, str):
        raise SceneError(DRAW)
    path, eye, yaw, pitch = job
    faces, sky_, (width, height), fov = DRAW
    persp.write_png(path, width, height, persp.render(faces, eye, yaw, pitch, width, height, fov, sky_))
    return path
