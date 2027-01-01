"""Fixed English word-soup readings. Each input is a splice or mutation.

A stricter grammar can require grouping between two complete requests.
Where a splice gained or changed an answer, keep the entire reading and
the independently checked result together. Never accept a new splice
just because its words resemble one in this list.
"""

# Input | required diagnostic
REJECTED = dict(
    row.split("|")
    for row in """\
$5 ^ 0 kg|Syntax
(20 h in 20 h) at 8 h/day in days|IncompatibleUnits
1 h + 30 min at $20/h per 10 kg for 5 days|IncompatibleUnits
10 km in 55:30 / $20 for 4|MissingOperator
2 liters in oz in 2 h / 0|MissingOperator
20 each + 5 electron volts|Syntax
26 L at 8 L/100km * 60 m h|Syntax
3 acre-feet in ML per 210 miles at 3.5 mi/kWh at $0.4/kWh|IncompatibleUnits
5 log 50 cents|IncompatibleUnits
5 tn sec(90 deg)|IncompatibleUnits
500 please in lbf|IncompatibleUnits
arsinh(1) / a smoot in cm|Syntax
how long until 17:00 / 42 km in 3:30:00|IncompatibleUnits
root(16) log(8, 1 + 1)|MissingOperator
sample variance(1, 2, 3) of an hour from now|IncompatibleUnits
time left until 17:00 * 80 - 10%|IncompatibleUnits
what percentage of 2 hours is 15 minutes * 1 ell in inches|IncompatibleUnits
""".splitlines()
)

# Input | reading | answer at the benchmark precision and rates
READINGS = {
    source: (line, answer)
    for source, line, answer in (
        row.split("|")
        for row in """\
$0.10/min for 1.5 h in €0.3/kWh * 100 kWh in USD|0.10 USD/minute × 1.5 hours ÷ (0.3 EUR/kilowatt-hour × 100 kilowatt-hours) → USD/EUR|0.30 USD/EUR
$5 every W for 2 weeks|5 USD/week × 2 weeks|10.00 USD
$5,000 at $2.5/ft² per 200 barrels at $70/barrel|5000 USD × (2.5 AUD/foot^2 ÷ 200 oil barrels ÷ 70 USD/oil barrel)|0.58 USD/ft²
0.5 btc at 60000 usd/btc in acos(-1) per degree|0.5 BTC × 60,000 USD/BTC ÷ (acos(−1)/degree)|166.67 USD
1 / 3 * 3 / 40 h/week at $20/h in eur|1 ÷ 3 × 3 ÷ 40 hours/week × 20 USD/hour → EUR/hour|78.76 EUR/h
1 h + 30 min at $20/h in 0x64 USD in EUR|(1 hour + 30 minutes) × 20 AUD/hour ÷ 0x64 USD → EUR/USD|0.18 EUR/USD
1 h + 30 min at $20/h per NT$10|(1 hour + 30 minutes) × (20 USD/hour ÷ 10 TWD)|99.21546558
1,000 square inches in square feet in (4 m * 5 m + 3 m * 2.5 m) at €14/m²/month|(1000 inches^2 → feet^2) × ((4 meters × 5 meters + 3 meters × 2.5 meters) × 14 EUR/meter^2/30 days)|2,673.61 ft²·EUR/mo
10 bucks/mo per 1 year / 10 stone in pounds|10 USD/30 days × 365 days ÷ 10 stone → pounds/stone|9.53 GBP/st
1000 tokens at $3 per million tokens * S$20|1000 tokens × (3 USD ÷ 1,000,000 tokens) × 20 SGD|0.0461 USD²
11 st 11.35 lb 20 lb|11 stone + (11.35 × log2(20)) pounds → pounds|203.05 lb
15% off $89 * a dozen / 4|(89 USD − 15% × 89 USD) × 12 ÷ 4|226.95 USD
20 out of 80 per 3 kg * 4 in lb|20 ÷ 80 ÷ 3 kilograms × 4 → pounds|6.61 lb
25 in turns + seconds per day|25 radians → turns + seconds/day|3 turns + 531,398.37 s/day
26.2 miles at 9 min/mi per $3 each for 5|5 × (26.2 miles × (9 minutes/mile ÷ 3 USD))|393 min/USD
30 min every 2 h for 2 days / 1.500 km in m|30 minutes ÷ 2 hours × (2 days ÷ 1.500 kilometers) → minutes/kilometer|480 min/km
30 psi * 6 in2 in lbf in 440 Hz * 3 / 2|(30 pounds-force/inch^2 × 6 inches^2 → pounds-force) ÷ (440 hertz × 3 ÷ 2)|1.21 N/Hz
30 rad at 2 rad/rad per 26.2 miles into km|30 radians × (2 radians/radian ÷ 26.2 miles) → kilometers|0.7 km
364.4 every in feet|364.4/inch → feet|0.000229 ft
5 + 3 min + 40deg21m|5 radians + 3 × min(40 degrees, 21 degrees) → arcminutes|20,968.73 arcmin
5 kg at 12 EUR/lb + round(atan(1))|5 kilograms × 12 EUR/kilogram ÷ log2(round(atan(1) → radians))|∞ EUR
720 h at 0.096 USD/h how much is a dollar in yen|720 hours × 0.096 USD/hour/AUD → JPY/AUD|11,249.46 JPY/AUD
9 W * 1 year in kWh in acos(-1)/degree|(9 watts × 365 days → kilowatt-hours) ÷ (acos(−1)/degree)|1,576.8 kJ
L / $ / 10 eur|(1 USD → HNL) ÷ 10 EUR|0.093757826
acos(-1) per degree in 1 Sv in rem|acos(−1)/degree ÷ 1 sievert → rems|0.56 rem
between Dec 1, 2026 and Dec 29, 2026 in days in 5 Mbps for 2 h in GB please|(December 29, 2026 − December 1, 2026 → days) × 5 megabits/second ÷ 2 hours → GB/hour|756 GB/h
in - 1 days|December 29, 2026 + (−1 days)|December 28, 2026
km/mile in 2 decades in days|1 kilometer/mile ÷ (2 × 3650 days) → days|11,748.21 days
ml in 3 cups per $3600 per 0 g|1 milliliter ÷ (3 US cups ÷ 3600 USD ÷ 0 grams)|0 USD·g
percent change from 50 to 75 per 1 degree 1 minute 1 second|((75 − 50) ÷ 50 → %) ÷ (1 degree + 1 arcminute + 1 arcsecond)|1,614.05°
today until Feb 14, 2027 in days / 45 min at 0.5 in/h in mm|(February 14, 2027 − December 29, 2026 → days/45 arcminutes) × 0.5 inches/hour → millimeters/45 arcminutes|187.52 mm/45 arcmin
usd 2^4|(2^4) USD|16.00 USD
""".splitlines()
    )
}


def fragment(req, old, new):
    source = req["text"]
    if req != {"text": source}:
        return False
    if source in REJECTED:
        error = new.get("error", {})
        span = error.get("span", {})
        return (
            bool(old.get("answers"))
            and set(new) == {"buttons", "error"}
            and error.get("reason") == REJECTED[source]
            and 0 <= span.get("start", -1) < span.get("end", -1) <= len(source)
        )
    if source not in READINGS or not new.get("answers"):
        return False
    line, text = READINGS[source]
    answer = new["answers"][0]
    number = text.removesuffix(answer["unit"]).rstrip()
    exact = answer.get("exact") or {}
    return (
        new["parsed"]["text"] == line
        and answer["text"] == text
        and answer["number"] == number
        and exact.get("text") == ("5/9 rem" if text == "0.56 rem" else None)
        and new["history"].split("\t")[:2] == [source, text]
    )
