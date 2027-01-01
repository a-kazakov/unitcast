"""A generic degree suffix cannot change an explicitly named temperature scale."""

import re

patterns = (
    re.compile(r"摄氏[0-9]+(度)是多少华氏度"),
    re.compile(r"摂氏[0-9]+(度)を華氏に"),
    re.compile(r"섭씨 [0-9]+(도)를 화씨로"),
    re.compile(r"화씨 [0-9]+(도)는 섭씨 몇 (도)"),
)


def explicit_scale(req, old, new):
    if not old.get("readings") or new.get("readings") != [] or new.get("menus") != []:
        return False
    text = req["text"]
    m = next((m for p in patterns if (m := p.fullmatch(text))), None)
    if not m:
        return False
    reverse = len(m.groups()) == 2
    ids = ["celsius", "fahrenheit"]
    if old.get("units") != (ids[::-1] if reverse else ids):
        return False
    if not old.get("answers") or old["answers"][0]["key"] != old["units"][1]:
        return False
    source = old["parsed"]["segments"][1]["source"]
    if source != {"start": 0, "end": 2}:
        return False
    if reverse and old["parsed"]["segments"][2]["source"] != {
        "start": m.start(1),
        "end": m.end(2),
    }:
        return False
    history = text + "\t" + old["answers"][0]["text"]
    reading = "1*celsius^1"
    spans = [m.span(i + 1) for i in range(len(m.groups()))]
    expected = [f"{start}:{end}:{reading}:default" for start, end in spans]
    if old["readings"] != expected or old.get("history") != "\t".join(
        [history] + expected
    ):
        return False
    menus = []
    if not reverse:
        labels = []
        for j in [1, 2]:
            span = old["parsed"]["segments"][j]["printed"]
            labels.append(old["parsed"]["text"][span["start"] : span["end"]])
        options = [
            {"reading": f"1*{key}^1", "name": name} for key, name in zip(ids, labels)
        ]
        menus.append(
            {
                "selected": reading,
                "span": {"start": m.start(1), "end": m.end(1)},
                "options": options,
            }
        )
    return old.get("menus") == menus and new == dict(
        old, history=history, menus=[], readings=[]
    )
