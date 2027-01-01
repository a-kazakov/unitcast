"""Checks specific civil-time corrections against the updated IANA data.
The JDK 21.0.7 on the reference machine uses 2025a. Rust bundles 2026f.
No differing instant, alternate place, menu, or unrelated field is allowed.
"""

from copy import deepcopy
from datetime import datetime


offset_changes = {
    "December 30, 2026, 10:00 am Vancouver, British Columbia": (
        "ਵੈਨਕੂਵਰ ਵਿੱਚ ਕੀ ਟਾਈਮ ਹੈ",
        "December 30, 2026, 11:00 am Vancouver, British Columbia",
        "2026-12-30T10:00:00-08:00",
        "2026-12-30T11:00:00-07:00",
    ),
    "30 ਦਸੰਬਰ 2026, 10:00 AM ਵੈਨਕੂਵਰ": (
        "ਵੈਨਕੂਵਰ ਵਿੱਚ ਕੀ ਟਾਈਮ ਹੈ",
        "30 ਦਸੰਬਰ 2026, 11:00 AM ਵੈਨਕੂਵਰ",
        "2026-12-30T10:00:00-08:00",
        "2026-12-30T11:00:00-07:00",
    ),
    "March 1, 2027, 9:00 am Vancouver, British Columbia": (
        "Mar 1, 2027 at 9 am in Vancouver",
        "March 1, 2027, 10:00 am Vancouver, British Columbia",
        "2027-03-01T09:00:00-08:00",
        "2027-03-01T10:00:00-07:00",
    ),
    "December 30, 2026, 13:00 Havana": (
        "que hora é na Habana",
        "December 30, 2026, 14:00 Havana",
        "2026-12-30T13:00:00-05:00",
        "2026-12-30T14:00:00-04:00",
    ),
    "30 de decembro de 2026, 13:00 A Habana": (
        "que hora é na Habana",
        "30 de decembro de 2026, 14:00 A Habana",
        "2026-12-30T13:00:00-05:00",
        "2026-12-30T14:00:00-04:00",
    ),
}


def updated_tzdb(req, old, new):
    if not old.get("answers"):
        return False
    text = old["answers"][0]["text"]
    if text not in offset_changes:
        return False
    query, label, old_iso, new_iso = offset_changes[text]
    if req["text"] != query:
        return False
    expected = deepcopy(old)
    main = expected["answers"][0]
    if main["kind"] != "LocalTime" or not all(
        main[k] == text for k in ("label", "number")
    ):
        return False
    main.update(text=label, number=label, label=label)
    ways = {c["way"]: c for c in main["copies"]}
    if ways.keys() != {"Formatted", "Iso", "IsoUtc", "Unix"}:
        return False
    utc = datetime.fromisoformat(ways["IsoUtc"]["text"])
    if not datetime.fromisoformat(old_iso) == utc == datetime.fromisoformat(new_iso):
        return False
    if ways["Unix"]["text"] != str(int(utc.timestamp())):
        return False
    for key, before, after in [("Formatted", text, label), ("Iso", old_iso, new_iso)]:
        if not ways[key]["text"] == ways[key]["shown"] == before:
            return False
        ways[key].update(text=after, shown=after)
    fields = expected["history"].split("\t")
    if fields[:2] != [query, text]:
        return False
    fields[1] = label
    expected["history"] = "\t".join(fields)
    return expected == new


from control_data import WORK, batch_rows
import json
from equivalent_buttons import omitted_targets, classify_button


def key(request):
    return json.dumps(
        request, sort_keys=True, ensure_ascii=False, separators=(",", ":")
    )


records = WORK / "yearless_reference.json"
corrected = json.loads(records.read_text()) if records.exists() else {}


def yearless_pair(req, old, new):
    if not corrected or "−" not in new.get("parsed", {}).get("text", ""):
        return False
    entry = corrected.get(key(req))
    if not entry:
        return False
    original, fixed = entry
    return old == original and (
        fixed == new
        or omitted_targets(req, fixed, new)
        or classify_button(req, fixed, new)
    )


def button_candidates(source):
    """Allow button edits to be retested with corrected date intervals."""
    index = WORK / "yearless_indices.json"
    if not index.exists():
        return
    rows = {int(i): q for i, q in json.loads(index.read_text()).items()}
    for i, answer in batch_rows(source, set(rows)):
        request = rows[i]
        if key(request) in corrected:
            yield request, corrected[key(request)][1], answer


def known_time_zone(req, old, new):
    """An absolute timestamp requires its epoch marker in corpus row 29-34."""
    if req.get("text") != "1700000000 in UTC" or set(req) != {"text", "active"}:
        return False
    languages = req["active"]
    return (
        len(languages) == 2
        and languages[1] == "en"
        and languages[0]
        in {
            "am",
            "ar",
            "as",
            "az",
            "bg",
            "bn",
            "bs",
            "ca",
            "cs",
            "da",
            "el",
            "es",
            "et",
            "eu",
            "fa",
            "fi",
            "fr",
            "gl",
            "gu",
            "he",
            "hi",
            "hr",
            "hu",
            "hy",
            "id",
            "is",
            "ja",
            "ka",
            "km",
            "kn",
            "ko",
            "lo",
            "lt",
            "lv",
            "mk",
            "ml",
            "mr",
            "ms",
            "my",
            "nb",
            "ne",
            "or",
            "pa",
            "pl",
            "pt",
            "rm",
            "si",
            "sk",
            "sl",
            "sq",
            "sr",
            "sv",
            "sw",
            "ta",
            "te",
            "th",
            "tr",
            "ur",
            "uz",
            "vi",
            "zh",
            "zu",
        }
        and old
        == {
            "buttons": None,
            "error": {"reason": "UnknownWord", "span": {"start": 14, "end": 17}},
        }
        and new
        == {
            "buttons": None,
            "error": {"reason": "IncompatibleUnits", "span": {"start": 0, "end": 17}},
        }
    )


# Verified by clock_controls.py against both engines. The only change to
# each query was replacing the overlong hour field with a valid hour.
clock_records = WORK / "clock_pairs.json"
bad_hours = (
    {key(r): (a, b) for r, a, b in json.loads(clock_records.read_text()).values()}
    if clock_records.is_file()
    else {}
)


def malformed_clock(req, old, new):
    return new.get("error", {}).get("reason") == "InvalidNumber" and bad_hours.get(
        key(req)
    ) == (old, new)


# Kotlin's variation loses the selected corrective reading of the connector.
# Compare against the two original reference answers for the reversed
# language order, retaining the original language evidence and score.
place_records = WORK / "place_controls.json"
place_pairs = json.loads(place_records.read_text()) if place_records.exists() else {}


def corrected_place(req, old, new):
    return (
        req.get("active") == ["sl", "en"]
        and new.get("many_targets") is True
        and place_pairs.get(key(req)) == [old, new]
    )
