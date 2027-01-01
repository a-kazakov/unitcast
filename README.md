# One-Line Unit Converter

**Just type it.** A unit and currency converter for Android with one text field: you type what you want to convert in
plain words and get the answer while you type. It also calculates, with the units in place. Above the answer, you always
see how your question was understood.

## Try

| You type | You get |
|---|---|
| `€100` | today's rate, in the currency of your country first |
| `2 m in ft` | 6.56 ft |
| `30 °C` | 86 °F |
| `176 cm` | 5.77 ft, 5 ft 9.29 in, 1.76 m and more |
| `90 mi at 60 mph` | 1.5 h |
| `$30/h for 90 min` | 45.00 USD |
| `3 pm London` | the time where you are |
| `20% off 80` | 64 |
| `sqrt(16)` | 4 |

You can mix all of this in one calculation: `($20 + €10)/mo for 3 mo`.

If a word in what you convert has several meanings, like the ounces in `8 oz`, it has a menu above the answer, where you
pick the right one. If the word for what you want to get has several meanings, as in `€10 in dollars`, there is no
menu: you get a list with an answer for each of them.

## Install

Download the APK of the [latest release](https://github.com/a-kazakov/unitcast/releases/latest) and open it on a phone or
tablet with Android 8 or later.

## Languages

You can write queries in all 75 languages into which Android itself is translated, from Afrikaans to Zulu, also in several
of them at once. If a word belongs to several of your languages, the rest of the query decides which one is meant, then
your history, and only then the order of the languages in the settings. The app itself uses the language of your system.

## Privacy

No ads, no tracking, no account; the app goes online only for the exchange rates. See the [privacy policy](PRIVACY.md).

## For developers

Kotlin and Jetpack Compose. The app is called `unitcast` in the code. It is split into Gradle modules: the parser knows no
units, the units and languages are data, and the evaluator, the converter and the app build on them.
[CLAUDE.md](CLAUDE.md) has the table of the modules and all commands.

- [docs/SPEC.md](docs/SPEC.md): what the app does
- [docs/ENGINEERING.md](docs/ENGINEERING.md): the rules for the code
- [docs/LANGUAGE.md](docs/LANGUAGE.md): how queries are read, and the languages
- [docs/RANKING.md](docs/RANKING.md): the one score behind every choice

You need JDK 21 and the Android SDK with `platforms;android-37.2` and `build-tools;36.0.0`. Set `ANDROID_HOME`, then run:

```bash
./gradlew :app:assembleDebug                       # build
./gradlew -q :cli:run --args="'8 oz in liters'"    # try a query without a phone
node tools/tests/run.mjs                           # the tests
./gradlew detekt lint                              # the other checks
```

## Contributing

Found a bug, or missing a feature? Please [open an issue](https://github.com/a-kazakov/unitcast/issues): bug reports and
feature requests are very welcome, and so are questions and ideas. Pull requests are not accepted, but a good issue helps
just as much.

## Licence

You may use, copy and change the code, and share your version for free if it has its own name, icon and application ID and
does not look like this app. You may not use the name, the icon, the screenshots or the store texts for another app, or
make money with an app or product based on this code, unless you have written permission. The [licence](LICENSE) has the
exact conditions.

The data, the font and the libraries of others keep their own licences, listed in [NOTICE](NOTICE), and so do the files in
`.claude/skills`, listed in [SOURCES.md](.claude/skills/SOURCES.md).
