# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users

One person: the owner of a 2018 Samsung Galaxy Watch 46 mm (SM-R800) that now runs an unofficial Wear OS 3.5 port. He is a developer who built and flashed the system himself. The job, in his words when asked what he wants on raising his wrist: "Info del día" — the state of his day at a glance.

## Product Purpose

A personal home screen (launcher) that replaces the stock Wear OS watch face and shows the day's information first. Success: one wrist raise answers "how is my day going" without opening any app. Opening apps stays possible but is secondary.

## Positioning

Built for exactly one watch and one person, on hardware Samsung abandoned. It can assume this device's screen, bezel and sensors instead of serving every Wear OS watch.

## Operating Context

- Glanced at for a second or two, on the wrist, indoors and outdoors, day and night.
- Round 360 × 360 px AMOLED display, about 1.3 in; the device reports itself as a Google Pixel Watch.
- Rotating physical bezel (delivered as rotary input), two side buttons, touch.
- Always-on display is enabled by the user, so the screen also spends time in ambient mode.
- Paired with an Android phone through the Google Pixel Watch app.
- Tested first in a round Wear OS 3 (API 30) emulator, then on the watch over wireless ADB.

## Capabilities and Constraints

- Kotlin + Jetpack Compose for Wear OS (Material 3), minSdk/targetSdk 30. Existing code: `launcher/`.
- Current version: time at top, alphabetical app list; set as HOME via `cmd package set-home-activity`.
- Replacing HOME removes the stock watch face's tiles, notification shade and quick settings; any of these the launcher wants must be rebuilt or linked.
- Port caveats from its issue tracker: heart-rate sensor reports, Bluetooth dropouts, partial deep sleep (shorter battery). Data the launcher shows must degrade gracefully when a source is missing.
- Undecided: which day data sources are shown (date, battery, notifications, steps, weather, calendar) and in what priority.

## Evidence on Hand

- Screenshots of the current launcher on the watch and emulator.
- No real health, weather or calendar data has been wired yet; any shown in mock-ups is synthetic.

## Product Principles

- The day first, apps second.
- Readable in one glance at 1.3 inches; nothing that needs reading twice.
- Honest about missing data: an empty state, never a made-up number.
- Kind to the battery: ambient mode and dark ground are the norm, not an afterthought.

## Accessibility & Inclusion

Large type and high contrast for outdoor glances; respect the system font scale.
