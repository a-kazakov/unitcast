from spoons import correction as spoon_size
from scale_phrase import scale_phrase
from spoken_operands import spoken_operand
from unavailable_choices import unavailable_choices
from bilingual import correction as bilingual
from corpus_errors import bilingual_error
from grouped import grouped
from missing_exact import missing_exact
from target_controls import extra_target
from alias_menu import extra_alias
from case_alias import case_alias, restricted, alias_buttons
from pathlib import Path
from qualified_question import qualified
from explicit_scale import explicit_scale
import json, re

rules = json.loads(Path(__file__).with_name("equalities.json").read_text())
from equivalent_buttons import classify_button, omitted_targets, shared_buttons
from known import last_bit, rejection, lang_order, prefix
from shared_symbols import shared
from menu_fixes import correction
from equivalent_dates import (
    corrected_place,
    updated_tzdb,
    yearless_pair,
    known_time_zone,
    malformed_clock,
)
from operands import rejected
from printed_sums import printed_sum


def classify(req, old, new, section=None):
    if spoken_operand(req, old, new):
        return "old bugs", "spoken_operand"
    text = req["text"]
    if spoon_size(req, old, new):
        return "old bugs", "spoon_size"
    if scale_phrase(req, old, new):
        return "old bugs", "scale_phrase"
    if unavailable_choices(req, old, new):
        return "old bugs", "unavailable_choices"
    if section == "bilingual-corpus" and (cause := bilingual(req, old, new)):
        return "old bugs", cause
    if missing_exact(req, old, new):
        return "old bugs", "missing_exact"
    if section == "bilingual-corpus" and bilingual_error(req, old, new):
        return "old bugs", "bilingual_diagnostic"
    if grouped(req, old, new):
        return "old bugs", "grouped_question"
    if classify_button(req, old, new):
        return "accepted", "button_text"
    if omitted_targets(req, old, new):
        return "old bugs", "omitted_targets"
    if (
        set(old) == set(new) == {"buttons", "error"}
        and old["buttons"] == new["buttons"]
    ):
        a, b = old["error"], new["error"]
        if a["reason"] == b["reason"] == "Syntax" and set(a) == set(b) == {
            "reason",
            "span",
        }:

            def token(span):
                x, y = span["start"], span["end"]
                raw = text.encode("utf-16-le")
                if x < 0 or y <= x or 2 * y > len(raw):
                    return False
                try:
                    word = raw[x * 2 : y * 2].decode("utf-16-le")
                except UnicodeDecodeError:
                    return False
                return any(
                    m.group() == word
                    and len(text[: m.start()].encode("utf-16-le")) == 2 * x
                    for m in re.finditer(r"\w+|[^\w\s]", text)
                )

            if token(a["span"]) and token(b["span"]) and "syntax_token" in rules:
                return "accepted", "syntax_token"
    if (
        section == "generated"
        and "language_score_ulp" in rules
        and last_bit(req, old, new)
    ):
        return "accepted", "language_score_ulp"
    if section in ("soup", "generated"):
        if printed_sum(req, old, new):
            return "old bugs", "printed_sum"
        mode = rejected(req, old, new)
        if mode == "joined_queries" and mode in rules:
            return "accepted", mode
        if mode == "complete_sum":
            return "old bugs", mode
    label = rejection(req, old, new, section)
    if label and label in rules:
        return "accepted", label
    if lang_order(req, old, new) and "language_set_order" in rules:
        return "accepted", "language_set_order"
    if (
        "language_set_order" in rules
        and old.get("buttons") != new.get("buttons")
        and old.get("languages") != new.get("languages")
    ):
        ordered = {**new, "buttons": old.get("buttons")}
        if lang_order(req, old, ordered):
            if classify_button(req, ordered, new):
                return "accepted", "language_order_button_text"
            if omitted_targets(req, ordered, new):
                return "old bugs", "language_order_omitted_targets"
    if corrected_place(req, old, new):
        return "old bugs", "corrected_place"
    if yearless_pair(req, old, new):
        return "old bugs", "yearless_pair"
    if malformed_clock(req, old, new):
        return "old bugs", "malformed_clock"
    if known_time_zone(req, old, new):
        return "old bugs", "known_time_zone"
    if updated_tzdb(req, old, new):
        return "old bugs", "updated_tzdb"
    if shared(req, old, new):
        return "old bugs", "shared_symbols"
    if shared_buttons(req, old, new):
        return "old bugs", "shared_symbols_buttons"
    if prefix(req, old, new):
        return "old bugs", "target_prefix"
    if (
        old.get("many_targets")
        and "languages" in new
        and old.get("languages") != new["languages"]
    ):
        fixed = dict(
            old, languages=new["languages"], language_scores=new["language_scores"]
        )
        if shared(req, old, fixed) and prefix(req, fixed, new):
            return "old bugs", "shared_symbols_target_prefix"
    if extra_target(req, old, new):
        return "old bugs", "mixed_prefix"
    if extra_alias(req, old, new):
        return "old bugs", "shared_conversion_symbol"
    if alias_buttons(req, old, new):
        return "old bugs", "upper_case_button"
    if case_alias(req, old, new) or restricted(req, old, new):
        return "old bugs", "upper_case_symbol"
    if explicit_scale(req, old, new):
        return "old bugs", "explicit_scale"
    if qualified(req, old, new):
        return "old bugs", "qualified_question"
    if correction(req, old, new):
        return "old bugs", "incompatible_menus"
    return "open", ""
