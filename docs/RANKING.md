# How unitcast ranks: one score

Word meanings, languages, places, answer units and buttons share one preference score.

**score = (start + uses) × hints**, with **start = 3 / (1 + place)**.

Table order supplies the starting weights 3, 1.5, 1, 0.75, 0.6 … and 0 without a place. `score` in `core/parser/src/data.rs` adds recent uses. Each hint multiplies this sum. The parser weighs the resulting preferences alongside grammatical evidence when it compares complete readings.

## 1. Inputs

| Input | Source | If absent |
|---|---|---|
| place | the order in the data files | start = 0 |
| local units | the country of the phone: its currency, if there is a rate. A set of units, whatever they measure | no unit moves |
| uses of a unit, a set, a place or a meaning | what the user did (section 5) | 0 |
| uses of a language | the same, one for each query | 0 |
| languages | the user's list, in order | the default of the app |
| the query | its text, picked meanings, the meanings that it had in the history | |

**Decay.** Each use adds 1. Each stored item has its own score and timestamp. After an elapsed time of `t` milliseconds its weight is `score × 2^(-t / 604800000)`, including time when the app is closed. A clock moved backwards gives an age of zero. Seven uses a day apart give about 5.3 just after the seventh use and about 2.65 a week later.

For ranking, `core/engine/src/preferences.rs` rounds the supplied time down to the start of the UTC hour. For an edit, `core/history/src/scores.rs` uses the actual time of the edit and updates only the changed items. It keeps the top 50 entries in each of two lists, one for languages and one for all other choices. Equal scores keep their previous order.

**Local first.** A local candidate takes the place of the first one in its list that measures the same. That one and those below it move down by one. So `$` in Singapore is SGD, but `5 pounds` in Britain stays a weight.

## 2. Hard conditions

They exclude and never rank. A meaning must fit the sentence. A picked meaning is the only one. An answer needs a rate, the dimension of the result or its inverse, and a unit of the same family. It does not repeat a written amount. A set needs two parts that are not zero. If the query does not say that a number counts turns, units of angles are not an answer to it.

## 3. What a word means

The parser looks up the spelling in each active language. It tries exact case first, then prefers names without the unlikely mark and breaks ties by data order. It applies local priority within each language. A borrowed symbol gives way to the same reading in a language that lists it directly. Case marks in [the language data](LANGUAGE.md) can also restrict which alternatives appear.

| Hint | Factor |
|---|---|
| another letter case, in a target too | × 1/2 |
| marked unlikely in the data | × 1/4 |
| language | × its score ÷ the best score of the languages of the user |
| each other word that this language knows and another candidate language does not | × 1000 |
| a saved default reading | use 1,000,000 in place of the usual uses |
| each unit that the result of the query has with this meaning: none for a number, one for what a single unit measures | × 0.6 |

A meaning that does not denote a unit (a number, `in`) has the first place of its language. Places on the map and the units of an angle that the query leaves open are lists like all others; next to a written angle a plain number has its unit.

For competing meanings the parser adds 100 to the cost of a reading for each halving of its score relative to the best one. A unit scoring at most a fifth of the best score without history usually gets an extra 4,000 per halving relative to that baseline. A user's preference can therefore promote a rare unit without making other units rare.

An attached power such as `in2` takes precedence over splitting off an operator or conversion word. An explicit choice can override it. A digit that starts another quantity in a sequence such as `1h30m` stays with that quantity. Among equally complete spellings the parser chooses the reading with the lowest total cost. Menus offer distinct, compatible readings. A target with several meanings gives an answer for each. If several of its words are open, as in `years+months`, the alternatives change one word at a time.

## 4. Which units answer, and in which order

`families.txt` gives each kind of thing three columns: metric, US, other. The place is the position in the column; a set such as `foot+inch` is a member like others. Candidates are all members, and every unit of the same kind that the user has used or the query calculates with. A quotient or product without a family (EUR/kg) has candidates: itself with one factor swapped for another unit of the family of that factor, and those that the user has used. The new factor has the score, compared with the one that it replaces; only the number is that of the whole.

| Hint | Factor |
|---|---|
| the query calculates with this unit, or with one of the same size (W·s is J); its place is then the order in the query | × 2 |
| the unit is not of the system that is asked for: the other one for a written amount, its own for a result | × 1/2 |
| its number only has a different decimal point from one that is already there: the written one, or that of an answer before it | × 1/8 |
| readable: nothing between 1 and 3,400, and outside of that min(x, 3400/x)¹⁴; x is the number, for a set that of its largest part | × 0 … 1 |

A number is compared only with those of units of the same scale: the same dimension, currencies and zero, so their ratio is fixed. The best of them keeps its score, and the others lose by how much harder they are to read. So 0.5 km gives way to 500 m, but 0.94 EUR has nothing to give way to, and neither does 0.5 °C. The unit of the query does not give way to one that only divides by something else: `20 EUR per 25 days` is 0.80 EUR/day, and the amount for a year comes later. In a result, the units of another scale lose as much as its own unit does, so that another currency is not ahead only because its number is larger. This holds for every unit, without exceptions. Where the old unit's system is unknown, nothing is halved.

Units that only move the decimal point of each other, such as USD/L and USD/m³, are one choice. When one of them is the best of all, the place is that of the group, and it goes to the member with the highest score if the number counts with the power 3 instead of 14: 0.79 USD/L, and not 792 USD/m³. The others then have the hint for the decimal point.

*Calculates with*: the unit of the result, if its units are written in the query, and those of all written amounts that measure the same, except one that the query divides by. A sum has the unit of its first amount. A unit of the result that nobody has written, such as the days between two dates or the unit of an open angle, comes last.

All lengths of a year or a month are one unit here. The answer has the length of the query, or else the one that the user uses most. Moments keep a fixed order of forms: they are not units.

**Buttons:** after an amount, and after an amount with an unfinished rest, the units of its answers in their order, then the other likely ones that convert it. Otherwise start + uses, with the place in `starters.txt` for the country and the uses counted as for answers: those of a compound unit that no family lists count for its parts. At most 24.

## 5. What the user does

| Action | Adds |
|---|---|
| types a query (it stays for 1.5 s, or Enter, or leaving) | 1 to each unit written, to each meaning that does not denote a unit, and to its language |
| picks a meaning in a menu | the query counts with this meaning; a place counts only if picked |
| copies an answer | 1 to each unit of that answer |
| taps a button | nothing by itself: the unit is now typed |
| changes the order of the languages | nothing: the languages get new places |

A query counts each thing once, however often it is edited; a set counts as itself and for its units. A product that no family lists (USD/month) counts for each of its units.

## 6. Where the numbers come from

- **1/2 for the letter case**, a weak hint, because phones choose the case; **1/4 for unlikely**, a real doubt: about 11 uses beat it.
- **0.6 for each unit of the result** must be between 1/1.41 and 1/1.73: `$100 / 5 pounds` stays dollars for a weight, and `8 oz / 2 cups` becomes a number.
- **3 within a group** must be between 2, for `1/2 kg` as 500 g, and 4.7, for `$3/gal` in liters.
- **Known weak spots:** `45 mins` is 2,700 s before 0.75 h. Only a limit near 1,000 instead of 3,400 fixes it, and then `1 t` is in short tons, `1 kWh` in kcal and `50 min` 0.83 h. `5 mw` has 0.0171 BTU/h before 0.005 W, because that is 5 mW with another decimal point.
- **1/8 for the decimal point:** with 20 uses of centimeters `5 m` is still shown in feet first, with 40 it is not.
- **1 to 3,400 and the power 14:** found with 78 queries whose best answer is clear. `10 km at 12 km/h` is 50 min and not 0.83 h, `50 GB at 12.5 MB/s` 1.11 h and not 4,000 s. A limit of 1,000 misses 8 of them, this one 4, and a smooth curve between 6 and 14.

## 7. Examples

**`$100` in Singapore.** `$` lists USD, AUD, CAD, HKD, SGD …; local first: SGD 3, USD 1.5, AUD 1. It is 100 SGD, and the answers are USD, EUR, JPY. After a week of daily queries with USD: USD 1.5 + 5.3 = 6.8, so it is 100 USD.

**`8 oz`** is written in the US system. `oz`: ounce 3, fluid ounce 1.5. Answers: gram 1.5 (226.8), pound 3 × ½ × 0.5¹⁴, kilogram 3 × 0.23¹⁴. So 226.8 g comes first, then 0.5 lb.

**`5 km`** is metric. Mile 3 (3.11); yard 0.6 and foot 1.5, whose number 16,404 is five times too large; meter 1.5 × ½ × ⅛. So 3.11 mi, 5,468.07 yd, 5,000 m.
