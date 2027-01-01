"""Check a newly available exact form against the unchanged 100-digit copy."""

from copy import deepcopy
from decimal import Decimal, localcontext, ROUND_HALF_UP
import re

# More than 100 significant decimal places for checking rational multiples.
PI = Decimal(
    "3.141592653589793238462643383279502884197169399375105820974944592307816406286"
    "208998628034825342117067982148086513282306647093844609550582231725359408128481"
)


def missing_exact(r, a, b):
    if not a.get("answers") or not b.get("answers"):
        return False
    x = a["answers"][0]
    exact = b["answers"][0].get("exact")
    if not exact or x.get("exact") or x["rounded_at"] is None:
        return False
    raw = exact["number"]
    digits = raw.replace("−", "-")
    match = re.fullmatch(r"(-?)([1-9][0-9]{0,19})(π)?(?:/([1-9][0-9]{0,19}))?", digits)
    precise = next(
        (p["text"] for p in x["precise"] if p["way"] == "Precise" and p["digits"] == 100),
        "",
    )
    if not match or not re.fullmatch(r"-?[0-9]+[.,][0-9]+", precise):
        return False
    sign, multiple, pi, denominator = match.groups()
    with localcontext() as ctx:
        ctx.prec = 150
        number = Decimal(sign + multiple) * (PI if pi else 1) / int(denominator or 1)
        reference = Decimal(precise.replace(",", "."))
        if len(reference.as_tuple().digits) != 100:
            return False
        if number.quantize(reference, rounding=ROUND_HALF_UP) != reference:
            return False
    predicted = deepcopy(a)
    answer = predicted["answers"][0]
    if not x["text"].startswith(x["number"]):
        return False
    form = raw + x["text"][len(x["number"]) :]
    answer["exact"] = dict(number=raw, text=form, unit=x["unit"])
    answer["copies"].insert(1, dict(shown=digits, text=digits, way="Exact", digits=0))
    return predicted == b
