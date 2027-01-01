"""Check localized spoon sizes using the literal volume and the unambiguous milliliter result."""

from control_data import answers, changes, save
from decimal import Decimal, localcontext, ROUND_HALF_UP
from pathlib import Path
import re, json

cache = Path("spoons.json")


def signature(r):
    return json.dumps(r, ensure_ascii=False, sort_keys=True)


def source(r):
    match = re.fullmatch(r"(\(?)大さじ(\d+)杯は何ml(\) / \d+)?", r["text"])
    if not match or "ja" not in r.get("active", []) or bool(match[1]) != bool(match[3]):
        return
    return {
        **r,
        "text": match[1] + str(int(match[2]) * 15) + " ml → ml" + (match[3] or ""),
    }


def record():
    rows = []
    for i, r, a, b in changes("results", lambda *_: True):
        if "tablespoon" in a.get("units", []) and (literal := source(r)):
            rows.append((r, literal))
    samples = [x for _, x in rows]
    save(
        cache,
        [
            [r, l, x, y]
            for (r, l), x, y in zip(
                rows,
                answers("latest-jvm", samples),
                answers("latest", samples),
                strict=True,
            )
        ],
    )


checks = (
    {signature(r): (l, x, y) for r, l, x, y in json.loads(cache.read_text())}
    if cache.exists()
    else {}
)


def alternatives(r, old, new):
    language = r.get("shown", "en")
    m = re.fullmatch(
        r"\((3 Tassen in ml|1\.5リットルは何ミリリットル|大さじ2杯は何ml|3 أكواب بالمل)\) / ([1-9]\d*)",
        r["text"],
    )
    if not m or language not in ("de", "ja", "ar"):
        return False
    sizes = {
        "3 Tassen in ml": "709.7647095",
        "3 أكواب بالمل": "709.7647095",
        "1.5リットルは何ミリリットル": "1500",
        "大さじ2杯は何ml": "30",
    }
    if len(old) != len(new):
        return False
    names = {"de": ["TL", "EL"], "ja": ["小さじ", "大さじ"], "ar": ["ملعقة ص", "ملعقة ك."]}[language]
    if [v["key"] for v in old[1:3]] != ["teaspoon", "tablespoon"]:
        return False
    if old[:1] + old[3:] != new[:1] + new[3:] or new[0]["key"] != "milliliter":
        return False

    def decimal(s):
        return Decimal(s.replace(",", "."))

    with localcontext() as ctx:
        ctx.prec = 110
        ctx.rounding = ROUND_HALF_UP
        ml = Decimal(sizes[m[1]]) / int(m[2])
        for us, metric, size, symbol in zip(
            old[1:3], new[1:3], [5, 15], names, strict=True
        ):
            expected = ml / size
            key = "metric-" + us["key"]
            if (
                metric["key"] != key
                or metric["units"] != [key]
                or metric["unit"] != symbol
            ):
                return False
            number = metric["number"]
            if decimal(number) != expected.quantize(
                Decimal(1).scaleb(expected.adjusted() - 2)
            ):
                return False
            if (
                metric["text"] != number + " " + symbol
                or metric["label"] != metric["text"]
            ):
                return False
            if [c["text"] for c in metric["copies"]] != [number, metric["text"]]:
                return False
            if [c["way"] for c in metric["precise"]] != ["Decimals", "Precise"]:
                return False
            for c in metric["precise"]:
                value = decimal(c["text"])
                scale = expected.adjusted() - 99 if c["way"] == "Precise" else -10
                if value != expected.quantize(Decimal(1).scaleb(scale)):
                    return False
    return True


def correction(r, a, b):
    if (
        not a.get("answers")
        or not b.get("answers")
        or r.get("active") not in (["ja"], ["de"], ["ja", "en"], ["en", "ja"])
    ):
        return
    if a["answers"] == b["answers"]:
        return

    def mapped(s):
        return re.sub(r"\t(teaspoon|tablespoon)(?=\n|$)", r"\tmetric-\1", s)

    if mapped(a["scores"]) != b["scores"]:
        return
    if "tablespoon" not in a["units"]:
        if {**a, "answers": b["answers"], "scores": b["scores"]} != b:
            return
        return alternatives(r, a["answers"], b["answers"])
    proof = checks.get(signature(r))
    if not proof:
        return
    literal, x, y = proof
    if source(r) != literal or y.get("answers") != b["answers"] or not x.get("answers"):
        return
    if x["answers"] != b["answers"] and not alternatives(r, x["answers"], b["answers"]):
        return
    start = r["text"].index("大さじ")
    span = {"start": start, "end": start + 3}
    if not b["menus"] or a["menus"] != b["menus"][1:]:
        return
    menu = b["menus"][0]
    selection = "1*metric-tablespoon^1"
    if (
        menu["span"] != span
        or menu["selected"] != selection
        or [o["reading"] for o in menu["options"]] != [selection, "1*tablespoon^1"]
    ):
        return
    if b["readings"] != [f"{start}:{start+3}:{selection}:default"] + a["readings"]:
        return
    if b["units"] != ["metric-tablespoon"] + a["units"][1:]:
        return
    if b["history"] != "\t".join([r["text"], b["answers"][0]["text"], *b["readings"]]):
        return
    substitutions = {
        "ja": ("テーブルスプーン", "大さじ"),
        "en": ("US tablespoons", "metric tablespoons"),
    }
    before, after = substitutions[r.get("shown", "en")]
    if (
        not before in a["parsed"]["text"]
        or a["parsed"]["text"].replace(before, after) != b["parsed"]["text"]
        or [s["source"] for s in a["parsed"]["segments"]]
        != [s["source"] for s in b["parsed"]["segments"]]
    ):
        return
    return {
        **a,
        **{
            k: b[k]
            for k in (
                "answers",
                "parsed",
                "history",
                "scores",
                "units",
                "menus",
                "readings",
            )
        },
    } == b


if __name__ == "__main__":
    record()
