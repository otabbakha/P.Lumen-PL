<p align="center">
  <img src="images/logo.png" width="96" alt="Logo P.Lumen">
</p>

<h1 align="center">P.Lumen</h1>

<p align="center"><a href="README.md">English</a> · <a href="README.de.md">Deutsch</a> · <b>Français</b></p>

<p align="center">
  <b>Une appli Android open source et non officielle pour les voitures Peugeot</b><br>
  Électrique, hybride rechargeable, hybride léger et thermique.<br>
  Citroën, DS, Opel et Vauxhall : testeurs recherchés.
</p>

<p align="center">
  <a href="https://github.com/otabbakha/P.Lumen-PL/releases/latest"><b>Télécharger le dernier APK</b></a>
  &nbsp;·&nbsp;
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/otabbakha/P.Lumen-PL">Installer avec Obtainium</a>
  &nbsp;·&nbsp;
  <a href="#compiler-soi-même">Compiler soi-même</a>
  &nbsp;·&nbsp;
  <a href="LICENSE">GPL-3.0</a>
</p>

<p align="center">
  <a href="https://ko-fi.com/omartabbakha"><img src="images/support.png" width="640" alt="Soutenir P.Lumen sur Ko-fi"></a>
</p>

> **Non officielle.** P.Lumen est un projet personnel indépendant. Il n'est pas affilié à Stellantis ni à aucune de ses marques, et n'est pas approuvé par elles. « Stellantis », « Peugeot », « Citroën », « DS », « Opel », « Vauxhall » et les noms de leurs applis sont des marques de leurs propriétaires respectifs et ne sont citées ici que pour indiquer avec quelles voitures l'appli fonctionne. Utilisation à vos propres risques.

## Pourquoi P.Lumen

P.Lumen communique directement depuis votre téléphone avec les services connectés de Stellantis. Il n'y a aucun serveur P.Lumen entre les deux : vos identifiants, vos jetons et votre code PIN restent sur votre appareil. L'appli n'a pas besoin des services Google Play, et les cartes viennent d'OpenStreetMap. Le développeur ne reçoit des données que si vous lui envoyez vous-même un rapport de problème.

Toute l'appli est open source. Tout ce qu'il faut pour lire le code, le vérifier ou compiler l'appli vous-même se trouve dans ce dépôt.

## Fonctionnalités

<p align="center">
  <img src="images/buttons.gif" width="480" alt="Boutons animés du contrôle à distance">
</p>

**Votre voiture en un coup d'œil**
- Autonomie, niveau de batterie et de carburant, adaptés à votre motorisation (électrique, hybride rechargeable, hybride léger, thermique)
- Suivi de la recharge en direct, avec la puissance, le temps restant jusqu'à votre limite de charge et l'heure de fin
- Contrôle à distance : clim, démarrage et arrêt de la recharge, réveil du véhicule, ainsi que klaxon, feux et verrouillage si votre voiture les prend en charge. Les fonctions que votre voiture ne propose pas sont masquées ; vous pouvez les réafficher dans *Réglages → Connexion au compte → Fonctions masquées* (ce qui est testé : voir [Contrôle à distance](#contrôle-à-distance))
- Limite de charge : vous choisissez le niveau où la recharge doit s'arrêter (utilise le contrôle à distance). L'arrêt à ce niveau a fonctionné une fois sur une vraie voiture. Le fait que P.Lumen ne rende la main au réglage de votre voiture qu'après le trajet suivant n'est pas encore confirmé sur une voiture.
- Programmes de climatisation et recharge différée, avec un sélecteur d'heure simple
- Position sur une carte OpenStreetMap, rappel d'entretien, batterie 12 V et alertes
- État de la batterie en haut de la page Véhicule, tel que votre voiture le transmet (toutes ne le font pas). Certaines voitures le déduisent de la résistance interne de la batterie, il peut donc différer de la capacité restante. Un appui l'affiche en grand, avec une comparaison très approximative avec d'autres voitures électriques du même âge.
- Météo d'un lieu de votre choix et température extérieure transmise par votre voiture
- Vos propres images pour le stationnement, la recharge et la conduite (*Réglages → Véhicule*). En conduite, les roues tournent et une fumée légère glisse sur la voiture.

<p align="center">
  <img src="images/vehicle.jpg" width="260" alt="Page Véhicule">
  <img src="images/vehicle-pictures.jpg" width="260" alt="Vos propres images pour le stationnement, la recharge et la conduite">
</p>

**Votre câble de recharge, sur votre voiture**

Marquez une seule fois la trappe de recharge dans l'assistant de configuration, avec 4 à 8 points. P.Lumen dessine ensuite le câble de recharge directement sur la photo de votre voiture, avec un voyant qui pulse en vert pendant la recharge. Le câble montre aussi comment vous rechargez : calme et vert en AC, rapide et rouge avec un câble plus épais et une prise CCS sur une borne rapide DC.

<p align="center">
  <img src="images/setup.png" width="480" alt="Marquer la trappe de recharge dans l'assistant de configuration">
</p>
<p align="center">
  <img src="images/cable.png" width="480" alt="Câble de recharge dessiné sur la voiture">
</p>

**Statistiques**
- Depuis la dernière recharge ou le dernier plein, comparé à votre propre moyenne à une température extérieure proche, ou à celle des 30 derniers jours s'il n'y a pas assez de trajets comparables
- Chiffres mensuels et annuels : distance, consommation, énergie, coût et dénivelé
- Consommation selon la température extérieure, en cinq paliers de température
- Chaque recharge avec son énergie et son coût, regroupée par semaine, plus la courbe de charge quand l'appli l'a suivie en direct
- Avec [evcc](https://evcc.io), pour les recharges à domicile : l'énergie fournie par la borne et l'énergie entrée dans la batterie affichées séparément, avec le prix des plages tarifaires où vous avez rechargé
- Cycles de charge par semaine, mois et année

<p align="center">
  <img src="images/statistics.jpg" width="260" alt="Statistiques">
</p>

**Trajets**
- Les 7 derniers jours en barres : touchez un jour pour voir ses trajets, sa consommation et son coût. Des cartes par mois avec un petit calendrier, une semaine s'ouvre sur ses jours, et tous les trajets par année
- Les arrêts courts sont fusionnés en un seul trajet
- Planning du jour avec une grande carte des trajets de la journée. Avec votre accord, les trajets suivent les routes au lieu de lignes droites. Pour cela, le départ et l'arrivée de chaque tronçon sont envoyés au service OSRM de la FOSSGIS, une seule fois par tronçon.
- L'arrivée d'un trajet est le départ du trajet suivant ou l'endroit où la voiture est garée, sinon *Inconnu*
- Sur une voiture électrique, si Stellantis n'envoie pas de consommation pour un trajet, P.Lumen l'estime à partir du niveau de batterie avant et après le trajet et la marque d'un ≈. Vous pouvez aussi saisir vous-même le niveau de départ et d'arrivée. Une valeur mesurée par Stellantis remplace toujours l'estimation.
- Catégories Privé, Fiscal et Professionnel, avec filtres et export (CSV ou PDF) dans une seule feuille

<p align="center">
  <img src="images/trips.jpg" width="260" alt="Trajets">
</p>

**Prix de l'électricité et du carburant**
- Kilomètres ou miles (mi, mph, mi/kWh), euros ou livres ; avec un compte britannique, la configuration commence en miles et en £
- Prix fixe, tarif heures pleines/heures creuses ou prix dynamique (aWATTar, en euros pour l'Allemagne et l'Autriche)
- Ou connectez votre borne [evcc](https://evcc.io) pour utiliser son prix en direct et ses sessions de recharge
- Choisissez électrique, hybride rechargeable ou thermique pour ne voir que les prix qui correspondent à votre voiture, avec un prix à part pour la recharge rapide DC
- L'AC ou le DC est détecté quand votre voiture l'indique et peut être modifié, et vous pouvez saisir vous-même le prix d'une recharge (laissez le champ vide pour que l'appli le fixe)
- Une fois le Domicile défini dans *Mes lieux*, votre prix à domicile et evcc ne s'appliquent qu'aux recharges à environ 200 m de chez vous. En déplacement, P.Lumen utilise un prix AC par défaut (*Réglages → Recharge et prix → En déplacement*) ou votre prix DC, et la liste des recharges indique par une maison ou une épingle où vous avez rechargé.

<p align="center">
  <img src="images/prices.png" width="260" alt="Prix selon la motorisation">
</p>

**Carte et planificateur d'itinéraire**
- Un onglet *Carte* avec une carte vectorielle nette, basée sur les données OpenStreetMap, aux couleurs propres pour les thèmes clair et sombre, votre voiture dans ses propres couleurs (ou sous forme de flèche), et les bornes à proximité, vos réseaux préférés mis en avant
- Un bouton *3D* incline la carte : les bâtiments apparaissent en volume, et votre voiture se trouve là où elle a été signalée pour la dernière fois. Tournez la carte avec deux doigts, la boussole la remet au nord.
- Un bouton rond indiquant le nombre de bornes à proximité les ouvre sous forme de liste
- Mes lieux : enregistrez Domicile, Travail et vos propres lieux dans *Réglages → Navigation et carte*. Le bouton rond *Mes lieux* sur la carte les affiche en liste, et un appui lance le calcul de l'itinéraire.
- Appui long sur la carte pour poser une épingle, puis choisissez *Itinéraire vers ce point* ou *Enregistrer le lieu*. Pour Mes lieux, vous pouvez aussi choisir un point sur la carte ou utiliser la position de la voiture.
- Partagez un lieu depuis une autre appli (liens geo, ou liens OpenStreetMap, Apple Plans et Google Maps) pour planifier un itinéraire vers ce lieu. Les coordonnées collées dans la recherche fonctionnent aussi. Pour les liens courts Google Maps, P.Lumen vous demande à chaque fois avant de contacter Google, et ne lit que l'adresse vers laquelle pointe le lien.
- Planificateur d'itinéraire avec arrêts de recharge rapide : cherchez une destination, réglez la réserve à l'arrivée et le niveau de charge maximal
- La consommation est calculée à partir de vos propres trajets, à la température extérieure actuelle, dès qu'il y en a assez
- Vous voyez la distance, la durée recharge comprise, la batterie à l'arrivée et chaque arrêt avec sa puissance, son temps de charge et son coût approximatif
- Choisissez une autre borne si vous le souhaitez, puis transmettez l'itinéraire à votre appli de navigation
- La disponibilité et les prix des bornes ne sont pas en direct, et P.Lumen ne fait pas de navigation guidée. Les itinéraires viennent d'OSRM, les bornes d'OpenStreetMap et, en Allemagne, aux Pays-Bas et en France, aussi de données ouvertes officielles, sans Google.

<p align="center">
  <img src="images/map.png" width="260" alt="Carte avec les bornes à proximité">
  <img src="images/route.png" width="260" alt="Planificateur d'itinéraire avec arrêts de recharge">
</p>

**Android Auto**

> **Tester Android Auto (test précoce) :** Android Auto n'affiche P.Lumen que si l'appli vient de Google Play. Un test fermé s'y prépare, et tout le monde peut y participer.
>
> 1. Rejoignez le groupe de testeurs avec le compte Google de votre téléphone : https://groups.google.com/g/plumen-testers
> 2. Dès que Google aura ouvert le test, le lien d'installation sera ici.
> 3. Avant de changer, faites une sauvegarde dans P.Lumen. Google Play devrait mettre à jour la version de GitHub sans la désinstaller. Si aucune mise à jour ne vous est proposée, ne désinstallez pas P.Lumen, attendez plutôt la prochaine version de test.
>
> Android Auto n'a encore été essayé que dans une seule voiture. Gardez l'appli installée 14 jours et dites-nous ce qui marche et ce qui ne marche pas.

- Niveau de batterie, autonomie et dernier trajet sur l'écran de votre voiture. En conduite, le trajet en cours ; pendant la recharge, la puissance et le temps nécessaire
- L'itinéraire préparé sur votre téléphone avec ses arrêts de recharge ; un appui ouvre un arrêt dans votre appli de navigation
- Bornes de recharge d'OpenStreetMap (en Allemagne, aux Pays-Bas et en France, aussi de données ouvertes officielles) autour du dernier endroit où votre voiture était garée, la plus proche en premier
- À configurer dans *Réglages → Android Auto*

**Pensée pour le quotidien**

<p align="center">
  <img src="images/widgets.png" width="420" alt="Widgets sur l'écran d'accueil">
</p>
<p align="center">
  <img src="images/notification.png" width="420" alt="Notification de recharge en direct">
  <img src="images/shortcuts.png" width="300" alt="Raccourcis de l'appli">
</p>

- Widgets pour l'écran d'accueil, avec suivi de la recharge en direct
- Notifications pour la limite de charge, la batterie faible, les alertes et l'entretien
- Raccourcis de l'appli et tuiles des réglages rapides
- Verrouillage de l'appli par empreinte digitale ou reconnaissance faciale
- Sauvegarde et restauration (*Réglages → Sécurité et données*). *Fusionner avec ce téléphone* complète les valeurs qui manquent à vos trajets existants.
- Outils dans *Réglages → Avancé* : rapprocher les anciennes recharges avec evcc, recalculer les anciens trajets estimés, nettoyer les trajets en double. Ils n'apparaissent que lorsqu'ils sont utiles, et chacun affiche d'abord un aperçu.
- Anglais, allemand, français et portugais, avec thème sombre et clair. Traduction portugaise par [mclaudiopt](https://github.com/mclaudiopt).
- Recherche de mises à jour intégrée, et un bouton *Signaler un problème* qui ouvre votre propre appli de messagerie avec un rapport tout prêt (sans VIN, position ni données de compte). Rien n'est envoyé avant que vous l'envoyiez vous-même, et vous pouvez aussi enregistrer le rapport dans un fichier ZIP.

## Configuration requise

- Android 8.0 ou plus récent
- Une voiture connectée Peugeot, Citroën, DS, Opel ou Vauxhall, et un compte dans l'appli officielle de la marque (MyPeugeot, MyCitroën, MyDS, myOpel ou myVauxhall)
- Pour le contrôle à distance : le code PIN à 4 chiffres de cette appli et l'accès au numéro de téléphone de votre compte pour recevoir le code SMS

## Installation

1. Téléchargez le dernier `p-lumen-x.y.z.apk` depuis les [Releases](https://github.com/otabbakha/P.Lumen-PL/releases/latest).
2. Ouvrez-le sur votre téléphone. Si Android le demande, autorisez l'installation depuis votre navigateur ou votre gestionnaire de fichiers.
3. Suivez l'assistant de configuration.

<p align="center">
  <img src="images/setup-assistant.gif" width="300" alt="L'assistant de configuration, étape par étape">
</p>

Ensuite, l'appli vérifie elle-même cette page et vous propose les nouvelles versions ; c'est vous qui confirmez l'installation (*Réglages → Aide et infos → Mises à jour*).

Vous préférez gérer vos applis au même endroit ? Ajoutez P.Lumen à [Obtainium](https://github.com/ImranR98/Obtainium) [en un geste](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/otabbakha/P.Lumen-PL), ou collez-y `https://github.com/otabbakha/P.Lumen-PL`.

## Connexion

1. Dans l'assistant de configuration, choisissez votre marque et votre pays, puis appuyez sur **Ouvrir la page de connexion**. Vous pourrez changer les deux plus tard dans *Réglages → Connexion au compte*.
2. Connectez-vous avec votre compte MyPeugeot, MyCitroën, MyDS, myOpel ou myVauxhall sur la page de Stellantis. Votre mot de passe n'est transmis qu'à Stellantis.
3. Le navigateur renvoie la connexion à P.Lumen. Si l'appli officielle de votre marque est installée, elle peut intercepter cette étape. Désactivez-la un instant, ou copiez l'adresse de la page d'erreur (elle contient `code=…`) et collez-la dans P.Lumen.

Envie de jeter un œil d'abord ? Choisissez **Juste jeter un œil (démo)** pour découvrir l'appli avec des données d'exemple, sans compte.

## Contrôle à distance

1. Ouvrez *Réglages → Connexion au compte* et appuyez sur **Demander un code SMS**.
2. Saisissez le code SMS et le code PIN de l'appli de votre marque, puis appuyez sur **Activer**.

Stellantis n'autorise qu'environ 6 codes à usage unique par jour. P.Lumen réutilise sa session, donc un usage normal ne demande que très peu de codes.

Le réveil et la clim ont été testés sur une Peugeot e-2008. La limite de charge a arrêté la recharge à 80 % une fois sur cette voiture ; son maintien jusqu'au trajet suivant n'est pas encore confirmé. Les boutons de démarrage et d'arrêt de la recharge, le klaxon, les feux et le verrouillage n'ont pas encore été testés sur une voiture. Les autres modèles et marques ne sont pas testés.

## Bon à savoir

- **Optimisation de la batterie.** Pour que P.Lumen puisse vérifier la recharge et vous avertir en arrière-plan, autorisez-la à ignorer l'optimisation de la batterie (*Réglages → Notifications*). L'entrée s'affiche en vert quand c'est autorisé, sinon en rouge.
- **Contrôle à distance sur certains réseaux.** Certains VPN et réseaux bloquent la connexion utilisée par les commandes à distance. Passer du Wi-Fi aux données mobiles (ou l'inverse) aide en général.
- **Les photos de la voiture** sont chargées depuis votre propre compte pendant l'utilisation. L'appli ne contient aucun logo de marque.
- **Alertes du véhicule.** Sur la e-2008 testée, Stellantis n'a encore transmis aucune alerte. Ne comptez donc pas sur P.Lumen pour les avertissements et suivez toujours les messages de votre voiture.
- **Marques.** Peugeot est testé tous les jours. Citroën, DS, Opel et Vauxhall utilisent le même service Stellantis et devraient aussi fonctionner, mais nous cherchons encore des testeurs. Dites-nous comment ça se passe avec votre voiture. Fiat, Jeep, Alfa Romeo et les autres marques qui utilisent Uconnect reposent sur un autre système et ne sont pas prises en charge.

## Retours

Vous avez trouvé un bug ? Appuyez sur *Réglages → Aide et infos → Signaler un problème* dans l'appli, ou ouvrez une [issue](https://github.com/otabbakha/P.Lumen-PL/issues). Indiquez si possible le modèle de votre voiture et la version de l'appli.

## Soutenir le projet

Si P.Lumen vous plaît, vous pouvez m'offrir un café sur [Ko-fi](https://ko-fi.com/omartabbakha), ou appuyer sur *Soutenir le projet* en bas des Réglages dans l'appli. Chaque café m'aide à faire vivre l'appli.

## Versions bêta

Chaque modification intégrée à la branche principale est testée puis publiée dans la [bêta](https://github.com/otabbakha/P.Lumen-PL/releases/tag/beta) continue. Pour recevoir les bêtas dans l'appli, choisissez *Réglages → Aide et infos → Mises à jour → Bêta*. Les bêtas s'installent par-dessus la dernière version stable, sans désinstallation.

## Compiler soi-même

Il vous faut le JDK 17 et le SDK Android avec le niveau d'API 35. Android Studio fournit les deux. Gradle est téléchargé automatiquement par le wrapper.

```
git clone https://github.com/otabbakha/P.Lumen-PL.git
cd P.Lumen-PL
./gradlew assembleDebug
```

L'APK se trouve ensuite dans `app/build/outputs/apk/debug/`. Pour lancer les tests unitaires : `./gradlew testDebugUnitTest`.

Petit tour du code :

- `app/src/main/java/app/plumen/` – l'appli, écrite en Kotlin avec Jetpack Compose
- `app/src/main/java/app/plumen/remote/` – le contrôle à distance, écrit de zéro à partir de la description du protocole dans [docs/remote-protocol.md](docs/remote-protocol.md)
- `tools/strings_src.py` (anglais et allemand), `tools/strings_fr.py` (français) et `tools/strings_pt.py` (portugais) – tous les textes de l'appli. Modifiez-les là, puis lancez `python3 -B tools/strings_src.py` pour régénérer les fichiers `strings.xml`.

Les versions officielles sont signées dans la CI avec une clé qui ne fait pas partie de ce dépôt. Une version que vous compilez vous-même a une autre signature, et Android refusera de l'installer par-dessus l'appli officielle. Faites d'abord une sauvegarde (*Réglages → Sécurité et données*), puis désinstallez l'appli officielle.

## Contribuer

Les signalements de bugs, les idées et les pull requests sont les bienvenus.

- **Bugs et idées :** ouvrez une [issue](https://github.com/otabbakha/P.Lumen-PL/issues). Le modèle de votre voiture, sa motorisation et la version de l'appli aident beaucoup.
- **Pull requests :** gardez-les courtes et centrées sur un seul sujet. Pour les changements plus importants, ouvrez d'abord une issue, pour qu'on se mette d'accord avant que vous y passiez du temps.
- **Textes :** ajoutez ou modifiez les textes dans `tools/strings_src.py`, `tools/strings_fr.py` et `tools/strings_pt.py`, toujours dans les quatre langues. Si vous ne parlez pas l'une d'elles, dites-le dans la pull request et nous vous aiderons.
- **Uniquement votre propre travail :** proposez seulement du code que vous avez écrit vous-même, ou du code sous une licence compatible avec la GPL-3.0. N'ajoutez pas de logos de marque, de photos de voitures ni d'autres contenus appartenant à Stellantis.
- **Protégez vos données :** ne publiez jamais votre VIN, vos jetons, votre code PIN, vos codes SMS ou des journaux complets contenant des données de compte dans une issue.

En contribuant, vous acceptez que votre contribution soit publiée sous GPL-3.0, comme le reste du projet.

## Licence

Copyright © 2026 Omar Tabbakha

P.Lumen est un logiciel libre : vous pouvez le redistribuer et/ou le modifier selon les termes de la [GNU General Public License version 3](LICENSE), telle que publiée par la Free Software Foundation. Il est distribué dans l'espoir qu'il sera utile, mais sans aucune garantie, pas même la garantie implicite de qualité marchande ou d'adéquation à un usage particulier.

En bref : vous pouvez utiliser, étudier, partager et modifier P.Lumen. Si vous partagez une version modifiée, vous devez aussi en partager le code source sous GPL-3.0 et conserver les mentions de copyright.

Seul le texte anglais de la licence, dans [LICENSE](LICENSE), fait foi.

## Logiciels et services tiers

P.Lumen s'appuie sur ces bibliothèques open source. Chacune conserve sa propre licence.

| Bibliothèque | Licence |
| --- | --- |
| [Android Jetpack](https://developer.android.com/jetpack) (AndroidX, Jetpack Compose, Room, WorkManager, Glance, Biometric, Security, Car App Library) | Apache 2.0 |
| [Kotlin](https://kotlinlang.org), [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines), [kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization) | Apache 2.0 |
| [OkHttp](https://github.com/square/okhttp) | Apache 2.0 |
| [Coil](https://github.com/coil-kt/coil) | Apache 2.0 |
| [MapLibre Native](https://github.com/maplibre/maplibre-native) | BSD 2-Clause ([NOTICE](app/src/main/assets/NOTICE.txt)) |
| [Haze](https://github.com/chrisbanes/haze) | Apache 2.0 |
| [Eclipse Paho MQTT client](https://github.com/eclipse/paho.mqtt.java) | EPL 2.0 / EDL 1.0 |

L'appli utilise aussi des données de ces services :

- **Données cartographiques** © les contributeurs d'[OpenStreetMap](https://www.openstreetmap.org/copyright), disponibles sous licence Open Database License (ODbL). La carte est fournie par [OpenFreeMap](https://openfreemap.org) au format [OpenMapTiles](https://openmaptiles.org). Les noms de lieux viennent de [Nominatim](https://nominatim.org), la recherche de destination de [Photon](https://photon.komoot.io) de komoot, les bornes de recharge de l'[API Overpass](https://overpass-api.de) et les itinéraires du service [OSRM](https://project-osrm.org) de [FOSSGIS](https://www.fossgis.de) sur routing.openstreetmap.de.
- **Bornes aux Pays-Bas** aussi issues des données ouvertes de [NDW](https://opendata.ndw.nu) (Nationaal Dataportaal Wegverkeer), publiées sous CC0 1.0. P.Lumen les réunit avec celles d'OpenStreetMap ; les fichiers obtenus sont disponibles sous ODbL.
- **Bornes en Allemagne** aussi issues du Ladesäulenregister de [bundesnetzagentur.de](https://www.bundesnetzagentur.de/DE/Fachthemen/ElektrizitaetundGas/E-Mobilitaet/DownloadundKontakt.html), sous licence [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). P.Lumen raccourcit les noms des opérateurs, regroupe les bornes voisines et les réunit avec celles d'OpenStreetMap ; les fichiers obtenus sont disponibles sous ODbL.
- **Bornes en France** aussi issues de la [base nationale des points de recharge](https://www.data.gouv.fr/datasets/685965d0ab901919e14a4a1b) (IRVE) de transport.data.gouv.fr, publiée sous [Licence Ouverte 2.0](https://www.etalab.gouv.fr/licence-ouverte-open-licence/). P.Lumen raccourcit les noms des opérateurs, regroupe les points voisins et les réunit avec ceux d'OpenStreetMap ; les fichiers obtenus sont disponibles sous ODbL.
- **Données météo et altitudes** fournies par [Open-Meteo](https://open-meteo.com), sous licence CC BY 4.0. Les altitudes proviennent du Copernicus DEM GLO-90 (© DLR e.V. 2010-2014 and © Airbus Defence and Space GmbH 2014-2018, provided under COPERNICUS by the European Union and ESA; all rights reserved).
- **Prix de l'électricité** fournis par [aWATTar](https://www.awattar.de), quand le prix dynamique est activé.
- **Les logos de marque** que vous choisissez dans l'assistant de configuration viennent de [Wikimedia Commons](https://commons.wikimedia.org) et restent sous leur propre licence. Ils ne font pas partie de l'appli.
- **Les photos de la voiture** sont chargées pendant l'utilisation depuis le serveur d'images du constructeur, pour votre propre voiture. Elles ne font partie ni de l'appli ni de ce dépôt.

## Remerciements

P.Lumen n'existerait pas sans les personnes qui ont compris le fonctionnement des services de Stellantis et l'ont partagé ouvertement :

- [psa_car_controller](https://github.com/flobz/psa_car_controller) de flobz (GPL-3.0), pour le travail de fond sur l'API Stellantis et le contrôle à distance
- [Stellantis Vehicles for Home Assistant](https://github.com/andreadegiovine/homeassistant-stellantis-vehicles) d'andreadegiovine (MIT), dont P.Lumen utilise comme données le tableau des paramètres de connexion publics des applis officielles par marque et par pays ([tools/data/stellantis_brands.json](tools/data/stellantis_brands.json))
- [evcc](https://evcc.io), dont l'API ouverte permet à P.Lumen d'afficher les prix en direct et les sessions de recharge de votre borne

P.Lumen ne contient aucun code de ces projets. Le contrôle à distance a été écrit de zéro, à partir de la description dans [docs/remote-protocol.md](docs/remote-protocol.md). Les connaissances derrière cette description viennent du travail de la communauté, en particulier de psa_car_controller.

Merci aussi à toutes celles et ceux qui testent les bêtas et signalent des bugs.
