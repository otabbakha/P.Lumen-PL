# P.Lumen: Privacy Policy

P.Lumen is an unofficial Android app for Stellantis electric cars. This is the privacy policy that the app shows under Settings › Help and about › Terms of Use and Privacy Policy.

In short: P.Lumen has no server of its own and no ads, tracking or analytics. Your data stays on your phone. The app talks directly to the services listed below, and only when needed.

What stays on your phone: sign-in tokens, remote control PIN and one-time codes (in encrypted storage); vehicle status, trips (those you add from a file with the addresses in it), charges, categories, prices and settings; the places you saved under My places; your service log, with the workshop, cost and notes you enter; the last route you planned, for one day and not in backups; your last five destinations in the route planner, until you remove them and not in backups; pictures and the logo you chose, and crash reports. Signing out in Settings removes your sign-in and the remote control set-up. To delete everything, uninstall the app or clear its storage in Android settings.

- Also only on your phone, for finding problems: the raw answers from Stellantis for 7 days, and an app log, crash reports and the battery readings of your car for 14 days. The raw answers, app log and crash reports are not part of backups. When you copy or share them, the VIN, account and location are removed; you can choose to keep the location in the app log.

Services the app contacts:

- Stellantis (sign-in, vehicle data, remote control): your sign-in, your car's VIN and the vehicle requests needed for these functions.
- OpenFreeMap on tiles.openfreemap.org (all maps in the app): the map area shown and your IP address. The service runs on servers in Germany and Finland and is delivered through Cloudflare; by its own account it keeps no IP addresses, except in error logs for up to 7 days and, after a security incident, for up to 30 days. Map parts already loaded are kept on your phone, up to 50 MB.
- Nominatim, OpenStreetMap (place names): the start and end positions of your trips (also when you export them with addresses), your car's position when you save it as one of your places, and the points you choose on a map. Each position is looked up only once and then kept on your phone. Only when you picked "My location" for the weather and allowed it, also the approximate location of your phone, rounded to about 1 km, to show the name of the town. This position and name are not stored.
- Photon by komoot, OpenStreetMap search (only when you search a destination on the map): the text you type and the rough area around your car, to show nearby places first.
- OSRM route service of FOSSGIS on routing.openstreetmap.de (when you plan a route, and only after you turned on "Show roads" in the day plan of your trips and to check the end of your last trip): the start and destination positions, and your IP address. For a route with charging stops also the positions of up to 20 charging stations near it at a time, and of points on the road about 20 km before and after them, to learn the real detour. With "Show roads" each leg is asked only once and its route is then kept on your phone. FOSSGIS records requests in its server log.
- Overpass API, OpenStreetMap data, on overpass.private.coffee or, when it is busy, overpass-api.de (charging stations, only in countries without a file on GitHub or when it cannot be loaded): your car's position for chargers nearby, or the planned route as points about every 3 km for chargers along it.
- Google: only when you confirm opening a shared short link (maps.app.goo.gl): the link and your IP address.
- The navigation app you chose in Settings (only when you open a place or a route in it): the place, or with OsmAnd and Google Maps your charging stops and the destination. P.Lumen asks each time before stops go to Google Maps. What the app does with them is up to that app.
- Peugeot image server: the picture request for your car's model and colour.
- Open-Meteo (weather, only when turned on): the place you search for, and the position of the place you chose. Only when you picked "My location" and allowed it, also the approximate location of your phone, read while the vehicle page is open and never stored. Both positions are rounded to about 1 km.
- Open-Meteo in the route planner (only when you turned on "Include height and weather"): for each route you plan, up to 100 points along it, rounded to about 100 m, for the height, and up to 20 points, rounded to about 1 km, for the forecast, and your IP address. Points within 1 km of the start and destination are left out. By its own account Open-Meteo may keep them in log files for up to 90 days.
- aWATTar (only with dynamic pricing): no personal data, only the price request.
- GitHub, on raw.githubusercontent.com (charging stations, made from OpenStreetMap data, in the Netherlands also from open data of NDW, in Germany also from bundesnetzagentur.de, CC BY 4.0, in France also from transport.data.gouv.fr, Licence Ouverte 2.0): which countries your car is in or your planned route goes through, by the files that are downloaded, and your IP address; not your car's position. The stations are kept on your phone. P.Lumen checks the list of files at most once a day, and also after an update of the app or after you deleted stations, and renews the stations when there is a newer file.
- GitHub (update checks, turned off with the switch under Help and about): the version from GitHub asks the public download page, and at most once a day raw.githubusercontent.com for the version that the test in Google Play has. The one from Google Play loads a small file with the newest version numbers from raw.githubusercontent.com, at most once a day, and installs nothing itself. Both see your IP address. When you open all changes of a new version, its pictures come from raw.githubusercontent.com, which sees your IP address and which pictures are loaded.
- evcc (only when you entered its address): your own evcc at home, which P.Lumen only reads from. This connection stays in your home network when evcc runs there, and is encrypted only when the address starts with https.
- Wikimedia Commons (only when you search a logo): the brand name.
- Ko-fi (only in the version from GitHub, and only when you tap Support): opens Ko-fi in your browser.

Every request also reveals your device's IP address to that service, as with any internet connection. Each service handles data under its own privacy policy.

Security. All connections to these services are encrypted (HTTPS or TLS). The only exception is evcc when you enter an address without https.

Backups and problem reports. A backup file is created only when you choose to or turned on the weekly backup, and saved where you choose, or in the folder Download/P.Lumen of your phone. It never contains your sign-in, PIN or tokens. A problem report opens your own email app, addressed to the developer; nothing is sent until you tap Send there. You can also save it as a ZIP file where you choose. It contains what you wrote and, unless you leave it out, the app version, phone and car model, technical values of your car, and its battery readings and the app log of the last 14 days, but no VIN, location or account data. The developer then also sees your email address, and uses it and the report only to look into the problem and to answer you. The app takes no part in Android's own backup, so nothing is copied to your Google account.

App lock. The app lock uses Android's own fingerprint, face or PIN unlock. P.Lumen never sees or stores your biometric data.

Your rights. The developer receives no data from the app, except the problem reports you send. In the version from Google Play, Google also shows the developer crash reports and statistics from phones whose owners share usage and diagnostics data with Google. The app itself does not send them. Write to the address below to have a report and your email address deleted. For data held by Stellantis or the services above, contact them directly.

Contact. Omar Tabbakha, p-lumen.debrief452@passinbox.com.
