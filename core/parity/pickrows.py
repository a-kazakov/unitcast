import gzip, json, sys
from pathlib import Path


def rows(folder, *indices):
    for path in sorted(Path(folder).glob("*.json.gz")):
        for row in gzip.open(path):
            i, r, a, b = json.loads(row)
            if i in indices or not indices:
                yield i, r, a, b


if __name__ == "__main__":
    for i, r, a, b in rows(sys.argv[1], *map(int, sys.argv[2:])):
        print(
            i,
            r["text"],
            r.get("active"),
            r.get("region"),
            [k for k in a if a[k] != b.get(k)],
        )
        for x in a:
            if x not in ["history", "buttons", "menus", "line"] and a[x] != b.get(x):
                if x == "answers" and b.get(x):
                    for ax, bx in zip(a[x], b[x]):
                        if ax != bx:
                            print(str(ax)[:120], str(bx)[:120])
                else:
                    print(x, str(a[x])[:110], str(b.get(x))[:110])
