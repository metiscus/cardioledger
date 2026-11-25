# CardioLedger — v0.1.0

A local-first, open-source Android journal for people tracking heart failure and diabetes together. This is an early source prototype, not a validated medical device. No diagnosis, dosing recommendations, automatic clinical alarms, or continuous monitoring are provided. Keep following your care team's instructions and use the prescribed medical devices and reminders independently.

## Build

- Android Studio Meerkat or newer, Android SDK platform 35, JDK 17.
- Open this directory as an Android Studio project and sync Gradle. If using an external Gradle installation, use Gradle 8.11.1 (`gradle :app:assembleDebug`). A Gradle wrapper is not included.
- Android 8.0 (API 26) or later; target API 35.
- A GitHub Actions workflow installs dependencies, runs logic tests, and builds a debug APK when the repository is pushed to GitHub. It has not been executed in this environment.
- APK output: `app/build/outputs/apk/debug/app-debug.apk`.

## Current features

- Today view: weight (lb), blood pressure (mmHg), pulse (bpm), glucose (mg/dL), oxygen saturation (%), fluid and urine (mL, or US fl oz on input), sodium (mg), symptom notes.
- Latest daily readings with time, calendar-day weight differences at one and seven days when both dates have measurements, cumulative fluid and sodium with optional prescribed limits. Totals represent **logged amounts**, not complete intake by inference.
- Day navigation, historical measurement editing and deletion, and a 14-day tabular trend view. Missing values stay missing. Multiple readings are stored rather than overwritten; daily trend summaries show the latest reading (totals for fluid/sodium).
- User-entered recurring daily medication schedule (one row per scheduled time). Mark taken with actual time or explicitly not taken, or remove an incorrect record. Archive old schedules without deleting dose history. No notifications or missed-dose treatment advice. Current prescriptions are not projected into past dates.
- User-directed CSV export via Android's document picker. App-private SQLite data, no Internet permission, no analytics, no cloud backup. Exported files are sensitive; the app does not encrypt or control the destination. CSV is not yet a restorable backup and does not export settings or active schedule definitions. Uninstalling deletes local app data.

## Implementation

Native Java Android UI with framework widgets, SQLiteOpenHelper and no third-party runtime dependencies. `Store` handles persistence; `Logic` contains testable unit, date and CSV helpers; `MainActivity` renders screens and validates manual entry. No user health data or sample patient values are committed.

The database separates measurements, active medication schedules, and recorded dose events. Each measurement has an epoch timestamp, type, numeric value(s), context and source. Canonical units are as listed above; the paired BP values are systolic/diastolic. Dose events snapshot medication name, dose and scheduled time so archived prescriptions do not change the recorded history. `local_day` in the CSV is the display day (measurement timestamps are formatted in the current device zone); medication events retain the selected dose date. Travel/timezone history and schedule versioning should be improved before release. Clinical thresholds are not inferred from readings.

## Tests and limitations

`bash tests/run.sh` runs JVM-only tests for numeric validation, unit conversion, local day boundaries (including daylight saving transitions), CSV escaping and formatting. These passed in the development environment. The Android SDK and Gradle were unavailable there: the Android app has not been compiled, installed or UI-tested. Do not rely on it as your sole health record until tested, and retain an independent medication/monitoring routine. The native UI is deliberately minimal. Historical medication entry and schedule versioning are limited. A full backup/restore path, chart rendering, accessibility review, robust device imports, notification handling and instrumentation tests remain to be built.

## Roadmap

1. Build and install on a real device; test entry/edit/delete, persistence, midnight boundaries, device rotation, CSV, screen sizes, accessibility. Add SQLite instrumentation tests and more unit tests.
2. Add synchronized charts (7/30/90 days), symptom checklists, clinician-facing summaries, baseline/dry weight, configurable clinician-prescribed thresholds, historical dose correction, optional reminders with notification permission and reboot/timezone handling, and full versioned backup/restore. No medication adjustment automation. Keep explicit timestamps and provenance.
3. Integrate Health Connect with user-granted read permissions for weight, heart rate, BP, glucose and other supported measurements. Separate adapter from the manual workflow; deduplicate by source record ID and retain origin and measurement time.
4. Accu-Chek: identify exact model and firmware. Start with user-exported mySugr CSV; validate units and dates, preview rows, preserve source IDs and avoid duplicates. Investigate supported read-only Bluetooth or existing open-source interoperability only after checking meter compatibility and license terms. Do not use this app for insulin decisions.
5. Kestra ASSURE: leave the wearable and its official patient app completely unchanged. Request a vendor-supported export/API or a care-team data report. Only import authorized data downstream; never pair with, change, control, intercept or disrupt the live safety-critical device. Use BP cuff/independent pulse source for routine tracking.

## References

- AHA heart failure symptoms: https://www.heart.org/en/health-topics/heart-failure/warning-signs-of-heart-failure/managing-heart-failure-symptoms
- Android Health Connect data types: https://developer.android.com/health-and-fitness/health-connect/data-types
- mySugr CSV export: https://www.mysugr.com/support/en/can-i-import-and-export-data
- xDrip+ meter compatibility: https://github.com/NightscoutFoundation/xDrip
- ASSURE official information: https://www.kestramedical.com/patients/assure-system

Licensed under Apache-2.0; see LICENSE.
