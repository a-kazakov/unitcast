from copy import deepcopy

# Verified independently from operations in the parsed expressions.
calendar_waits = {"yanvarın 1-nə neçə həftə qalıb", "1 ocağa kaç hafta kaldı"}
forms = {
    **{q: ("0,29 weeks", "2/7 weeks") for q in calendar_waits},
    "number pi min(90 min, 2 h) in min": ("282.74 min", "90π min"),
    "round(atan(1) * 45 deg)": ("35.34°", "45π/4°"),
    "за 3 дена во 8 часот наутро": ("−2,67 дена", "−8/3 дена"),
    "2 horas e meia quantos minutos são das 9h às 17h30": ("0,2941176471", "5/17"),
    "od 9 do 17 o 3 dni": ("0,1111111111", "1/9"),
}


def missing_exact(r, a, b):
    if r["text"] not in forms or not a.get("answers"):
        return False
    text, form = forms[r["text"]]
    if r["text"] in calendar_waits:
        if a["answers"][0].get("key") != "week":
            return False
        line = a.get("parsed", {}).get("text")
        if line == "1 yanvar 2027 − 30 dekabr 2026 → həftə" and r["text"].startswith(
            "yanvarın"
        ):
            text, form = "0,29 hft", "2/7 hft"
        elif line == "1 Ocak 2027 − 30 Aralık 2026 → hafta" and r["text"].startswith(
            "1 ocağa"
        ):
            text, form = "0,29 hf.", "2/7 hf."
        elif line != "January 1, 2027 − December 30, 2026 → weeks":
            return False
    predicted = deepcopy(a)
    x = predicted["answers"][0]
    if x["text"] != text or x.get("exact") or x["rounded_at"] is None:
        return False
    digits = form.split()[0].rstrip("°")
    x["exact"] = dict(number=digits, text=form, unit=x["unit"])
    copy = digits.replace("−", "-")
    x["copies"].insert(1, dict(shown=copy, text=copy, way="Exact", digits=0))
    return predicted == b
