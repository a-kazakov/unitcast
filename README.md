# One-Line Unit Converter

**Just type it.** A unit and currency converter for Android with one text field: you type what you want to convert in
plain words and get the answer while you type. It also calculates, with the units in place. Above the answer, you always
see how your question was understood.

## Try

| You type | You get |
|---|---|
| `5 miles in km` | 8.04672 km |
| `100 usd in eur` | today's rate |
| `240 miles at 60 mph` | 4 h |
| `$30/h for 90 min` | 45.00 USD |
| `176 cm to ft+in` | 5 ft 9.29 in |
| `3 pm Seattle in London` | 11:00 pm in London, United Kingdom, and 6:00 pm in London, Ontario |
| `20% off 80` | 64 |
| `sqrt(3^2 + 4^2)` | 5 |

You can mix all of this in one calculation: `(20 eur + 10 usd)/mo over 3 months`.

If a word in what you convert has several meanings, like the ounces in `8 oz`, it has a menu above the answer, where you
pick the right one. If the word for what you want to get has several meanings, as in `100 eur in dollars`, there is no
menu: you get a list with an answer for each of them.

## Install

Download the APK of the [latest release](https://github.com/a-kazakov/unitcast/releases/latest) and open it on a phone or
tablet with Android 8 or later.

## Languages

You can write queries in Amharic, Arabic, Bengali, Burmese, Chinese, Czech, Dutch, English, Filipino, French, German,
Greek, Gujarati, Hindi, Hungarian, Indonesian, Italian, Japanese, Kannada, Korean, Malay, Malayalam, Marathi, Nepali,
Odia, Persian, Polish, Portuguese, Punjabi, Romanian, Russian, Sinhala, Spanish, Swahili, Tamil, Telugu, Thai, Turkish,
Ukrainian, Urdu, Vietnamese and Zulu, also in several of them at once. If a word belongs to several of your languages,
the rest of the query decides which one is meant, then your history, and only then the order of the languages in the
settings. The app itself uses the language of your system.

## Privacy

No ads, no tracking, no account; the app goes online only for the exchange rates. See the [privacy policy](PRIVACY.md).

## For developers

Kotlin and Jetpack Compose. The app is called `unitcast` in the code. It is split into Gradle modules: the parser knows no
units, the units and languages are data, and the evaluator, the converter and the app build on them.

You need JDK 21 and the Android SDK with `platforms;android-37.2` and `build-tools;36.0.0`. Set `ANDROID_HOME`, then run:

```bash
./gradlew :app:assembleDebug                       # build
./gradlew -q :cli:run --args="'8 oz in liters'"    # try a query without a phone
./gradlew detekt lint test :app:verifyRoborazziDebug   # the checks
```

## Licence

[LICENSE](LICENSE). The data and libraries of others are listed in [NOTICE](NOTICE), and the files in `.claude/skills` in
[SOURCES.md](.claude/skills/SOURCES.md).
