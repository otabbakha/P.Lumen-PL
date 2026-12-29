<p align="center">
  <img src="images/logo.png" width="96" alt="P.Lumen-Logo">
</p>

<h1 align="center">P.Lumen</h1>

<p align="center"><a href="README.md">English</a> · <b>Deutsch</b> · <a href="README.fr.md">Français</a></p>

<p align="center">
  <b>Eine quelloffene, inoffizielle App für Peugeot-Fahrzeuge auf Android</b><br>
  Elektro, Plug-in-Hybrid, Mild-Hybrid und Verbrenner.<br>
  Citroën, DS, Opel und Vauxhall: Tester gesucht.
</p>

<p align="center">
  <a href="https://github.com/otabbakha/P.Lumen-PL/releases/latest"><b>Neueste APK herunterladen</b></a>
  &nbsp;·&nbsp;
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/otabbakha/P.Lumen-PL">Über Obtainium installieren</a>
  &nbsp;·&nbsp;
  <a href="#selbst-bauen">Selbst bauen</a>
  &nbsp;·&nbsp;
  <a href="LICENSE">GPL-3.0</a>
</p>

<p align="center">
  <a href="https://ko-fi.com/omartabbakha"><img src="images/support.png" width="640" alt="P.Lumen auf Ko-fi unterstützen"></a>
</p>

> **Inoffiziell.** P.Lumen ist ein unabhängiges Hobbyprojekt. Es ist weder mit Stellantis oder einer seiner Marken verbunden noch von ihnen unterstützt oder beauftragt. „Stellantis“, „Peugeot“, „Citroën“, „DS“, „Opel“, „Vauxhall“ und die Namen ihrer Apps sind Marken ihrer jeweiligen Inhaber und werden hier nur genannt, um zu beschreiben, mit welchen Autos die App funktioniert. Nutzung auf eigene Gefahr.

## Warum P.Lumen

P.Lumen spricht direkt von deinem Handy mit den Connected-Car-Diensten von Stellantis. Dazwischen gibt es keinen P.Lumen-Server: Anmeldung, Tokens und PIN bleiben auf deinem Gerät. Die App braucht keine Google Play Services, und die Karten kommen von OpenStreetMap. Daten bekommt der Entwickler nur, wenn du selbst einen Fehlerbericht schickst.

Die ganze App ist Open Source. Alles, was du zum Lesen, Prüfen oder Selbstbauen brauchst, liegt in diesem Repository.

## Funktionen

<p align="center">
  <img src="images/buttons.gif" width="480" alt="Animierte Knöpfe der Fernsteuerung">
</p>

**Dein Auto auf einen Blick**
- Reichweite, Akku- und Tankstand, passend zu deinem Antrieb (Elektro, Plug-in-Hybrid, Mild-Hybrid, Verbrenner)
- Live-Ladeansicht mit Leistung, Zeit bis zum Ladelimit und voraussichtlichem Ladeende
- Fernsteuerung: Klima, Laden starten und stoppen, Aufwecken, dazu Hupe, Licht und Schlösser, wenn dein Auto sie unterstützt. Funktionen, die dein Auto nicht bietet, werden ausgeblendet; unter *Einstellungen → Kontoverbindung → Ausgeblendete Funktionen* kannst du sie wieder anzeigen (was getestet ist, steht unter [Fernsteuerung](#fernsteuerung))
- Ladelimit: Du stellst ein, bei welchem Stand das Laden enden soll (nutzt die Fernsteuerung). Der Stopp bei diesem Stand hat an einem echten Auto einmal geklappt. Dass P.Lumen das Laden erst nach der nächsten Fahrt wieder an die Einstellung deines Autos zurückgibt, ist am Auto noch nicht bestätigt.
- Klimaprogramme und verzögertes Laden mit einer einfachen Zeitauswahl
- Standort auf einer OpenStreetMap-Karte, Wartungserinnerung, 12-V-Batterie und Warnungen
- Akkuzustand oben auf der Seite „Auto“, so wie dein Auto ihn meldet (nicht jedes Auto tut das). Manche Autos leiten ihn aus dem Innenwiderstand des Akkus ab, deshalb kann er von der verbleibenden Kapazität abweichen. Ein Tippen zeigt ihn groß, mit einem sehr groben Vergleich mit anderen E-Autos gleichen Alters.
- Wetter für einen Ort deiner Wahl und die Außentemperatur, die dein Auto meldet
- Eigene Bilder für Parken, Laden und Fahren (*Einstellungen → Fahrzeug*). Beim Fahren drehen sich die Räder, und weicher Rauch zieht über das Auto.

<p align="center">
  <img src="images/vehicle.jpg" width="260" alt="Fahrzeugseite">
  <img src="images/vehicle-pictures.jpg" width="260" alt="Eigene Bilder für Parken, Laden und Fahren">
</p>

**Dein Ladekabel, an deinem Auto**

Markiere die Ladeklappe einmal im Einrichtungsassistenten mit 4 bis 8 Punkten. Danach zeichnet P.Lumen das Ladekabel direkt in das Bild deines Autos, mit einem Licht, das beim Laden grün pulsiert. Das Kabel zeigt auch, wie du lädst: ruhig und grün an AC, schnell und rot mit dickerem Kabel und CCS-Stecker an einem DC-Schnelllader.

<p align="center">
  <img src="images/setup.png" width="480" alt="Ladeklappe im Einrichtungsassistenten markieren">
</p>
<p align="center">
  <img src="images/cable.png" width="480" alt="Ladekabel am Auto">
</p>

**Statistik**
- Seit der letzten Ladung oder Tankung, im Vergleich zu deinem eigenen Schnitt bei ähnlicher Außentemperatur oder der letzten 30 Tage, wenn es dafür nicht genug Fahrten gibt
- Monats- und Jahreswerte für Strecke, Verbrauch, Energie, Kosten und Höhenmeter
- Verbrauch nach Außentemperatur, in fünf Temperaturstufen
- Jede Ladung mit Energie und Kosten, nach Wochen gruppiert, dazu die Ladekurve, wenn die App die Ladung live verfolgt hat
- Mit [evcc](https://evcc.io), für Ladungen zu Hause: Energie aus der Wallbox und Energie im Akku getrennt, mit dem Preis für die Tarifzeiten, in denen du geladen hast
- Ladezyklen nach Woche, Monat und Jahr

<p align="center">
  <img src="images/statistics.jpg" width="260" alt="Statistik">
</p>

**Fahrten**
- Die letzten 7 Tage als Balken: Tippe auf einen Tag, um seine Fahrten, den Verbrauch und die Kosten zu sehen. Monatskarten mit kleinem Kalender, eine Woche öffnet ihre Tage, und alle Fahrten nach Jahr
- Kurze Stopps werden zu einer Fahrt zusammengefasst
- Tagesplan mit großer Karte der Fahrten eines Tages. Mit deiner Zustimmung folgen die Fahrten den Straßen statt geraden Linien. Dafür gehen Start und Ziel jeder Teilstrecke an den OSRM-Dienst der FOSSGIS, jede Teilstrecke nur einmal.
- Ziel einer Fahrt ist der Start der nächsten Fahrt oder der Parkplatz des Autos, sonst *Unbekannt*
- Liefert Stellantis bei einem Elektroauto keinen Verbrauch für eine Fahrt, schätzt P.Lumen ihn aus dem Akkustand vor und nach der Fahrt und markiert ihn mit ≈. Start- und Endstand kannst du auch selbst eintragen. Ein gemessener Wert von Stellantis ersetzt die Schätzung immer.
- Kategorien Privat, Steuer und Dienst, mit Filtern und Export (CSV oder PDF) in einem Blatt

<p align="center">
  <img src="images/trips.jpg" width="260" alt="Fahrten">
</p>

**Strom- und Kraftstoffpreise**
- Kilometer oder Meilen (mi, mph, mi/kWh), Euro oder Pfund; mit einem britischen Konto beginnt die Einrichtung mit Meilen und £
- Festpreis, HT/NT-Tarif oder dynamischer Preis (aWATTar, in Euro für Deutschland und Österreich)
- Oder verbinde deine [evcc](https://evcc.io)-Wallbox, um ihren Live-Preis und ihre Ladevorgänge zu nutzen
- Wähle Elektro, Plug-in-Hybrid oder Verbrenner, dann siehst du nur die Preise, die zu deinem Auto passen, mit eigenem Preis fürs DC-Schnellladen
- AC oder DC wird erkannt, wenn dein Auto es meldet, und lässt sich ändern, und den Preis einer einzelnen Ladung kannst du selbst eintragen (leer lassen, dann setzt die App ihn)
- Sobald du unter *Meine Orte* Zuhause gesetzt hast, gelten Heimpreis und evcc nur für Ladungen bis etwa 200 m von Zuhause. Unterwegs nimmt P.Lumen einen Standardpreis für AC (*Einstellungen → Laden und Preise → Unterwegs*) oder deinen DC-Preis, und in der Ladungsliste zeigt ein Haus oder ein Pin, wo geladen wurde.

<p align="center">
  <img src="images/prices.png" width="260" alt="Preise je Antrieb">
</p>

**Karte und Routenplaner**
- Ein Reiter *Karte* mit einer scharfen Vektorkarte aus OpenStreetMap-Daten in eigenen Farben für hell und dunkel, deinem Auto in seinen eigenen Farben (oder als Pfeil) und Ladestationen in der Nähe, deine bevorzugten Ladenetze hervorgehoben
- Ein *3D*-Knopf neigt die Karte: Gebäude stehen auf, und dein Auto steht dort, wo es zuletzt gemeldet wurde. Drehe die Karte mit zwei Fingern, der Kompass stellt sie wieder nach Norden.
- Ein runder Knopf mit der Zahl der Ladestationen in der Nähe öffnet sie als Liste
- Meine Orte: Lege Zuhause, Arbeit und eigene Orte unter *Einstellungen → Navigation und Karte* an. Der runde Knopf *Meine Orte* auf der Karte listet sie auf, und ein Tipp plant die Route.
- Halte die Karte gedrückt, um eine Stecknadel zu setzen, und wähle dann *Route hierher* oder *Ort speichern*. Für Meine Orte kannst du auch einen Punkt auf der Karte wählen oder die Autoposition nehmen.
- Teile einen Ort aus einer anderen App (geo-Links oder Links von OpenStreetMap, Apple Maps und Google Maps), um eine Route dorthin zu planen. In die Suche eingefügte Koordinaten funktionieren auch. Bei kurzen Google-Maps-Links fragt P.Lumen jedes Mal nach, bevor es Google kontaktiert, und liest nur aus, wohin der Link führt.
- Routenplaner mit Schnellladestopps: Ziel suchen, Reserve bei Ankunft und maximales Laden einstellen
- Der Verbrauch kommt aus deinen eigenen Fahrten bei der aktuellen Außentemperatur, sobald genug davon da sind
- Du siehst Strecke, Zeit inklusive Laden, Akku bei Ankunft und jeden Stopp mit Leistung, Ladezeit und ungefähren Kosten
- Wähle bei Bedarf eine andere Station und übergib die Route dann an deine Navi-App
- Verfügbarkeit und Preise der Ladestationen sind nicht live, und P.Lumen navigiert nicht selbst. Routen kommen von OSRM, Ladestationen von OpenStreetMap und in Deutschland, den Niederlanden und Frankreich auch aus amtlichen offenen Daten, ohne Google.

<p align="center">
  <img src="images/map.png" width="260" alt="Karte mit Ladestationen in der Nähe">
  <img src="images/route.png" width="260" alt="Routenplaner mit Ladestopps">
</p>

**Android Auto**

> **Android Auto mittesten (früher Test):** Android Auto zeigt P.Lumen nur, wenn die App aus Google Play kommt. Dort wird gerade ein geschlossener Test vorbereitet, bei dem jeder mitmachen kann.
>
> 1. Tritt der Testergruppe mit dem Google-Konto bei, das du auf dem Handy nutzt: https://groups.google.com/g/plumen-testers
> 2. Sobald Google den Test freigegeben hat, steht hier der Link zum Installieren.
> 3. Speichere vor dem Wechsel eine Sicherung in P.Lumen. Google Play sollte die Version von GitHub ohne Deinstallieren aktualisieren. Wird dir kein Update angeboten, deinstalliere P.Lumen bitte nicht, sondern warte auf die nächste Testversion.
>
> Android Auto lief bisher erst in einem Auto. Bitte lass die App 14 Tage installiert und sag uns, was geht und was nicht.

- Akkustand, Reichweite und letzte Fahrt auf dem Display deines Autos. Beim Fahren siehst du die laufende Fahrt, beim Laden die Leistung und die nötige Zeit
- Die Route, die du am Handy geplant hast, mit ihren Ladestopps. Ein Tipp öffnet einen Stopp in deiner Navi-App
- Ladestationen aus OpenStreetMap (in Deutschland, den Niederlanden und Frankreich auch aus amtlichen offenen Daten) rund um den Ort, an dem dein Auto zuletzt geparkt war, die nächste zuerst
- Einrichten unter *Einstellungen → Android Auto*

**Für jeden Tag gemacht**

<p align="center">
  <img src="images/widgets.png" width="420" alt="Widgets auf dem Startbildschirm">
</p>
<p align="center">
  <img src="images/notification.png" width="420" alt="Live-Lade-Benachrichtigung">
  <img src="images/shortcuts.png" width="300" alt="App-Verknüpfungen">
</p>

- Widgets für den Startbildschirm mit Live-Ladeansicht
- Benachrichtigungen bei Ladelimit, niedrigem Akku, Warnungen und Wartung
- App-Verknüpfungen und Kacheln für die Schnelleinstellungen
- App-Sperre mit Fingerabdruck oder Gesichtserkennung
- Sicherung und Wiederherstellung (*Einstellungen → Sicherheit und Daten*). *Mit diesem Handy zusammenführen* ergänzt Werte, die deinen vorhandenen Fahrten fehlen.
- Werkzeuge unter *Einstellungen → Erweitert*: alte Heimladungen mit evcc abgleichen, alte geschätzte Fahrten umrechnen, doppelte Fahrten bereinigen. Sie erscheinen nur, wenn es etwas zu tun gibt, und zeigen vorher eine Vorschau.
- Englisch, Deutsch, Französisch und Portugiesisch, mit dunklem und hellem Design. Portugiesische Übersetzung von [mclaudiopt](https://github.com/mclaudiopt).
- Eingebaute Update-Suche und ein Knopf *Fehler melden*, der deine eigene Mail-App mit einem fertigen Bericht öffnet (ohne FIN, Standort oder Kontodaten). Es geht nichts raus, bevor du selbst sendest, und du kannst den Bericht auch als ZIP-Datei speichern.

## Voraussetzungen

- Android 8.0 oder neuer
- Ein vernetztes Auto von Peugeot, Citroën, DS, Opel oder Vauxhall und ein Konto in der offiziellen App der Marke (MyPeugeot, MyCitroën, MyDS, myOpel oder myVauxhall)
- Für die Fernsteuerung die 4-stellige PIN aus dieser App und Zugriff auf die Handynummer deines Kontos für den SMS-Code

## Installation

1. Lade die neueste `p-lumen-x.y.z.apk` unter [Releases](https://github.com/otabbakha/P.Lumen-PL/releases/latest) herunter.
2. Öffne sie auf deinem Handy. Wenn Android fragt, erlaube die Installation aus deinem Browser oder Dateimanager.
3. Folge dem Einrichtungsassistenten.

<p align="center">
  <img src="images/setup-assistant.gif" width="300" alt="Der Einrichtungsassistent Schritt für Schritt">
</p>

Danach sucht P.Lumen auf dieser Seite selbst nach neuen Versionen und bietet sie dir an; die Installation bestätigst du selbst (*Einstellungen → Hilfe und Info → Updates*).

Du verwaltest deine Apps lieber an einem Ort? Füge P.Lumen mit [einem Tipp](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/otabbakha/P.Lumen-PL) zu [Obtainium](https://github.com/ImranR98/Obtainium) hinzu, oder füge dort `https://github.com/otabbakha/P.Lumen-PL` ein.

## Anmelden

1. Wähle im Einrichtungsassistenten deine Marke und dein Land und tippe auf **Anmeldung öffnen**. Beides kannst du später unter *Einstellungen → Kontoverbindung* ändern.
2. Melde dich auf der Seite von Stellantis mit deinem Konto von MyPeugeot, MyCitroën, MyDS, myOpel oder myVauxhall an. Dein Passwort geht nur an Stellantis.
3. Der Browser gibt die Anmeldung an P.Lumen zurück. Ist die offizielle App deiner Marke installiert, fängt sie diesen Schritt eventuell ab. Deaktiviere sie dann kurz, oder kopiere die Adresse der Fehlerseite (sie enthält `code=…`) und füge sie in P.Lumen ein.

Erst mal umschauen? Wähle **Nur umsehen (Demo)**, um die App ohne Konto mit Beispieldaten zu sehen.

## Fernsteuerung

1. Öffne *Einstellungen → Kontoverbindung* und tippe auf **SMS-Code anfordern**.
2. Gib den SMS-Code und die PIN aus der App deiner Marke ein und tippe auf **Aktivieren**.

Stellantis erlaubt nur etwa 6 Einmalcodes pro Tag. P.Lumen nutzt seine Sitzung weiter, deshalb brauchst du im Alltag nur sehr wenige Codes.

Aufwecken und Klima sind an einem Peugeot e-2008 getestet. Das Ladelimit hat an diesem Auto einmal bei 80 % gestoppt; dass es bis zur nächsten Fahrt hält, ist noch nicht bestätigt. Die Knöpfe zum Starten und Stoppen des Ladens sowie Hupe, Licht und Schlösser sind am Auto noch nicht getestet. Andere Modelle und Marken sind ungetestet.

## Gut zu wissen

- **Akku-Optimierung.** Damit P.Lumen im Hintergrund das Laden prüfen und dich benachrichtigen kann, nimm es von der Akku-Optimierung aus (*Einstellungen → Benachrichtigungen*). Der Eintrag ist grün, wenn das erlaubt ist, sonst rot.
- **Fernsteuerung in manchen Netzen.** Manche VPNs und Netzwerke blockieren die Verbindung, die die Fernsteuerung nutzt. Ein Wechsel zwischen WLAN und mobilen Daten hilft meistens.
- **Autobilder** werden während der Nutzung aus deinem eigenen Konto geladen. Die App enthält keine Markenlogos.
- **Fahrzeugwarnungen.** An dem getesteten e-2008 hat Stellantis bisher keine Warnungen geliefert. Verlass dich bei Warnungen deshalb nicht auf P.Lumen, sondern achte immer auf die Meldungen in deinem Auto.
- **Marken.** Peugeot wird jeden Tag getestet. Citroën, DS, Opel und Vauxhall nutzen denselben Stellantis-Dienst und sollten ebenfalls funktionieren, wir suchen aber noch Tester. Bitte sag uns, wie es mit deinem Auto läuft. Fiat, Jeep, Alfa Romeo und andere Marken mit Uconnect laufen über ein anderes System und werden nicht unterstützt.

## Feedback

Einen Fehler gefunden? Tippe in der App auf *Einstellungen → Hilfe und Info → Fehler melden*, oder eröffne ein [Issue](https://github.com/otabbakha/P.Lumen-PL/issues). Bitte nenne dein Automodell und die App-Version.

## Das Projekt unterstützen

Wenn dir P.Lumen gefällt, kannst du mir auf [Ko-fi](https://ko-fi.com/omartabbakha) einen Kaffee spendieren oder in der App unten in den Einstellungen auf *Projekt unterstützen* tippen. Jeder Kaffee hilft mir, die App weiterzuentwickeln.

## Beta-Versionen

Jede Änderung im Hauptzweig wird getestet und als laufende [Beta](https://github.com/otabbakha/P.Lumen-PL/releases/tag/beta) veröffentlicht. Um Betas in der App zu bekommen, wähle *Einstellungen → Hilfe und Info → Updates → Beta*. Betas installieren sich ohne Deinstallieren über die letzte stabile Version.

## Selbst bauen

Du brauchst JDK 17 und das Android SDK mit API-Level 35. Android Studio bringt beides mit. Gradle lädt der Wrapper selbst herunter.

```
git clone https://github.com/otabbakha/P.Lumen-PL.git
cd P.Lumen-PL
./gradlew assembleDebug
```

Die APK liegt danach in `app/build/outputs/apk/debug/`. Die Unit-Tests startest du mit `./gradlew testDebugUnitTest`.

Ein kurzer Überblick über den Code:

- `app/src/main/java/app/plumen/` – die App, geschrieben in Kotlin mit Jetpack Compose
- `app/src/main/java/app/plumen/remote/` – die Fernsteuerung, von Grund auf neu geschrieben nach der Protokollbeschreibung in [docs/remote-protocol.md](docs/remote-protocol.md)
- `tools/strings_src.py` (Englisch und Deutsch), `tools/strings_fr.py` (Französisch) und `tools/strings_pt.py` (Portugiesisch) – alle App-Texte. Ändere sie dort und führe `python3 -B tools/strings_src.py` aus, um die `strings.xml`-Dateien neu zu erzeugen.

Offizielle Builds werden in der CI mit einem Schlüssel signiert, der nicht in diesem Repository liegt. Ein selbst gebauter Build hat eine andere Signatur, deshalb installiert Android ihn nicht über die offizielle App. Erstelle zuerst eine Sicherung (*Einstellungen → Sicherheit und Daten*) und deinstalliere dann die offizielle App.

## Mitmachen

Fehlermeldungen, Ideen und Pull Requests sind willkommen.

- **Fehler und Ideen:** Eröffne ein [Issue](https://github.com/otabbakha/P.Lumen-PL/issues). Automodell, Antrieb und App-Version helfen sehr.
- **Pull Requests:** Bitte klein halten und auf eine Sache beschränken. Eröffne bei größeren Änderungen zuerst ein Issue, damit wir den Weg absprechen, bevor du Zeit investierst.
- **Texte:** Neue oder geänderte Texte gehören in `tools/strings_src.py`, `tools/strings_fr.py` und `tools/strings_pt.py`, immer in allen vier Sprachen. Wenn du eine davon nicht sprichst, schreib es in den Pull Request, dann helfen wir.
- **Nur eigene Arbeit:** Reiche bitte nur Code ein, den du selbst geschrieben hast oder der unter einer mit der GPL-3.0 vereinbaren Lizenz steht. Füge keine Markenlogos, Autobilder oder anderes Material von Stellantis hinzu.
- **Deine Daten bleiben privat:** Poste nie deine FIN, Tokens, PIN, SMS-Codes oder vollständige Logs mit Kontodaten in einem Issue.

Mit deinem Beitrag stimmst du zu, dass er wie das restliche Projekt unter der GPL-3.0 veröffentlicht wird.

## Lizenz

Copyright © 2026 Omar Tabbakha

P.Lumen ist freie Software: Du kannst sie unter den Bedingungen der [GNU General Public License Version 3](LICENSE), wie von der Free Software Foundation veröffentlicht, weitergeben und verändern. Sie wird in der Hoffnung verbreitet, dass sie nützlich ist, aber ohne jede Gewährleistung, sogar ohne die implizite Gewährleistung der Marktreife oder der Eignung für einen bestimmten Zweck.

Kurz gesagt: Du darfst P.Lumen nutzen, untersuchen, weitergeben und verändern. Wenn du eine veränderte Version weitergibst, musst du auch ihren Quellcode unter der GPL-3.0 weitergeben und die Urheberrechtshinweise beibehalten.

Rechtlich verbindlich ist nur der englische Lizenztext in [LICENSE](LICENSE).

## Software und Dienste von Dritten

P.Lumen baut auf diesen Open-Source-Bibliotheken auf. Jede behält ihre eigene Lizenz.

| Bibliothek | Lizenz |
| --- | --- |
| [Android Jetpack](https://developer.android.com/jetpack) (AndroidX, Jetpack Compose, Room, WorkManager, Glance, Biometric, Security, Car App Library) | Apache 2.0 |
| [Kotlin](https://kotlinlang.org), [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines), [kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization) | Apache 2.0 |
| [OkHttp](https://github.com/square/okhttp) | Apache 2.0 |
| [Coil](https://github.com/coil-kt/coil) | Apache 2.0 |
| [MapLibre Native](https://github.com/maplibre/maplibre-native) | BSD 2-Clause ([NOTICE](app/src/main/assets/NOTICE.txt)) |
| [Haze](https://github.com/chrisbanes/haze) | Apache 2.0 |
| [Eclipse Paho MQTT client](https://github.com/eclipse/paho.mqtt.java) | EPL 2.0 / EDL 1.0 |

Die App nutzt außerdem Daten dieser Dienste:

- **Kartendaten** © [OpenStreetMap](https://www.openstreetmap.org/copyright)-Mitwirkende, verfügbar unter der Open Database License (ODbL). Die Karte liefert [OpenFreeMap](https://openfreemap.org) im Format von [OpenMapTiles](https://openmaptiles.org). Ortsnamen kommen von [Nominatim](https://nominatim.org), die Zielsuche von [Photon](https://photon.komoot.io) von komoot, Ladestationen von der [Overpass API](https://overpass-api.de) und Routen vom [OSRM](https://project-osrm.org)-Dienst der [FOSSGIS](https://www.fossgis.de) auf routing.openstreetmap.de.
- **Ladestationen in den Niederlanden** auch aus den offenen Daten von [NDW](https://opendata.ndw.nu) (Nationaal Dataportaal Wegverkeer), veröffentlicht unter CC0 1.0. P.Lumen führt sie mit denen von OpenStreetMap zusammen; die Dateien daraus stehen unter der ODbL.
- **Ladestationen in Deutschland** auch aus dem Ladesäulenregister von [bundesnetzagentur.de](https://www.bundesnetzagentur.de/DE/Fachthemen/ElektrizitaetundGas/E-Mobilitaet/DownloadundKontakt.html), lizenziert unter [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). P.Lumen kürzt die Namen der Betreiber, fasst Säulen zusammen, die beieinander stehen, und führt sie mit denen von OpenStreetMap zusammen; die Dateien daraus stehen unter der ODbL.
- **Ladestationen in Frankreich** auch aus der [nationalen Liste der Ladepunkte](https://www.data.gouv.fr/datasets/685965d0ab901919e14a4a1b) (IRVE) von transport.data.gouv.fr, veröffentlicht unter der [Licence Ouverte 2.0](https://www.etalab.gouv.fr/licence-ouverte-open-licence/). P.Lumen kürzt die Namen der Betreiber, fasst Ladepunkte zusammen, die beieinander stehen, und führt sie mit denen von OpenStreetMap zusammen; die Dateien daraus stehen unter der ODbL.
- **Wetter- und Höhendaten** von [Open-Meteo](https://open-meteo.com), lizenziert unter CC BY 4.0. Die Höhen stammen aus dem Copernicus DEM GLO-90 (© DLR e.V. 2010-2014 and © Airbus Defence and Space GmbH 2014-2018, provided under COPERNICUS by the European Union and ESA; all rights reserved).
- **Strompreise** von [aWATTar](https://www.awattar.de), wenn der dynamische Preis eingeschaltet ist.
- **Markenlogos**, die du im Einrichtungsassistenten auswählst, kommen von [Wikimedia Commons](https://commons.wikimedia.org) und stehen unter ihrer eigenen Lizenz. Sie sind nicht Teil der App.
- **Autobilder** werden während der Nutzung vom Bildserver des Herstellers für dein eigenes Auto geladen. Sie sind weder Teil der App noch dieses Repositorys.

## Danksagungen

P.Lumen gäbe es nicht ohne die Menschen, die herausgefunden haben, wie die Dienste von Stellantis funktionieren, und ihr Wissen offen geteilt haben:

- [psa_car_controller](https://github.com/flobz/psa_car_controller) von flobz (GPL-3.0), für die Grundlagenarbeit an der Stellantis-API und der Fernsteuerung
- [Stellantis Vehicles for Home Assistant](https://github.com/andreadegiovine/homeassistant-stellantis-vehicles) von andreadegiovine (MIT), dessen Tabelle der öffentlichen Anmeldeeinstellungen der offiziellen Apps je Marke und Land P.Lumen als Daten nutzt ([tools/data/stellantis_brands.json](tools/data/stellantis_brands.json))
- [evcc](https://evcc.io), dessen offene API es P.Lumen ermöglicht, Live-Preise und Ladevorgänge deiner Wallbox anzuzeigen

P.Lumen enthält keinen Code aus diesen Projekten. Die Fernsteuerung wurde von Grund auf neu geschrieben, auf Basis der Beschreibung in [docs/remote-protocol.md](docs/remote-protocol.md). Das Wissen hinter dieser Beschreibung stammt aus der Arbeit der Community, vor allem von psa_car_controller.

Danke auch an alle, die Betas testen und Fehler melden.
