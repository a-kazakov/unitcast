"""Check the source reading as well as the arithmetic of generated requests."""
from pathlib import Path
import json
import re

from batches import sections
from control_data import answers, save
from pickrows import rows
from sources import languages

cache = Path("formulas.json")
division = re.compile(r"\((.+)\) / ([0-9]+)$")


def identity(req, response):
    return json.dumps(
        [req, response], ensure_ascii=False, sort_keys=True, separators=(",", ":")
    )


def operands(req):
    """Recover the original questions from the generator, before normalization."""
    text = req["text"]
    if match := division.fullmatch(text):
        return match.groups()
    if match := re.fullmatch(r"([0-9]+) \+ (.+)", text):
        return match.groups()
    questions = languages[req["active"][0]]
    for first in questions:
        if text.startswith(first + " ") and (second := text[len(first) + 1:]) in questions:
            return first, second
    return ()


def tokens(parsed):
    text = parsed["text"].encode("utf-16-le")
    for part in parsed["segments"]:
        span = part["printed"]
        source = part["source"]
        yield (source["start"], source["end"],
               text[2 * span["start"]:2 * span["end"]].decode("utf-16-le"))


splices = {
    tuple(line.split("\t"))
    for line in Path(__file__).with_name("splices.tsv").read_text().splitlines()
    if line and not line.startswith("#")
}


def same_reading(req, result, parts):
    # When combining separate questions, joining words can acquire new
    # meanings. Require a recorded alternative for the exact source text.
    # This never applies to division of a parenthesized expression.
    if not division.fullmatch(req["text"]) and (
        req["active"][0], req["text"], result["parsed"]["text"]
    ) in splices:
        return True
    if len(parts) != 2 or not all(part.get("answers") for part in parts):
        return False
    left, right = [p["parsed"]["text"] for p in parts]
    if division.fullmatch(req["text"]):
        # Compare Q itself. Evaluating a rewritten formula cannot detect a
        # change of scale, unit, or operation inside the parentheses.
        return result["parsed"]["text"] in {f"({left}) ÷ {right}", f"{left} ÷ {right}"}
    # Two questions spliced together have no unique grouping. Their words
    # and amounts must still have the same readings at the same positions.
    second = operands(req)[1]
    offset = len(req["text"][:-len(second)].encode("utf-16-le")) // 2
    expected = set(tokens(parts[0]["parsed"]))
    expected.update((a + offset, b + offset, word)
                    for a, b, word in tokens(parts[1]["parsed"]))
    return expected and set(tokens(result["parsed"])) == expected


def expanded_target(req, response, parts):
    """A nested target may expand an abbreviation or resolve a currency code."""
    if not division.fullmatch(req["text"]) or not all(p.get("answers") for p in parts):
        return None
    operand, divisor = parts
    printed = response["parsed"]["text"]
    ending = ") ÷ " + divisor["parsed"]["text"]
    if not printed.startswith("(") or not printed.endswith(ending):
        return None
    inner = printed[1:-len(ending)]
    source, arrow, _ = operand["parsed"]["text"].rpartition(" → ")
    if arrow and inner.rpartition(" → ")[:2] == (source, arrow):
        return dict(req, text=inner)
    return None


def same_target(original, expanded):
    if not expanded.get("answers"):
        return False
    first = original["answers"][0]
    second = expanded["answers"][0]
    return first.get("key") and first["key"] == second["key"] and first["number"] == second["number"]


def verify():
    pairs = [
        (req, new)
        for i, req, old, new in rows("results")
        if sections[i - 1] == "generated"
        and new.get("answers")
        and new["answers"] != old.get("answers")
        and new["parsed"]["text"] != old.get("parsed", {}).get("text")
    ]
    inputs = {identity(q, text): dict(q, text=text)
              for q, _ in pairs for text in operands(q)}
    independent = dict(zip(inputs, answers("latest", list(inputs.values())), strict=True))
    retained = []
    targets = []
    for q, new in pairs:
        parts = [independent[identity(q, s)] for s in operands(q)]
        if same_reading(q, new, parts):
            retained.append((q, new))
        elif alternate := expanded_target(q, new, parts):
            targets.append((q, new, parts[0], alternate))
    expanded = answers("latest", [t[3] for t in targets])
    for (q, new, source, _), result in zip(targets, expanded, strict=True):
        if same_target(source, result):
            retained.append((q, new))
    formulas = [dict(req, text=new["parsed"]["text"]) for req, new in retained]
    results = answers("latest-jvm", formulas)
    verified = [
        (req, new)
        for (req, new), response in zip(retained, results, strict=True)
        if response.get("answers") == new["answers"]
        and response["parsed"]["text"] == new["parsed"]["text"]
    ]
    print(f"Source and arithmetic verified for {len(verified)} of {len(pairs)} formulas")
    save(cache, verified)


def visible(req, old, new):
    return (
        new.get("answers") and old.get("answers") != new["answers"]
        and identity(req, new) in checked
    )


if __name__ == "__main__":
    verify()
else:
    checked = {identity(*pair) for pair in json.loads(cache.read_text())} if cache.exists() else set()
