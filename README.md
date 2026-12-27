# CardioLedger — v0.1.0

A local-first, open-source Android journal for people tracking heart failure and diabetes together. This is an early, unvalidated prototype.

> **Not a medical device.** CardioLedger records what you type in, what you download from a glucose meter, and what you optionally import from Health Connect. It does not diagnose, interpret readings, calculate doses or raise medical alarms. Meter sync can miss readings, meter clocks can be off, third-party Health Connect and wearable readings can be inaccurate, delayed or missed, entries can be mistyped, and optional reminders can be delayed or missed. Never use it to decide medication or insulin doses, and never wait for it in an emergency. Follow your care team's action plan and use your prescribed devices and reminders independently. Provided "as is", without warranty, under Apache-2.0.

Status: built and used by hand on one Pixel 9a with one Accu-Chek Guide. Only debug builds exist; there is no release signing or store listing yet.

## Build

- Android Studio Meerkat or newer, Android SDK platform 35, JDK 17.
- Open this directory as an Android Studio project and sync Gradle, or run `./gradlew :app:assembleDebug` (Gradle wrapper 8.11.1 included). Create `local.properties` with `sdk.dir=/path/to/android-sdk` if Gradle cannot find the SDK.
- To install on a USB-connected phone with USB debugging on: `./gradlew :app:installDebug`.
- Android 8.0 (API 26) or later; target API 35.
- A GitHub Actions workflow installs dependencies, runs logic tests, and builds a debug APK when the repository is pushed to GitHub.
- APK output: `app/build/outputs/apk/debug/app-debug.apk`.

## Current features

- Today view: weight (lb), blood pressure (mmHg), pulse (bpm), glucose (mg/dL), oxygen saturation (%), fluid and urine (mL, or US fl oz on input), sodium (mg), symptom notes.
- Latest daily readings with time, calendar-day weight differences at one and seven days when both dates have measurements, cumulative fluid and sodium with optional prescribed limits. Totals represent **logged amounts**, not complete intake by inference.
- Day navigation, historical measurement editing and deletion. Missing values stay missing. Multiple readings are stored rather than overwritten.
- **Today → Meals & activity:** log a meal with an optional low/medium/high carb estimate and note, or an activity with a description and optional duration in minutes. Edit or delete entries on Today or in History. Both are included in the PDF and CSV; the CSV `value` is the carb level or duration in minutes, blank when unspecified.
- **Settings → Post-meal glucose reminders:** opt in and allow notifications. A reminder is due two hours after the recorded meal time, only between 8:00 a.m. (inclusive) and 9:00 p.m. (exclusive) in the device's local time. No overnight catch-up. Android may delay delivery, and reminders are dropped if they are an hour late or outside the daytime window.
- Trends: touch-inspectable charts for each metric over 7, 30 or 90 days. Blood pressure shows systolic and diastolic. Glucose can be filtered by meal context (fasting, before/after meal, bedtime, casual, untagged). Dense watch/Health Connect pulse and SpO₂ streams are plotted as daily averages with min–max range bands and selectable manual overlay points. Gaps mean no reading, never zero.
- Optional tracking (Settings): water/fluid, sodium and urine output are off by default and stay off Today, Trends and the report until switched on. Existing entries are kept when hidden.
- Accu-Chek Guide sync (Settings → Sync meter): read-only download over Bluetooth LE using the standard Glucose Service. Imports glucose values and meal markers when the meter recorded them, ignores control-solution tests, skips duplicates, and uses the meter's own clock (check a few readings against the meter screen). A reading you delete returns on the next sync. Tested on one Guide; other meters are untested.
- **Automatic meter sync (Android 12+):** in **Settings → Blood glucose meter**, complete one manual sync, then choose **Enable automatic sync** and approve Android's request for that meter. Android can wake CardioLedger when it detects the associated meter, without opening the app first. Check **Last automatic attempt** in the same settings card for the time and import result, or check **Today → Glucose**. Bluetooth and Nearby devices permission must stay on. If the meter isn't detected or another app is using it, use manual sync. Turning off automatic sync does not unpair the meter or delete readings.
- **Health Connect (Android 14+, optional):** in **Settings → Health Connect**, separate **Read** and **Write** toggles (both off by default) connect directly to Android's built-in Health Connect framework service with no third-party dependencies. When Read is on, CardioLedger imports the last 30 days on open and via **Sync now** (weight, BP, resting heart rate, single-sample pulse, glucose with meal context, SpO₂, exercise sessions, and water/sodium when enabled in Optional tracking), skips multi-sample heart-rate streams and its own writes, and keeps deleted imports deleted. High-frequency watch pulse and SpO₂ readings are kept separate from manual entries and collapsed into daily averages, min–max ranges, and compact intraday graphs on Today (with daily summaries in History and the PDF report, plus an inspect dialog for individual readings). When Write is on, new and edited manual entries (and entries pushed via **Push last 30 days**) are shared with Health Connect; meter and Health Connect imports are not re-exported, and deleting a manual entry or marking it as a test removes the copy CardioLedger wrote. Hidden on Android 8–13.
- Doctor report (Settings): 30-day PDF with summary table, charts, glucose by context, symptom notes, recorded dose counts and entries (with high-volume Health Connect watch readings summarized per day instead of flooding the table), shared through the Android share sheet or saved to a location you choose. It contains your entries only, with no interpretation. Optional name and date of birth.
- User-entered recurring daily medication schedule (one row per scheduled time). Mark taken with actual time or explicitly not taken, or remove an incorrect record. Archive old schedules without deleting dose history. No dose reminders or missed-dose treatment advice. Current prescriptions are not projected into past dates.
- User-directed CSV export via Android's document picker. App-private SQLite data, no Internet permission, no analytics, no cloud backup. Exported files and PDF reports are sensitive; the app does not encrypt or control the destination. CSV is not yet a restorable backup and does not export settings or active schedule definitions. Uninstalling deletes local app data.

## Implementation

Native Java Android UI with framework widgets, SQLiteOpenHelper and no third-party runtime dependencies. `Store` handles persistence; `Logic` contains testable unit, date and CSV helpers; `MainActivity` renders screens and validates manual entry. No user health data or sample patient values are committed.

The database separates measurements, active medication schedules, and recorded dose events. Each measurement has an epoch timestamp, type, numeric value(s), context and source. Canonical units are as listed above; the paired BP values are systolic/diastolic. Dose events snapshot medication name, dose and scheduled time so archived prescriptions do not change the recorded history. `local_day` in the CSV is the display day (measurement timestamps are formatted in the current device zone); medication events retain the selected dose date. Travel/timezone history and schedule versioning should be improved before release. Clinical thresholds are not inferred from readings.

## Tests and limitations

`bash tests/run.sh` runs JVM-only tests for numeric validation, unit conversion, local day boundaries (including daylight saving transitions), CSV escaping and formatting, Bluetooth glucose record and context decoding, glucose context tagging, and Health Connect unit conversion, interval bounds, and daily-summary/bucketing helpers. The app builds and has been installed and used by hand on one Pixel 9a (Android 16); there are no automated UI or instrumentation tests. Do not rely on it as your sole health record until tested, and retain an independent medication/monitoring routine. The native UI is deliberately minimal. Historical medication entry and schedule versioning are limited. A full backup/restore path, accessibility review, robust device imports, notification handling and instrumentation tests remain to be built.

## Roadmap

1. Build and install on a real device; test entry/edit/delete, persistence, midnight boundaries, device rotation, CSV, screen sizes, accessibility. Add SQLite instrumentation tests and more unit tests.
2. Add symptom checklists, baseline/dry weight, configurable clinician-prescribed thresholds, historical dose correction, and full versioned backup/restore. No medication adjustment automation. Keep explicit timestamps and provenance.
3. Health Connect integration is implemented for Android 14+ using the built-in framework API (`HealthConnectManager`) with separate opt-in read/write toggles. Remaining: verify on real devices with multiple data sources (scales, BP cuffs, watches), add optional Android 8–13 support only if needed, and consider optional history (>30 days) access.
4. Glucose meters: direct Bluetooth sync is done for the Accu-Chek Guide (read-only). Remaining: confirm behavior when the meter is also paired to the vendor app, keep deleted readings deleted across syncs, optionally import user-exported mySugr CSV (validate units and dates, preview rows, preserve source IDs, avoid duplicates). Do not use this app for insulin decisions.
   - Verify automatic sync after a normal measurement on the Guide with the phone locked and the app process absent, both with and without the vendor app connected. Android's detection timing and the meter's availability can affect whether a reading is imported automatically.
5. Kestra ASSURE: leave the wearable and its official patient app completely unchanged. Request a vendor-supported export/API or a care-team data report. Only import authorized data downstream; never pair with, change, control, intercept or disrupt the live safety-critical device. Use BP cuff/independent pulse source for routine tracking.

## References

- AHA heart failure symptoms: https://www.heart.org/en/health-topics/heart-failure/warning-signs-of-heart-failure/managing-heart-failure-symptoms
- Android Health Connect data types: https://developer.android.com/health-and-fitness/health-connect/data-types
- mySugr CSV export: https://www.mysugr.com/support/en/can-i-import-and-export-data
- xDrip+ meter compatibility: https://github.com/NightscoutFoundation/xDrip
- ASSURE official information: https://www.kestramedical.com/patients/assure-system

## Contributing and issues

Issues and pull requests are welcome. Never post real health data (readings, exports, PDF reports, screenshots of your entries) in an issue or pull request; use made-up values.

Licensed under Apache-2.0; see LICENSE.
