<p align="center">
  <img src="images/logo.png" width="96" alt="P.Lumen logo">
</p>

<h1 align="center">P.Lumen</h1>

<p align="center"><b>English</b> · <a href="README.de.md">Deutsch</a> · <a href="README.fr.md">Français</a></p>

<p align="center">
  <b>An open-source, unofficial companion app for Peugeot cars on Android</b><br>
  Electric, plug-in hybrid, mild hybrid and combustion.<br>
  Citroën, DS, Opel and Vauxhall: looking for testers.
</p>

<p align="center">
  <a href="https://github.com/otabbakha/P.Lumen-PL/releases/latest"><b>Download the latest APK</b></a>
  &nbsp;·&nbsp;
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/otabbakha/P.Lumen-PL">Get it on Obtainium</a>
  &nbsp;·&nbsp;
  <a href="#build-from-source">Build from source</a>
  &nbsp;·&nbsp;
  <a href="LICENSE">GPL-3.0</a>
</p>

<p align="center">
  <a href="https://ko-fi.com/omartabbakha"><img src="images/support.png" width="640" alt="Support P.Lumen on Ko-fi"></a>
</p>

> **Unofficial.** P.Lumen is an independent hobby project. It is not affiliated with, endorsed by or connected to Stellantis or any of its brands. "Stellantis", "Peugeot", "Citroën", "DS", "Opel", "Vauxhall" and the names of their apps are trademarks of their respective owners and are used here only to describe which cars the app works with. Use at your own risk.

## Why P.Lumen

P.Lumen talks directly to the Stellantis Connected Car services from your phone. There is no P.Lumen server in between: your sign-in, tokens and PIN stay on your device. It doesn't need Google Play Services, and maps come from OpenStreetMap. You only send data to the developer when you send a problem report yourself.

The whole app is open source. Everything you need to read, check or build it yourself is in this repository.

## Features

<p align="center">
  <img src="images/buttons.gif" width="480" alt="Animated remote control buttons">
</p>

**Your car at a glance**
- Range, battery and fuel level, matched to your powertrain (EV, PHEV, mild hybrid, combustion)
- Live charging view with power, time to your charge limit and finish time
- Remote control: climate, start and stop charging, wake up, and horn, lights and locks where your car supports them. Functions your car doesn't offer are hidden; you can show them again under *Settings → Account connection → Hidden functions* (see [Remote control](#remote-control) for what is tested)
- Charge limit: you set the level where charging should stop (uses remote control). Stopping at that level has worked once on a real car. That P.Lumen gives charging back to your car's own setting only after the next trip is not yet confirmed on a car.
- Climate schedules and delayed charging with a simple time picker
- Location on an OpenStreetMap map, service reminder, 12 V battery and alerts
- Battery health at the top of the vehicle page, as your car reports it (not every car does). Some cars base it on the battery's internal resistance, so it can differ from the capacity that is left. A tap shows it large, with a very rough comparison with other electric cars of the same age.
- Weather for a place you choose or, if you allow it, at your approximate location, and the outside temperature your car reports
- Your own pictures for parked, charging and driving (*Settings → Vehicle*). While driving, the wheels turn and soft smoke flows over the car.

<p align="center">
  <img src="images/vehicle.jpg" width="260" alt="Vehicle page">
  <img src="images/vehicle-pictures.jpg" width="260" alt="Your own pictures for parked, charging and driving">
</p>

**Your charging cable, on your car**

Mark the charge flap once in the setup assistant with 4 to 8 points. P.Lumen then draws the charging cable right in your car's picture, with a light that pulses green while charging. The cable also shows how you charge: calm and green on AC, fast and red with a thicker cable and a CCS plug at a DC fast charger.

<p align="center">
  <img src="images/setup.png" width="480" alt="Marking the charge flap in the setup assistant">
</p>
<p align="center">
  <img src="images/cable.png" width="480" alt="Charging cable drawn on the car">
</p>

**Statistics**
- Since your last charge or refuel, compared with your own average at a similar outside temperature, or of the last 30 days if there aren't enough such trips
- Monthly and yearly figures for distance, consumption, energy, cost and elevation
- Consumption by outside temperature, in five temperature bands
- Every charge with its energy and cost, grouped by week, plus the charge curve when the app followed it live
- With [evcc](https://evcc.io), for charges at home: energy from the wallbox and energy in the battery shown separately, with the price for the tariff times you charged in
- Charging cycles by week, month and year

<p align="center">
  <img src="images/statistics.jpg" width="260" alt="Statistics">
</p>

**Trips**
- The last 7 days as bars: tap a day to see its trips, consumption and cost. Month cards with a small calendar, a week opens its days, and all trips by year
- Short stops merged into one trip
- Day plan with a large map of a day's trips. With your OK, trips follow the roads instead of straight lines. For this, the start and end of each leg go to the OSRM service of FOSSGIS, each leg only once.
- A trip's destination is where the next trip starts or where the car is parked, otherwise *Unknown*
- On electric cars, if Stellantis sends no consumption for a trip, P.Lumen estimates it from the battery level before and after and marks it with ≈. You can also enter the start and end level yourself. A measured value from Stellantis always replaces the estimate.
- Private, tax and business categories, with filters and export (CSV or PDF) in one sheet

<p align="center">
  <img src="images/trips.jpg" width="260" alt="Trips">
</p>

**Electricity and fuel prices**
- Kilometres or miles (mi, mph, mi/kWh), euros or pounds; with a UK account the setup starts with miles and £
- Fixed price, peak and off-peak tariff, or dynamic price (aWATTar, in euros for Germany and Austria)
- Or connect your [evcc](https://evcc.io) charger to use its live price and charging sessions
- Choose electric, plug-in hybrid or combustion to see only the prices that fit your car, with a separate price for DC fast charging
- AC or DC is detected when your car reports it and can be changed, and you can enter the price of a single charge yourself (leave it empty to let the app set it)
- At a fast charger, P.Lumen asks what a kWh costs there, with your last prices to tap. Turn it off under *Settings → Notifications*.
- Once you set Home under *My places*, your home price and evcc apply only to charges within about 200 m of home. On the road, P.Lumen uses a default AC price (*Settings → Charging and prices → On the road*) or your DC price, and the charge list shows a house or a pin for where you charged.

<p align="center">
  <img src="images/prices.png" width="260" alt="Prices by powertrain">
</p>

**Map and route planner**
- A *Map* tab with a sharp vector map of OpenStreetMap data in its own light and dark colours, your car shown in its own colours (or as an arrow), and nearby chargers with your preferred networks highlighted
- A *3D* button tilts the map: buildings rise from the ground, and your car stands where it was last reported. Turn the map with two fingers, the compass brings it back to north.
- A round button with the number of nearby charging stations opens them as a list
- My places: save Home, Work and your own places under *Settings → Navigation and map*. The round *My places* button on the map lists them, and one tap plans the route.
- Long-press the map to drop a pin, then choose *Route here* or *Save place*. For My places you can also pick a spot on the map or use your car's position.
- Share a place from another app (geo links, or OpenStreetMap, Apple Maps and Google Maps links) to plan a route there. Coordinates pasted into the search work too. For short Google Maps links, P.Lumen asks you every time before it contacts Google, and only reads where the link points to.
- Route planner with fast-charging stops: search a destination, set your arrival reserve and how far to charge at most
- Consumption comes from your own trips at the current outside temperature, once there are enough of them
- See distance, time including charging, battery on arrival, and every stop with its power, charging time and approximate cost. Stops you have charged at leave the list by themselves
- Symbols at fast chargers show what OpenStreetMap knows within 200 m: toilets, food, a café, a shop, seating or a playground
- Pick another station if you like, then hand the route over to your navigation app
- Charger availability and prices are not live, and P.Lumen does not navigate by itself. Routes come from OSRM, chargers from OpenStreetMap and, in Germany, the Netherlands and France, also from official open data, no Google.

<p align="center">
  <img src="images/map.png" width="260" alt="Map with nearby chargers">
  <img src="images/route.png" width="260" alt="Route planner with charging stops">
</p>

**Android Auto**

> **Help test Android Auto (early test):** Android Auto shows P.Lumen only when the app comes from Google Play. A closed test is getting ready there, and anyone can join.
>
> 1. Join the tester group with the Google account you use on your phone: https://groups.google.com/g/plumen-testers
> 2. Once Google has opened the test, the install link will be here.
> 3. Save a backup in P.Lumen before you switch. Google Play should update the version from GitHub without uninstalling it. If it offers no update, please don't uninstall P.Lumen, wait for the next test version instead.
>
> Android Auto has only been tried in one car so far. Please keep the app installed for 14 days and tell us what works and what doesn't.

- Battery level, range and last trip on the car's screen. While you drive, it shows the current trip, and while the car charges, the power and the time it needs
- The route you planned on your phone with its charging stops, one tap opens a stop in your navigation app
- Charging stations from OpenStreetMap (in Germany, the Netherlands and France also from official open data) around the place where your car was parked last, nearest first
- Set it up under *Settings → Android Auto*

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
- Backup and restore (*Settings → Security and data*). *Merge with this phone* fills in values that your existing trips lack.
- Tools under *Settings → Advanced*: match old home charges with evcc, recalculate old estimated trips, clean up double trips. They are shown when they apply, and each shows a preview first.
- English, German, French and Portuguese, with dark and light themes. Portuguese translation by [mclaudiopt](https://github.com/mclaudiopt).
- Built-in update check, plus a *Report a problem* button that opens your own mail app with a ready-made report (no VIN, location or account data). Nothing is sent until you send it yourself, and you can also save the report as a ZIP file.

## Requirements

- Android 8.0 or newer
- A connected car from Peugeot, Citroën, DS, Opel or Vauxhall, and its app account (MyPeugeot, MyCitroën, MyDS, myOpel or myVauxhall)
- For remote control, the 4-digit PIN from that app and access to the phone number on your account for the SMS code

## Install

1. Download the latest `p-lumen-x.y.z.apk` from [Releases](https://github.com/otabbakha/P.Lumen-PL/releases/latest).
2. Open it on your phone. If Android asks, allow installs from your browser or file manager.
3. Follow the setup assistant.

<p align="center">
  <img src="images/setup-assistant.gif" width="300" alt="Setup assistant, step by step">
</p>

After that, P.Lumen checks this page for new versions and offers them to you; you confirm the install (*Settings → Help and about → Updates*).

Prefer to manage your apps in one place? Add P.Lumen to [Obtainium](https://github.com/ImranR98/Obtainium) with [one tap](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/otabbakha/P.Lumen-PL), or paste `https://github.com/otabbakha/P.Lumen-PL` into it.

## Sign in

1. In the setup assistant, choose your brand and country and tap **Open sign-in page**. You can change both later under *Settings → Account connection*.
2. Sign in with your MyPeugeot, MyCitroën, MyDS, myOpel or myVauxhall account on the Stellantis page. Your password goes only to Stellantis.
3. The browser passes the sign-in back to P.Lumen. If your brand's official app is installed it may catch this step. Turn it off for a moment, or copy the address of the error page (it contains `code=…`) and paste it into P.Lumen.

Want to look around first? Choose **Just look around (demo)** to see the app with sample data, without an account.

## Remote control

1. Go to *Settings → Account connection* and tap **Request SMS code**.
2. Enter the SMS code and the PIN of your brand's app, then tap **Activate**.

Stellantis allows only about 6 one-time codes per day. P.Lumen reuses its session, so normal use needs very few codes.

Waking the car and climate have been tested on a Peugeot e-2008. The charge limit stopped charging at 80 % once on that car; keeping it until the next trip is not yet confirmed. The buttons to start and stop charging, horn, lights and locks have not been tested on a car yet. Other models and brands are untested.

## Good to know

- **Battery optimisation.** So that P.Lumen can check the charge and notify you in the background, allow it to ignore battery optimisation (*Settings → Notifications*). The entry shows green when it's allowed and red when it isn't.
- **Remote commands on some networks.** Some VPNs and networks block the connection that remote commands use. Switching between Wi-Fi and mobile data usually helps.
- **Car pictures** are loaded from your own account while the app runs. The app contains no brand logos.
- **Vehicle alerts.** On the e-2008 we tested, Stellantis has not delivered any alerts yet, so don't rely on P.Lumen for warnings. Always follow the messages in your car.
- **Brands.** Peugeot is tested every day. Citroën, DS, Opel and Vauxhall use the same Stellantis service and should work too, but we are still looking for testers. Please tell us how it works with your car. Fiat, Jeep, Alfa Romeo and other brands that use Uconnect run on a different system and are not supported.

## Feedback

Found a bug? Tap *Settings → Help and about → Report a problem* in the app, or open an [issue](https://github.com/otabbakha/P.Lumen-PL/issues). Please include your car model and app version.

## Support the project

If you like P.Lumen, you can buy me a coffee on [Ko-fi](https://ko-fi.com/omartabbakha), or tap *Support the project* at the bottom of Settings in the app. Every coffee helps me keep the app going.

## Beta versions

Every change that is merged into the main branch is tested and published as the rolling [beta](https://github.com/otabbakha/P.Lumen-PL/releases/tag/beta) pre-release. To get betas in the app, choose *Settings → Help and about → Updates → Beta*. Betas install over the last stable version without uninstalling.

## Build from source

You need JDK 17 and the Android SDK with API level 35. Android Studio brings both. Gradle is downloaded by the wrapper.

```
git clone https://github.com/otabbakha/P.Lumen-PL.git
cd P.Lumen-PL
./gradlew assembleDebug
```

The APK ends up in `app/build/outputs/apk/debug/`. To run the unit tests, use `./gradlew testDebugUnitTest`.

A quick tour of the code:

- `app/src/main/java/app/plumen/` – the app, written in Kotlin with Jetpack Compose
- `app/src/main/java/app/plumen/remote/` – remote control, written from scratch based on the protocol description in [docs/remote-protocol.md](docs/remote-protocol.md)
- `tools/strings_src.py` (English and German), `tools/strings_fr.py` (French) and `tools/strings_pt.py` (Portuguese) – all app texts. Edit them there and run `python3 -B tools/strings_src.py` to regenerate the `strings.xml` files.

Official builds are signed in CI with a key that is not part of this repository. A build you make yourself has a different signature, so Android will not install it over the official app. Make a backup first (*Settings → Security and data*), then uninstall the official app.

## Contributing

Bug reports, ideas and pull requests are welcome.

- **Bugs and ideas:** open an [issue](https://github.com/otabbakha/P.Lumen-PL/issues). Your car model, powertrain and app version help a lot.
- **Pull requests:** please keep them small and focused on one thing. Open an issue first for bigger changes, so we can agree on the approach before you spend time on it.
- **Texts:** add or change texts in `tools/strings_src.py`, `tools/strings_fr.py` and `tools/strings_pt.py`, always in all four languages. If you don't speak one of them, say so in the pull request and we will help.
- **Your own work only:** please submit only code you wrote yourself, or code under a licence compatible with the GPL-3.0. Do not add brand logos, car pictures or other material owned by Stellantis.
- **Keep your data private:** never post your VIN, tokens, PIN, SMS codes or full logs with account data in an issue.

By contributing, you agree that your contribution is published under the GPL-3.0, like the rest of the project.

## License

Copyright © 2026 Omar Tabbakha

P.Lumen is free software: you can redistribute it and/or modify it under the terms of the [GNU General Public License version 3](LICENSE) as published by the Free Software Foundation. It is distributed in the hope that it will be useful, but without any warranty, without even the implied warranty of merchantability or fitness for a particular purpose.

In short: you can use, study, share and change P.Lumen. If you share a changed version, you must also share its source code under the GPL-3.0 and keep the copyright notices.

## Third-party software and services

P.Lumen is built on these open-source libraries. Each keeps its own licence.

| Library | Licence |
| --- | --- |
| [Android Jetpack](https://developer.android.com/jetpack) (AndroidX, Jetpack Compose, Room, WorkManager, Glance, Biometric, Security, Car App Library) | Apache 2.0 |
| [Kotlin](https://kotlinlang.org), [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines), [kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization) | Apache 2.0 |
| [OkHttp](https://github.com/square/okhttp) | Apache 2.0 |
| [Coil](https://github.com/coil-kt/coil) | Apache 2.0 |
| [MapLibre Native](https://github.com/maplibre/maplibre-native) | BSD 2-Clause ([NOTICE](app/src/main/assets/NOTICE.txt)) |
| [Haze](https://github.com/chrisbanes/haze) | Apache 2.0 |
| [Eclipse Paho MQTT client](https://github.com/eclipse/paho.mqtt.java) | EPL 2.0 / EDL 1.0 |

The app also uses data from these services:

- **Map data** © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors, available under the Open Database License (ODbL). The map is delivered by [OpenFreeMap](https://openfreemap.org) in the [OpenMapTiles](https://openmaptiles.org) format. Place names come from [Nominatim](https://nominatim.org), the destination search from [Photon](https://photon.komoot.io) by komoot, charging stations from the [Overpass API](https://overpass-api.de), and routes from the [OSRM](https://project-osrm.org) service of [FOSSGIS](https://www.fossgis.de) on routing.openstreetmap.de.
- **Charging stations in the Netherlands** also from the open data of [NDW](https://opendata.ndw.nu) (Nationaal Dataportaal Wegverkeer), published under CC0 1.0. P.Lumen puts them together with those of OpenStreetMap; the resulting files are available under the ODbL.
- **Charging stations in Germany** also from the Ladesäulenregister of [bundesnetzagentur.de](https://www.bundesnetzagentur.de/DE/Fachthemen/ElektrizitaetundGas/E-Mobilitaet/DownloadundKontakt.html), licensed under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). P.Lumen shortens the names of the operators, joins chargers that stand together and puts them together with those of OpenStreetMap; the resulting files are available under the ODbL.
- **Charging stations in France** also from the [national list of charging points](https://www.data.gouv.fr/datasets/685965d0ab901919e14a4a1b) (IRVE) of transport.data.gouv.fr, published under the [Licence Ouverte 2.0](https://www.etalab.gouv.fr/licence-ouverte-open-licence/). P.Lumen shortens the names of the operators, joins points that stand together and puts them together with those of OpenStreetMap; the resulting files are available under the ODbL.
- **Weather and height data** by [Open-Meteo](https://open-meteo.com), licensed under CC BY 4.0. The heights come from the Copernicus DEM GLO-90 (© DLR e.V. 2010-2014 and © Airbus Defence and Space GmbH 2014-2018, provided under COPERNICUS by the European Union and ESA; all rights reserved).
- **Electricity prices** from [aWATTar](https://www.awattar.de), when dynamic pricing is turned on.
- **Brand logos** you choose in the setup assistant come from [Wikimedia Commons](https://commons.wikimedia.org) and stay under their own licence. They are not part of the app.
- **Car pictures** are loaded from the manufacturer's image server for your own car while the app runs. They are not part of the app or this repository.

## Acknowledgements

P.Lumen would not exist without the people who figured out how the Stellantis services work and shared it openly:

- [psa_car_controller](https://github.com/flobz/psa_car_controller) by flobz (GPL-3.0), for the groundwork on the Stellantis API and remote control
- [Stellantis Vehicles for Home Assistant](https://github.com/andreadegiovine/homeassistant-stellantis-vehicles) by andreadegiovine (MIT), whose table of the official apps' public sign-in settings per brand and country P.Lumen uses as data ([tools/data/stellantis_brands.json](tools/data/stellantis_brands.json))
- [evcc](https://evcc.io), whose open API lets P.Lumen show live prices and charging sessions from your charger

P.Lumen contains no code from these projects. The remote control part was written from scratch, based on the description in [docs/remote-protocol.md](docs/remote-protocol.md). The knowledge behind that description comes from the community's work, especially psa_car_controller.

Thanks also to everyone who tests betas and reports bugs.
