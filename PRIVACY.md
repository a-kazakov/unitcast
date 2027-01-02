# Privacy policy of One-Line Unit Converter

In effect since 2 January 2027.

The app has no accounts, no ads and no analytics. The developer receives no data from it. Your queries never leave
your device, except in a backup that you have turned on in Android.

## What the app keeps on your device

- **History**: your last 1,000 queries with their answers. "Clear" on the history page deletes all of them.
- **Units**: which units you have lately used, how often and when, for up to 50 units. The units that you use most come
  first. Clearing the history does not change this.
- **Settings**: the languages of your queries, and whether the app may use the language model of the device.
- **Exchange rates**: the last ones that were downloaded.
- **Crash reports**: the last text in the field and, if the app crashes, the technical reason. For one day after a crash
  the settings offer you a report, which you can save or share yourself. It is never sent automatically, and your last
  query is included only if you keep that option selected. The app deletes this data when it starts after a day.

When the app first starts, it asks Android which keyboards and languages are turned on, to choose the languages of your
queries. It stores only these languages, never asks again, and sends none of this anywhere. Uninstalling the app, or
clearing its storage in the settings of Android, deletes everything on the device.

## Language model

Some phones have a language model of Android, Gemini Nano. If the app does not understand a query when you press Enter,
it gives the query to this model, which runs on your device, and the query does not leave it. You can switch this off in
the settings. The app keeps the latest of these queries in its memory until Android ends it, to show why one was not
understood. If you tap the line of the model in the settings to download it, Android and not the app does that.

## Backup

If the backup of Android is on, Android includes the history, the units and the settings in the backup of your device and
copies them to a new one. The exchange rates and the crash reports are not in it. The backup belongs to you and the provider of the backup,
usually Google; the developer has no access to it.

## Network

The app goes online only to download the exchange rates of the day: when you open it and every few hours while it is
closed, unless it has them already, and whenever you tap the update button in the settings. It asks
`latest.currency-api.pages.dev` (Cloudflare), and `cdn.jsdelivr.net` (jsDelivr) if the first one does not answer. Every
phone downloads the same file. As with any download, these servers see your IP address, the time, and the version of
Android and the model of your device, which Android adds to the request.
The request contains no query and no identifier of you. See the privacy policies of
[Cloudflare](https://www.cloudflare.com/privacypolicy/) and [jsDelivr](https://www.jsdelivr.com/terms/privacy-policy).

Links on the page "About" open in your browser.

## Changes and questions

Changes of this text are in its [history](https://github.com/a-kazakov/unitcast/commits/main/PRIVACY.md). Please ask
questions in the [issues of the project](https://github.com/a-kazakov/unitcast/issues), which are public.
