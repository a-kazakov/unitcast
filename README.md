# unitcast

A one-line calculator and unit converter for Android. Type a request as plain text and see at once how
it was understood and the answer in the units you need.

The project is at its foundation stage: the build, the module boundaries and the checks are in place,
the calculator is not written yet.

## Build

You need JDK 21 and the Android SDK with `platforms;android-37.2` and `build-tools;36.0.0`. Set
`ANDROID_HOME`, then run:

```bash
./gradlew :app:assembleDebug
```

## Licence

[LICENSE](LICENSE). The files in `.claude/skills` come from other authors under their own licences, see
[.claude/skills/SOURCES.md](.claude/skills/SOURCES.md). The names of places come from GeoNames under CC BY 4.0, see
[NOTICE](NOTICE).
