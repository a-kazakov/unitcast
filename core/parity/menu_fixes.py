"""Old menus offering incompatible alternatives for written rates, powers and prefixes."""

from copy import deepcopy
import re
from known import prefix
from shared_symbols import shared
from case_alias import case_alias
from equivalent_buttons import classify_button


def cancelled_rate(old, selected, others):
    """A printed price times a quantity of its denominator yields money."""
    units = old["units"]
    if len(units) != 2 or " × " not in old["parsed"]["text"]:
        return False
    price, quantity = units
    key = old["answers"][0]["key"]
    return (
        re.fullmatch(r"[A-Z]{3}", key or "")
        and price == key + "/" + quantity
        and selected == "1*" + quantity + "^1"
        and others
        == {"liter": {"1*liter^-1"}, "kilogram": {"1*kilometer^1"}}.get(quantity)
    )


def correction(req, a, b):
    if req.get("picks") or not a.get("menus") or not b.get("answers"):
        return
    fixed = deepcopy(a)
    changed = False
    text = req["text"]
    for menu in a["menus"]:
        if menu in b.get("menus", []):
            continue
        x, y = (menu["span"][k] for k in ["start", "end"])
        token = text.encode("utf-16-le")[x * 2 : y * 2].decode("utf-16-le")
        selected = menu["selected"]
        others = {o["reading"] for o in menu["options"]} - {selected}
        if not others:
            continue
        if (selected, token) == ("1*millimeter^1", "mm") and others == {
            "1*megameter^1"
        }:
            pass
        elif (selected, token) == ("1*kelvin^1", "K") and "1*kilometer^1" in others:
            if len(others) > 1:
                # A local calendar meaning survives the case restriction.
                fixed["menus"][fixed["menus"].index(menu)]["options"] = [
                    o for o in menu["options"] if o["reading"] != "1*kilometer^1"
                ]
                changed = True
                continue
            for key in list(fixed.get("readings", [])):
                if not key.endswith(":1*kelvin^1:default"):
                    continue
                x, y = map(int, key.split(":")[:2])
                if text.encode("utf-16-le")[x * 2 : y * 2].decode("utf-16-le") != "K":
                    continue
                fixed["readings"].remove(key)
            fixed["menus"].remove(menu)
            if a["history"].split("\t")[2:] != a["readings"]:
                return
            fixed["history"] = "\t".join(
                fixed["history"].split("\t")[:2] + fixed["readings"]
            )
            changed = True
            continue
        elif (
            text in {"3 sin 30 deg"}
            and selected == "1*degree^1"
            and others == {"1*celsius^1", "1*fahrenheit^1"}
        ):
            pass
        elif (
            selected == "1*gram^1"
            and "1*standard-gravity^1" in others
            and others <= {"1*standard-gravity^1", "1*day^1"}
            and (
                len(a.get("units", ())) == 2
                and "gram" in a["units"]
                and a.get("answers") == b["answers"]
                and (
                    a["answers"][0]["key"] == "kilometer"
                    and "kilometer/kilogram" in a["units"]
                    # Favourites can choose a different output currency.
                    or re.fullmatch(r"[A-Z]{3}", a["answers"][0]["key"] or "")
                    and any(re.fullmatch(r"[A-Z]{3}/kilogram", u) for u in a["units"])
                )
            )
        ):
            pass
        elif cancelled_rate(a, selected, others):
            pass
        elif (
            (selected, token) == ("1*foot^1", "ft")
            and others == {"1*HUF^1"}
            and "foot^2/gallon" in a["units"]
            and a["answers"][0]["key"] == "foot^2"
        ):
            pass
        elif (
            selected == "1*meter^1"
            and others == {"1*minute^1"}
            and (
                re.search(r"(?:min/km|m/s|m²|m\^2)", text)
                or a["units"] == ["meter^3/second", "liter/second"]
                and a["answers"][0]["kind"] == "Number"
            )
        ):
            pass
        elif selected == "1*watt^1" and others == {"1*week^1"} and "kWh" in text:
            pass
        elif (
            text in {"5 pounds 50 pence", "3 pounds at 2 usd/lb"}
            and token == "pounds"
            and all(
                re.fullmatch("1\\*[A-Z]{3}\\^1", o)
                for o in others - {"1*pound-force^1"}
            )
        ):
            if selected == "1*pound^1" and "1*pound-force^1" in others:
                fixed["menus"][fixed["menus"].index(menu)]["options"] = [
                    o
                    for o in menu["options"]
                    if o["reading"] in {selected, "1*pound-force^1"}
                ]
                changed = True
                continue
            if selected != "1*GBP^1" or "pence" not in text:
                continue
        else:
            continue
        key = f"{x}:{y}:{selected}:default"
        if (
            key not in fixed["readings"]
            or fixed["history"].split("\t")
            != fixed["history"].split("\t")[:2] + fixed["readings"]
        ):
            return
        fixed["menus"].remove(menu)
        fixed["readings"].remove(key)
        fixed["history"] = "\t".join(
            fixed["history"].split("\t")[:2] + fixed["readings"]
        )
        changed = True
    return changed and (
        fixed == b
        or prefix(req, fixed, b)
        or (
            shared(
                req,
                fixed,
                localized := dict(
                    fixed,
                    languages=b["languages"],
                    language_scores=b["language_scores"],
                ),
            )
            and prefix(req, localized, b)
        )
        or shared(req, fixed, b)
        or case_alias(req, fixed, b)
        or classify_button(req, fixed, b)
    )
