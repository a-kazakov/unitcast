# Replay

Run from `core/` with a UTF-8 JSON object per input line.

```sh
echo '{"text":"8 oz"}' | RATES=data/corpus/rates-usd.json cargo run --release -p unitcast-replay
```

The default language, region format, zone and date match the corpus. Optional fields are
`active` (a list of language codes), `shown`, `format`, `region`, `hourly` (true for
a 24-hour clock), `now`, `zone`, `count`, `picks` (encoded readings), `favourites`
and `languages` (encoded score tables), and `copy` (a zero-based answer index).

Each output line contains the response, including history and updated score tables on success.
Every request starts with its own supplied scores and readings. Timings on stderr include
engine setup whenever the language selection changes, and exclude JSON and history encoding.

`regions.txt` models the device preference independently of the language. It uses
OpenJDK 21.0.7's available currency for each ISO country. To regenerate in JShell, use

```java
for (String country : Locale.getISOCountries()) {
    var currency = Currency.getInstance(Locale.forLanguageTag("und-" + country));
    if (currency != null) System.out.println(country + " " + currency.getCurrencyCode());
}
```
