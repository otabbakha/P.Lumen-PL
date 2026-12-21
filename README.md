<p align="center">
  <img src="images/logo.png" width="96" alt="P.Lumen logo">
</p>

<h1 align="center">P.Lumen</h1>

<p align="center">
  <b>A free, open-source and unofficial companion app for Peugeot cars on Android</b><br>
  Electric, plug-in hybrid, mild hybrid and combustion.
</p>

<p align="center">
  <a href="https://github.com/otabbakha/P.Lumen-PL/releases/latest"><b>Download the latest APK</b></a>
</p>

<p align="center">
  <a href="https://ko-fi.com/omartabbakha"><img src="images/support.png" width="640" alt="Support P.Lumen on Ko-fi"></a>
</p>

> **Unofficial.** P.Lumen is an independent project. It is not affiliated with, endorsed by or connected to Stellantis, Peugeot or any of their brands. All trademarks belong to their respective owners. Use at your own risk.

<p align="center">
  <img src="images/vehicle.png" width="200" alt="Vehicle screen">
  <img src="images/statistics.png" width="200" alt="Statistics screen">
  <img src="images/trips.png" width="200" alt="Trips screen">
  <img src="images/settings.png" width="200" alt="Settings screen">
</p>

## Why P.Lumen

P.Lumen talks directly to the Stellantis Connected Car services from your phone. There is no server in between: your sign-in, tokens and PIN stay on your device. It uses no Google services, and maps come from OpenStreetMap.

## Features

<p align="center">
  <img src="images/buttons.gif" width="480" alt="Animated remote control buttons">
</p>

**Your car at a glance**
- Range, battery and fuel level, matched to your powertrain (EV, PHEV, mild hybrid, combustion)
- Live charging view with power, time to your charge limit and finish time
- Remote control: climate, start and stop charging, wake up, and horn, lights and locks where your car supports them
- Charge limit: P.Lumen stops charging at the limit you set
- Climate schedules and delayed charging with a simple time picker
- Location on an OpenStreetMap map, service reminder, 12 V battery, alerts and battery health
- Weather and outside temperature at your car's location

**Your charging cable, on your car**

Mark the charge flap once in the setup assistant with 4 to 8 points. P.Lumen then draws the charging cable right in your car's picture, with a light that pulses green while charging.

<p align="center">
  <img src="images/setup.png" width="480" alt="Marking the charge flap in the setup assistant">
</p>
<p align="center">
  <img src="images/cable.png" width="480" alt="Charging cable drawn on the car">
</p>

**Statistics**
- Since your last charge or refuel
- Monthly and yearly figures for distance, consumption, energy, cost and elevation
- Consumption by outside temperature
- Every charge with its charge curve, energy and cost, grouped by week
- Charging cycles by week, month and year

<p align="center">
  <img src="images/temperature.png" width="400" alt="Consumption by outside temperature">
</p>

**Trips**
- Kilometres per day
- Trips grouped by calendar week, with short stops merged into one trip
- Route map for every trip
- Private, tax and business categories with filters
- Export as CSV or PDF

**Electricity prices**
- Fixed price, peak and off-peak tariff, or dynamic price
- Or connect your [evcc](https://evcc.io) charger to use its live price and charging sessions

**Made for everyday use**

<p align="center">
  <img src="images/widgets.png" width="420" alt="Home screen widgets">
</p>
<p align="center">
  <img src="images/notification.png" width="420" alt="Live charging notification">
  <img src="images/shortcuts.png" width="300" alt="App shortcuts">
</p>

- Home screen widgets with a live charging view
- Notifications for charge limit, low battery, alerts and service
- App shortcuts and Quick Settings tiles
- App lock with fingerprint or face unlock
- Backup and restore
- English and German, with dark and light themes
- Built-in update check, plus a *Report a problem* button that sends no personal data

## Requirements

- Android 8.0 or newer
- A MyPeugeot account with a connected car
- For remote control, the 4-digit PIN from the MyPeugeot app and access to the phone number on your account for the SMS code

## Install

1. Download the latest `p-lumen-x.y.z.apk` from [Releases](https://github.com/otabbakha/P.Lumen-PL/releases/latest).
2. Open it on your phone. If Android asks, allow installs from your browser or file manager.
3. Follow the setup assistant.

<p align="center">
  <img src="images/setup-assistant.gif" width="300" alt="Setup assistant, step by step">
</p>

After that, P.Lumen checks this page for new versions and installs updates itself (*Settings → Updates*).

## Sign in

1. In the setup assistant, choose your country and tap **Sign in**.
2. Sign in with your MyPeugeot account on the Stellantis page. Your password goes only to Stellantis.
3. The browser passes the sign-in back to P.Lumen. If the official MyPeugeot app is installed it may catch this step. Turn it off for a moment, or copy the address of the error page (it contains `code=…`) and paste it into P.Lumen.

Want to look around first? Choose **Try the demo** to see the app with sample data, without an account.

## Remote control

1. Go to *Settings → Remote control* and tap **Request SMS code**.
2. Enter the SMS code and your MyPeugeot PIN, then tap **Activate**.

Stellantis allows only a few one-time codes per day. P.Lumen reuses its session, so normal use needs very few codes.

## Good to know

- **Battery optimisation.** For a reliable charge limit and notifications, allow P.Lumen to ignore battery optimisation (*Settings → Notifications*).
- **Remote commands on some networks.** Some VPNs and networks block the connection that remote commands use. Switching between Wi-Fi and mobile data usually helps.
- **Car pictures** are loaded from your own account while the app runs. The app contains no brand logos.
- **Brands.** Only Peugeot is supported for now.

## Feedback

Found a bug? Tap *Settings → Report a problem* in the app, or open an [issue](https://github.com/otabbakha/P.Lumen-PL/issues). Please include your car model and app version.

## Support the project

P.Lumen is free. If you like it, you can buy me a coffee on [Ko-fi](https://ko-fi.com/omartabbakha). Every coffee helps me keep the app going.

## Beta versions

Every change is built automatically and published as the rolling [beta](https://github.com/otabbakha/P.Lumen-PL/releases/tag/beta) pre-release. To get betas in the app, choose *Settings → Updates → Beta*. Betas install over the last stable version without uninstalling.

## Build from source

Requirements: JDK 17 and the Android SDK (API 35).

```
./gradlew assembleDebug
```

The APK is in `app/build/outputs/apk/debug/`. Unit tests: `./gradlew testDebugUnitTest`.

- `app/src/main/java/app/plumen/` – the app (Kotlin, Jetpack Compose)
- `remote/` – remote control, written from the protocol description in [docs/remote-protocol.md](docs/remote-protocol.md)
- `tools/strings_src.py` – English and German texts; run it to regenerate `strings.xml`

Official builds are signed in CI. A build you make yourself has a different signature, so uninstall the official app before installing it (this deletes its data; use *Backup* first).

## License

P.Lumen is free software: you can redistribute it and/or modify it under the terms of the [GNU General Public License version 3](LICENSE). It comes without any warranty.

Copyright © 2026 Omar Tabbakha.
