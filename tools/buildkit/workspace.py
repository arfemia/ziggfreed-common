"""The workspace a tool runs in: family.properties and the repositories and packs it names."""
import os

MAP_FILE = "family.properties"


def root(start):
    """The nearest folder at or above `start` holding family.properties, or None."""
    d = os.path.abspath(start)
    while not os.path.isfile(os.path.join(d, MAP_FILE)):
        up = os.path.dirname(d)
        if up == d:
            return None
        d = up
    return d


def folders(start):
    """The folder of every repository and pack the workspace round `start` names, in the file's order, those that
    exist; none when `start` lies in no workspace."""
    top = root(start)
    if top is None:
        return []
    out = []
    with open(os.path.join(top, MAP_FILE), encoding="utf-8") as f:
        for row in f:
            key, eq, value = row.strip().partition("=")
            if eq and key.startswith(("repo.", "pack.")):
                path = os.path.normpath(os.path.join(top, value.strip()))
                if os.path.isdir(path):
                    out.append(path)
    return out
