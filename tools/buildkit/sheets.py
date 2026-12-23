"""One titled sheet of many pictures: each before beside its after, or plain pictures in a grid.

    python -I -B <path>/sheets.py --pairs <folder> --before before-<slice>- --after after-<slice>- --out <file.png>
    python -I -B <path>/sheets.py --files a.png b.png ... --out <file.png>

`--pairs` takes every PNG of the folder whose name starts with `--before` and has a twin starting with `--after`, matched
by the rest of the name, one pair a row, and names whatever has no twin. A picture's title is its line in `--titles`, a
JSON file {the rest of its name (a pair's), or its name without .png: the title}, else the name itself in words. The
sheet's order is the titles file's, then the names'. Standard library only; the PNG is shot by the kit's headless
browser (iso.png).
"""
import argparse
import html
import os
import sys
import tempfile

if __package__:
    from . import iso, prefabio as pio
else:
    sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
    from buildkit import iso, prefabio as pio

WIDE, HIGH, BAR = 960, 540, 50      # one picture's place on the sheet, and the bar its title stands in


def words(name):
    return name.replace("-", " ").replace("_", " ").strip().capitalize()


def in_order(names, titles):
    """`names` as the titles file lists them, then the rest by name."""
    return [n for n in titles if n in names] + sorted(n for n in names if n not in titles)


def pairs(folder, before, after, titles):
    """([(title, path)] a before and its after in turn, [the pictures with no twin])."""
    held = [n[:-4] for n in os.listdir(folder) if n.lower().endswith(".png")]
    old, new = ({n[len(p):] for n in held if n.startswith(p) and len(n) > len(p)} for p in (before, after))
    cells = []
    for name in in_order(old & new, titles):
        title = titles.get(name) or words(name)
        cells += [("Before: " + title, os.path.join(folder, before + name + ".png")),
                  ("After: " + title, os.path.join(folder, after + name + ".png"))]
    return cells, sorted([before + n for n in old - new] + [after + n for n in new - old])


def grid(files, titles):
    named = {os.path.splitext(os.path.basename(f))[0]: f for f in files}
    return [(titles.get(n) or words(n), named[n]) for n in in_order(set(named), titles)]


def write(out, cells, columns=2):
    """Draw `cells` [(title, path of a picture)], row by row, `columns` across, as the PNG `out`. False where no browser is
    installed."""
    rows = (len(cells) + columns - 1) // columns
    width, height = columns * WIDE, rows * (HIGH + BAR)
    parts = ['<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" width="%d" height="%d" '
             'viewBox="0 0 %d %d">' % (width, height, width, height),
             '<rect width="100%" height="100%" fill="#171a22"/>']
    for i, (title, path) in enumerate(cells):
        x, y = i % columns * WIDE, i // columns * (HIGH + BAR)
        parts.append('<text x="%d" y="%d" fill="#fff" font-family="Segoe UI, Arial" font-weight="700" font-size="30">%s'
                     '</text>' % (x + 16, y + 36, html.escape(title)))
        parts.append('<image x="%d" y="%d" width="%d" height="%d" preserveAspectRatio="xMidYMid meet" '
                     'xlink:href="file:///%s"/>' % (x, y + BAR, WIDE, HIGH, html.escape(
                         os.path.abspath(path).replace(os.sep, "/"))))
    parts.append("</svg>")
    with tempfile.TemporaryDirectory(prefix="sheet-") as folder:
        svg = os.path.join(folder, "sheet.svg")
        pio.write_text(svg, "\n".join(parts) + "\n")
        return iso.png(svg, out, scale=1)


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    what = ap.add_mutually_exclusive_group(required=True)
    what.add_argument("--pairs", help="the folder the befores and afters lie in")
    what.add_argument("--files", nargs="+", help="plain pictures, laid in a grid")
    ap.add_argument("--before", default="before-", help="how a before's name starts")
    ap.add_argument("--after", default="after-", help="how an after's name starts")
    ap.add_argument("--titles", help="a JSON file of titles by name")
    ap.add_argument("--columns", type=int, default=2, help="pictures across (a pair counts two)")
    ap.add_argument("--out", required=True)
    args = ap.parse_args(argv)
    titles = pio.load_json(args.titles) if args.titles else {}
    cells, alone = pairs(args.pairs, args.before, args.after, titles) if args.pairs else (grid(args.files, titles), [])
    missing = [path for _, path in cells if not os.path.isfile(path)]
    if missing or not cells:
        print("missing: %s" % ", ".join(missing) if missing else "no pictures to lay out", file=sys.stderr)
        return 2
    if alone:
        print("no twin, left out: %s" % ", ".join(alone))
    if not write(args.out, cells, args.columns):
        print("no Edge or Chrome is installed to draw it with", file=sys.stderr)
        return 2
    print("wrote %s (%d pictures)" % (args.out, len(cells)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
