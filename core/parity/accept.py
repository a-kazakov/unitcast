from metadata import metadata, scalar_copy
from labels import correct_labels
from choices import choices
from joined_values import joined_values
from temporal import temporal
from known import fragments, written_line
from fragments import fragment
from visible import visible, division
from sources import languages
from rate_chains import rate_chain
from spoons import correction as spoon_size
from scale_phrase import scale_phrase
from spoken_operands import spoken_operand
from unavailable_choices import unavailable_choices
from bilingual import correction as bilingual
from grouped import grouped
from missing_exact import missing_exact
from target_controls import extra_target
from alias_menu import extra_alias
from case_alias import case_alias, restricted, alias_buttons
from pathlib import Path
from qualified_question import qualified
from explicit_scale import explicit_scale
import json

rules = json.loads(Path(__file__).with_name("equalities.json").read_text())
from equivalent_buttons import classify_button, omitted_targets, shared_buttons
from known import disconnected, compound_spelling, last_bit, rejection, lang_order, prefix, presentation, learned_defaults, additional_options
from shared_symbols import shared
from menu_fixes import correction
from equivalent_dates import (
    corrected_place,
    divided_date,
    updated_tzdb,
    yearless_pair,
    malformed_clock,
)


def classify(req, old, new, section=None):
    fixed = correct_labels(req, old)
    if fixed is not old:
        if fixed == new:
            return "old bugs", "corrected_labels"
        old = fixed
    if section == "docs" and req["text"] in {"sh", "lb"} and (
        old.get("error", {}).get("reason") == "Incomplete"
        and new.get("error", {}).get("reason") == "Syntax"
    ):
        return "accepted", "ambiguous_word"
    if (
        new.get("error", {}).get("reason") in {"Syntax", "MissingOperator"}
        and not new.get("answers")
        and (
            "lb " in req["text"] and "log2(" in old.get("parsed", {}).get("text", "")
            or req["text"] == "tg 45 deg" and "rm" in req.get("active", [])
        )
    ):
        return "accepted", "ambiguous_function"
    if (
        section == "generated"
        and (match := division.fullmatch(req["text"]))
        and match[1] in languages[req["active"][0]]
        and old.get("answers")
        and set(new) == {"error", "buttons"}
        and new["error"]["reason"] in {"Syntax", "IncompatibleUnits", "MissingOperator"}
    ):
        # The invariant suite also checks the operand and its grouped form.
        # Rejecting an invalid product is safer than choosing a different
        # unit to make the expression divisible.
        return "accepted", "unavailable_quotient"
    if spoken_operand(req, old, new):
        return "old bugs", "spoken_operand"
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
    if grouped(req, old, new):
        return "old bugs", "grouped_question"
    if classify_button(req, old, new):
        return "accepted", "button_text"
    if omitted_targets(req, old, new):
        return "old bugs", "omitted_targets"
    if (
        section == "generated"
        and "score_ulp" in rules
        and last_bit(req, old, new)
    ):
        return "accepted", "score_ulp"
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
    if section == "generated" and divided_date(req, old, new):
        return "old bugs", "divided_date"
    if yearless_pair(req, old, new):
        return "old bugs", "yearless_pair"
    if malformed_clock(req, old, new):
        return "old bugs", "malformed_clock"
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
    if section in {"bilingual-corpus", "language"} and (label := learned_defaults(req, old, new)):
        return "accepted", label
    if additional_options(old, new):
        return "accepted", "additional_options"
    if label := presentation(req, old, new):
        return "accepted", label
    if section == "soup" and compound_spelling(old, new):
        return "accepted", "compound_spelling"
    # A period following a distributive word now divides even a duration.
    # 30 min / 2 h * 48 h / 1.5 km = 480 min/km.
    if (
        section == "soup"
        and req == {"text": "30 min every 2 h for 2 days / 1.500 km in m"}
        and old.get("error", {}).get("reason") == "IncompatibleUnits"
        and new.get("parsed", {}).get("text")
        == "30 minutes ÷ 2 hours × 2 days ÷ 1.500 kilometers → minutes/kilometer"
        and [row["text"] for row in new["answers"]] == ["480 min/km"]
        and [copy["text"] for copy in new["answers"][0]["copies"]] == ["480", "480 min/km"]
    ):
        return "old bugs", "distributive_period"
    if section == "soup" and rate_chain(req, old, new):
        return "accepted", "rate_chain"
    if section == "soup" and fragment(req, old, new):
        return "accepted", "joined_expressions"
    if section == "generated" and (label := disconnected(req, old, new)):
        return "accepted", label
    if section == "generated" and visible(req, old, new):
        return "accepted", "visible_formula"
    if section == "generated" and temporal(req, old, new):
        return "accepted", "joined_durations"
    if label := fragments(req, old, new, section):
        return "accepted", label
    if section in {"soup", "generated"} and old.get("answers") and new.get("answers"):
        adjusted = dict(old, parsed=new["parsed"])
        if missing_exact(req, adjusted, new) and written_line(req, dict(new, parsed=old["parsed"]), new):
            return "old bugs", "missing_exact"
    if section == "generated" and joined_values(req, old, new):
        return "accepted", "joined_values"
    if label := choices(req, old, new, section):
        return "accepted", label
    if section == "bilingual-corpus" and scalar_copy(req, old, new):
        return "accepted", "scalar_copy"
    if label := metadata(req, old, new, section):
        return "accepted", label
    return "open", ""
