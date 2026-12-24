Everything that changed since 0.3.6. Installs over your current version without uninstalling.

## After the update

• No new setup and no new sign-in. Your trips, charges and prices stay. To be safe, save a backup before you update.

• A short notice explains the updated privacy policy: charging stations can now come as one file per country from GitHub, which sees the country and your IP address, not where your car is. The app log, crash reports and battery readings for problem reports now stay on your phone for 14 days instead of 7.

• Kilometres and euros stay as they are. To switch to miles or pounds, go to Settings → Units and prices.

## Highlights

• Car pictures load again for new users. The picture server often refuses at first, and P.Lumen now simply asks again.

• Battery health at the top of the vehicle page, if your car reports it.

• Miles and pounds.

## New

• Battery health: a small battery at the top right shows the value your car reports. Some cars base it on the battery's internal resistance, so it can differ from the capacity that is left. Tap it for a popup with a short animation and sound, and a very rough comparison with other electric cars of the same age. Not every car reports this value; without it, the top stays empty.

<img width="260" alt="Battery health popup" src="https://github.com/user-attachments/assets/14d268ec-b2e4-438d-b357-9dff88d6514c" />

• Settings → Units and prices: kilometres or miles, euros or pounds. Distances and consumption are converted for display. For prices only the currency symbol changes, so enter your prices in pounds yourself. A new setup with a UK account starts with miles and pounds. The dynamic price (aWATTar) stays in euros for Germany and Austria only.

<p><img src="https://raw.githubusercontent.com/otabbakha/P.Lumen-PL/main/images/v0.3.7-units-prices.jpg" width="260" alt="Units and prices"></p>

• Report a problem now sends a ZIP with the last 14 days, by email or saved to your phone. "Copy summary" copies only the short part.

<p><img src="https://raw.githubusercontent.com/otabbakha/P.Lumen-PL/main/images/v0.3.7-report-problem.jpg" width="260" alt="Report a problem"></p>

## Improved

• Car pictures: views that look nearly the same are shown once, and pictures from inside the car have their own group.

<p><img src="https://raw.githubusercontent.com/otabbakha/P.Lumen-PL/main/images/v0.3.7-vehicle-pictures.jpg" width="260" alt="Settings, Vehicle: pictures for parked, charging and driving"></p>

• Header of the vehicle page: logo on the left, battery health on the right, weather below.

<p><img src="https://raw.githubusercontent.com/otabbakha/P.Lumen-PL/main/images/v0.3.7-vehicle.jpg" width="260" alt="Vehicle page with the new header"></p>

• All texts reviewed in English, German and French. English prices now say Peak and Off-peak. Long titles wrap instead of being cut with a large system font.

• Weather: the note and the privacy policy now say correctly that only the place you search for or choose goes to Open-Meteo, not your car's position.

## Remote control and known issues

• Remote control: waking the car and climate have been tested on a Peugeot e-2008. The charge limit stopped at 80 % once on that car; keeping it until the next trip is not yet confirmed. The buttons to start and stop charging, horn, lights and locks have not been tested on a car yet. If your car doesn't offer horn, lights or locks, P.Lumen hides them; you can show them again under Settings → Account connection → Hidden functions.

• Charging stations come from OpenStreetMap, which is not complete everywhere, for example for fast chargers in the Netherlands.

• Combustion cars still show L/100 km, also with miles.

