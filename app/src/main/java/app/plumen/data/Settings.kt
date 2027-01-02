package app.plumen.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class KwhCorrection { AUTOMATIC, ON, OFF }
enum class ThemeMode { SYSTEM, DARK, LIGHT }
enum class PriceMode { FIXED, TARIFF, DYNAMIC }
/** [label]: the language in its own words, the same in every language of the app. */
enum class Language(val tag: String, val label: String) {
    SYSTEM("", ""), ENGLISH("en", "English"), GERMAN("de", "Deutsch"), FRENCH("fr", "Français"), PORTUGUESE("pt", "Português");

    companion object {
        /** What the app is set to, from its language tags ("pt-PT"); none means that it follows the phone. */
        fun chosen(tags: List<String>): Language = if (tags.isEmpty()) SYSTEM else of(tags)

        /** The first of the phone's languages that the app has, otherwise English. */
        fun of(tags: List<String>): Language =
            tags.firstNotNullOfOrNull { t -> entries.firstOrNull { it != SYSTEM && it.tag == t.substringBefore('-').lowercase() } } ?: ENGLISH
    }
}

/** User preferences. Nothing secret lives here (see [SecureStore]). */
data class AppSettings(
    val brandId: String = "peugeot",
    val country: String = "de",
    val language: Language = Language.SYSTEM,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val kwhCorrection: KwhCorrection = KwhCorrection.AUTOMATIC,
    /** 0 = off, otherwise 80/85/90/95 %. */
    val chargeLimit: Int = 0,
    /** Usable battery size in kWh; 0 = derive from the vehicle. */
    val batteryKwh: Double = 0.0,
    /** How the home electricity price is set: fixed, time tariff (HT/NT) or dynamic (hourly spot price). */
    val priceMode: PriceMode = PriceMode.FIXED,
    /** Home electricity price in €/kWh (fixed price, or the high-tariff price HT). */
    val electricityPrice: Double = 0.30,
    /** Low-tariff price NT in €/kWh and its time window (minutes after midnight, may wrap past midnight). */
    val lowPrice: Double = 0.25,
    val lowFrom: Int = 22 * 60,
    val lowTo: Int = 6 * 60,
    /** Dynamic tariff: markup on the spot price in €/kWh (grid fees, levies, provider margin, gross). */
    val dynamicMarkup: Double = 0.18,
    /** Fuel price in €/L. */
    val fuelPrice: Double = 1.75,
    /** Default price for DC fast charging in €/kWh; each charge can be changed on its own. */
    val dcPrice: Double = 0.59,
    /** Default price for AC charging away from Home in €/kWh; each charge can be changed on its own. */
    val acPrice: Double = 0.49,
    /** Powertrain the prices page is set up for; null = as the car reports it. */
    val priceDrive: app.plumen.domain.Powertrain? = null,
    /** Electricity price from evcc (home Wi-Fi only) instead of the manual prices. */
    val evccOn: Boolean = false,
    /** evcc address in the home network, e.g. http://192.168.1.20:7070 */
    val evccUrl: String = "",
    /** Home charges: take energy and cost from the evcc sessions. */
    val evccImport: Boolean = true,
    val notifyCharging: Boolean = true,
    val notifyAlerts: Boolean = true,
    /** Wake the car when it is plugged in but has not reported for over an hour. */
    val autoWake: Boolean = true,
    /** Day plan: draw trips along the roads; sends start and destination of each leg to the route service. */
    val dayRoads: Boolean = false,
    /** The question about [dayRoads] was answered. */
    val dayRoadsAsked: Boolean = false,
    /** Direct trips between Home and Work get the category Tax by themselves; [commuteFirst]: only the first one of a day. */
    val commuteTax: Boolean = false,
    val commuteFirst: Boolean = false,
    /** Map: an arrow instead of the car. */
    val mapArrow: Boolean = false,
    /** The map tab opens tilted: the last choice with its 3D button. */
    val map3d: Boolean = false,
    /** A trial: the tilted map draws its houses with windows and soft corners. */
    val ownHouses: Boolean = false,
    /** Colours of the car on the map, a name of CarPaint; empty = as on its picture. */
    val carBody: String = "",
    val carRoof: String = "",
    /** Charging networks to show first (matched against operator/network names). */
    val preferredNetworks: Set<String> = emptySet(),
    /** Android Auto: offer remote commands (climate, charging) on the car display. */
    val aaRemote: Boolean = true,
    /** Android Auto: ask before a remote command is sent. */
    val aaConfirm: Boolean = true,
    /** Android Auto charger list: search radius in km. */
    val aaRadiusKm: Int = 25,
    /** Android Auto charger list: only stations with at least this power (kW); 0 = all. */
    val aaMinKw: Int = 0,
    /** Android Auto charger list: plug filter. */
    val aaPlug: PlugFilter = PlugFilter.ANY,
    /** Android Auto charger list: number of stations shown. */
    val aaCount: Int = 6,
    /** Package of the navigation app for "navigate to"; empty = system default. */
    val navApp: String = "",
    val notifyService: Boolean = true,
    val selectedVehicleId: String = "",
    /** Index into the official vehicle images (0..11). */
    val imageIndex: Int = 0,
    /** Optional user-provided brand logo (content URI copied into app storage). */
    val logoPath: String = "",
    /** Trips separated by a shorter pause are shown as one trip. */
    val mergePauseMinutes: Int = 15,
    /** Shows sample data instead of a real vehicle (for presentations). */
    val demo: Boolean = false,
    /** Also offer pre-release (beta) updates. */
    val betaUpdates: Boolean = false,
    /** Check for updates once a day in the background. */
    val autoUpdate: Boolean = true,
    /** Delayed charging start as last set in this app; null = not set here yet (read from the vehicle). */
    val delayedStart: Boolean? = null,
    /** Vehicle image shown while plugged in or charging; -1 = same as [imageIndex]. */
    val chargeImageIndex: Int = -1,
    /** Charging flap on the charging image, as a fraction of its width/height; -1 = not set. */
    val chargePortX: Float = -1f,
    val chargePortY: Float = -1f,
    /** Charging flap outline: 4 to 8 points as fractions of the charging picture, "x,y;x,y;…" (empty = not set). */
    val chargeFlap: String = "",
    /** Vehicle image shown while driving; -1 = same as [imageIndex]. */
    val driveImageIndex: Int = -1,
    /** Both rims on the driving picture, see Wheel.parse (empty = they do not turn). */
    val driveWheels: String = "",
    /** Wheels and air run the other way than found on the picture. */
    val driveTurned: Boolean = false,
    /** Weather below the brand logo. */
    val weatherOn: Boolean = true,
    /** true = fixed place below, false = where the vehicle is. */
    val weatherFixed: Boolean = false,
    val weatherPlace: String = "",
    val weatherLat: Double = 0.0,
    val weatherLon: Double = 0.0,
    /** The vehicle page shows the weather where the phone is; the place above stays for everything about the car. */
    val weatherHere: Boolean = false,
    val fahrenheit: Boolean = false,
    /** Units shown; saved are always km, and prices as typed. */
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
    val currency: Currency = Currency.EUR,
    /** The units no longer follow the country of the account: the user chose them, or the setup is done. */
    val unitsChosen: Boolean = false,
    /** The setup assistant has been completed (or skipped by an existing installation). */
    val setupDone: Boolean = false,
    /** P.Lumen has asked whether it may send notifications; before 0.3.8 Android asked at the first start. */
    val notesAsked: Boolean = false,
    /** Level on arrival and highest level when charging (%), as last used for a route. */
    val routeMinArrive: Int = 15,
    val routeMaxCharge: Int = 80,
    /** The list of charging stations nearby shows only those with 100 kW or more. */
    val chargersFast: Boolean = false,
    /** Hills, wind and temperature in the route planner: points along the route go to Open-Meteo. Asked once, before the first route. */
    val routeWeather: Boolean = false,
    val routeWeatherAsked: Boolean = false,
    /** Drive chosen in the setup assistant: "ev", "phev", "mhev" or "ice"; corrected from the car once connected. */
    val driveType: String = "ev",
    /** Version of the terms of use and privacy policy the user accepted; 0 = none. */
    val termsAccepted: Int = 0,
    /** Commands this vehicle refused as not supported (horn, lights, doors). */
    val unsupported: Set<String> = emptySet(),
    /** What [unsupported] was when the user had the hidden functions shown again. */
    val unsupportedBefore: Set<String> = emptySet(),
    /** Functions the user wants to see although the car's connected services do not list them. */
    val keepShown: Set<String> = emptySet(),
    /** Ongoing charging notification (Android 16 Live Update / Samsung Now Bar). */
    val liveCharging: Boolean = true,
    /** Reminder: battery low and not plugged in, below [remindLowPct] from [remindLowHour] o'clock. */
    val remindLow: Boolean = true,
    val remindLowPct: Int = 20,
    val remindLowHour: Int = 20,
    /** Only when the car is near the weather place (home). */
    val remindLowHome: Boolean = true,
    val remindLimit: Boolean = true,
    val remindInterrupted: Boolean = true,
    /** Asks what a kWh costs while the car charges at a fast charger. */
    val askPrice: Boolean = true,
    val remindUnlocked: Boolean = true,
    val remindFrost: Boolean = false,
    /** App lock with fingerprint/face/device PIN. */
    val lockMode: LockMode = LockMode.OFF,
    /** Minutes an unlock stays valid. */
    val lockGraceMin: Int = 5,
)

enum class LockMode { OFF, OPEN, COMMANDS, BOTH;
    val onOpen get() = this == OPEN || this == BOTH
    val onCommands get() = this == COMMANDS || this == BOTH
}

class Settings(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<AppSettings> = _state.asStateFlow()
    val value: AppSettings get() = _state.value

    init { Units.follow(value) }

    /** One at a time: it is called from the screens and from background work, and a change must not undo another one. */
    @Synchronized
    fun update(block: (AppSettings) -> AppSettings) {
        val next = block(_state.value)
        write(next)
        _state.value = next
        Units.follow(next)
    }

    /** Every stored setting, for a backup (all values are plain types). */
    fun exportAll(): Map<String, Any?> = prefs.all.filterKeys { it !in LOCAL_ONLY }

    /** Writes the settings of a backup and reloads them. */
    @Synchronized
    fun importAll(values: Map<String, Any?>) {
        val e = prefs.edit()
        values.forEach { (k, v) ->
            if (k in LOCAL_ONLY) return@forEach
            when (v) {
                is String -> e.putString(k, v)
                is Int -> e.putInt(k, v)
                is Long -> e.putLong(k, v)
                is Float -> e.putFloat(k, v)
                is Boolean -> e.putBoolean(k, v)
                is Set<*> -> e.putStringSet(k, v.filterIsInstance<String>().toSet())
            }
        }
        e.commit()
        _state.value = read()
        Units.follow(value)
    }

    private fun read(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            brandId = prefs.getString("brand", d.brandId)!!,
            country = prefs.getString("country", d.country)!!,
            language = enumOr(prefs.getString("language", null), d.language),
            theme = enumOr(prefs.getString("theme", null), d.theme),
            kwhCorrection = enumOr(prefs.getString("kwh_correction", null), d.kwhCorrection),
            chargeLimit = prefs.getInt("charge_limit", d.chargeLimit),
            batteryKwh = prefs.getFloat("battery_kwh", d.batteryKwh.toFloat()).toDouble(),
            priceMode = enumOr(prefs.getString("price_mode", null), d.priceMode),
            electricityPrice = prefs.getFloat("electricity_price", d.electricityPrice.toFloat()).toDouble(),
            lowPrice = prefs.getFloat("low_price", d.lowPrice.toFloat()).toDouble(),
            lowFrom = prefs.getInt("low_from", d.lowFrom),
            lowTo = prefs.getInt("low_to", d.lowTo),
            dynamicMarkup = prefs.getFloat("dynamic_markup", d.dynamicMarkup.toFloat()).toDouble(),
            fuelPrice = prefs.getFloat("fuel_price", d.fuelPrice.toFloat()).toDouble(),
            dcPrice = prefs.getFloat("dc_price", d.dcPrice.toFloat()).toDouble(),
            acPrice = prefs.getFloat("ac_price", d.acPrice.toFloat()).toDouble(),
            priceDrive = prefs.getString("price_drive", null)?.let { v -> app.plumen.domain.Powertrain.entries.firstOrNull { it.name == v } },
            evccOn = prefs.getBoolean("evcc_on", d.evccOn),
            evccUrl = prefs.getString("evcc_url", d.evccUrl) ?: "",
            evccImport = prefs.getBoolean("evcc_import", d.evccImport),
            notifyCharging = prefs.getBoolean("notify_charging", d.notifyCharging),
            notifyAlerts = prefs.getBoolean("notify_alerts", d.notifyAlerts),
            autoWake = prefs.getBoolean("auto_wake", d.autoWake),
            dayRoads = prefs.getBoolean("day_roads", d.dayRoads),
            commuteTax = prefs.getBoolean("commute_tax", d.commuteTax), commuteFirst = prefs.getBoolean("commute_first", d.commuteFirst),
            dayRoadsAsked = prefs.getBoolean("day_roads_asked", d.dayRoadsAsked),
            mapArrow = prefs.getBoolean("map_arrow", d.mapArrow),
            map3d = prefs.getBoolean("map_3d", d.map3d),
            ownHouses = prefs.getBoolean("map_houses", d.ownHouses),
            carBody = prefs.getString("car_body", d.carBody) ?: "",
            carRoof = prefs.getString("car_roof", d.carRoof) ?: "",
            preferredNetworks = prefs.getStringSet("pref_networks", d.preferredNetworks)!!.toSet(),
            aaRemote = prefs.getBoolean("aa_remote", d.aaRemote),
            aaConfirm = prefs.getBoolean("aa_confirm", d.aaConfirm),
            aaRadiusKm = prefs.getInt("aa_radius", d.aaRadiusKm),
            aaMinKw = prefs.getInt("aa_min_kw", d.aaMinKw),
            aaPlug = runCatching { PlugFilter.valueOf(prefs.getString("aa_plug", d.aaPlug.name)!!) }.getOrDefault(d.aaPlug),
            aaCount = prefs.getInt("aa_count", d.aaCount),
            navApp = prefs.getString("nav_app", d.navApp) ?: "",
            notifyService = prefs.getBoolean("notify_service", d.notifyService),
            selectedVehicleId = prefs.getString("vehicle", d.selectedVehicleId)!!,
            imageIndex = prefs.getInt("image_index", d.imageIndex),
            logoPath = prefs.getString("logo_path", d.logoPath)!!,
            mergePauseMinutes = prefs.getInt("merge_pause", d.mergePauseMinutes),
            demo = prefs.getBoolean("demo", d.demo),
            betaUpdates = prefs.getBoolean("beta_updates", d.betaUpdates),
            autoUpdate = prefs.getBoolean("auto_update", d.autoUpdate),
            delayedStart = when (prefs.getInt("delayed_start", -1)) { 0 -> false; 1 -> true; else -> null },
            chargeImageIndex = prefs.getInt("charge_image", d.chargeImageIndex),
            chargePortX = prefs.getFloat("charge_port_x", d.chargePortX),
            chargePortY = prefs.getFloat("charge_port_y", d.chargePortY),
            chargeFlap = prefs.getString("charge_flap", d.chargeFlap) ?: "",
            driveImageIndex = prefs.getInt("drive_image", d.driveImageIndex),
            driveWheels = prefs.getString("drive_wheels", d.driveWheels) ?: "",
            driveTurned = prefs.getBoolean("drive_turned", d.driveTurned),
            weatherOn = prefs.getBoolean("weather_on", d.weatherOn),
            weatherFixed = prefs.getBoolean("weather_fixed", d.weatherFixed),
            weatherPlace = prefs.getString("weather_place", d.weatherPlace)!!,
            weatherLat = prefs.getFloat("weather_lat", d.weatherLat.toFloat()).toDouble(),
            weatherHere = prefs.getBoolean("weather_here", d.weatherHere),
            weatherLon = prefs.getFloat("weather_lon", d.weatherLon.toFloat()).toDouble(),
            fahrenheit = prefs.getBoolean("fahrenheit", d.fahrenheit),
            distanceUnit = enumOr(prefs.getString("distance_unit", null), d.distanceUnit),
            currency = enumOr(prefs.getString("currency", null), d.currency),
            unitsChosen = prefs.getBoolean("units_chosen", prefs.getBoolean("setup_done", prefs.getString("vehicle", "").orEmpty().isNotEmpty())),
            liveCharging = prefs.getBoolean("live_charging", d.liveCharging),
            remindLow = prefs.getBoolean("remind_low", d.remindLow),
            remindLowPct = prefs.getInt("remind_low_pct", d.remindLowPct),
            remindLowHour = prefs.getInt("remind_low_hour", d.remindLowHour),
            remindLowHome = prefs.getBoolean("remind_low_home", d.remindLowHome),
            remindLimit = prefs.getBoolean("remind_limit", d.remindLimit),
            askPrice = prefs.getBoolean("ask_price", d.askPrice),
            remindInterrupted = prefs.getBoolean("remind_interrupted", d.remindInterrupted),
            remindUnlocked = prefs.getBoolean("remind_unlocked", d.remindUnlocked),
            remindFrost = prefs.getBoolean("remind_frost", d.remindFrost),
            lockMode = enumOr(prefs.getString("lock_mode", null), d.lockMode),
            lockGraceMin = prefs.getInt("lock_grace", d.lockGraceMin),
            keepShown = prefs.getStringSet("keep_shown", d.keepShown)!!.toSet(),
            unsupported = prefs.getStringSet("unsupported", d.unsupported)!!.toSet(),
            unsupportedBefore = prefs.getStringSet("unsupported_before", d.unsupportedBefore)!!.toSet(),
            // Installations from before the assistant (a vehicle is already chosen) skip it.
            setupDone = prefs.getBoolean("setup_done", prefs.getString("vehicle", "").orEmpty().isNotEmpty()),
            routeMinArrive = prefs.getInt("route_min_arrive", d.routeMinArrive),
            routeMaxCharge = prefs.getInt("route_max_charge", d.routeMaxCharge),
            chargersFast = prefs.getBoolean("chargers_fast", d.chargersFast),
            routeWeather = prefs.getBoolean("route_weather", d.routeWeather),
            routeWeatherAsked = prefs.getBoolean("route_weather_asked", d.routeWeatherAsked),
            notesAsked = prefs.getBoolean("notes_asked", prefs.getBoolean("setup_done", prefs.getString("vehicle", "").orEmpty().isNotEmpty())),
            driveType = prefs.getString("drive_type", d.driveType)!!,
            termsAccepted = prefs.getInt("terms_accepted", d.termsAccepted),
        )
    }

    private fun write(s: AppSettings) {
        prefs.edit()
            .putString("brand", s.brandId)
            .putString("country", s.country)
            .putString("language", s.language.name)
            .putString("theme", s.theme.name)
            .putString("kwh_correction", s.kwhCorrection.name)
            .putInt("charge_limit", s.chargeLimit)
            .putFloat("battery_kwh", s.batteryKwh.toFloat())
            .putString("price_mode", s.priceMode.name)
            .putFloat("electricity_price", s.electricityPrice.toFloat())
            .putFloat("low_price", s.lowPrice.toFloat())
            .putInt("low_from", s.lowFrom)
            .putInt("low_to", s.lowTo)
            .putFloat("dynamic_markup", s.dynamicMarkup.toFloat())
            .putFloat("fuel_price", s.fuelPrice.toFloat())
            .putFloat("dc_price", s.dcPrice.toFloat())
            .putFloat("ac_price", s.acPrice.toFloat())
            .putString("price_drive", s.priceDrive?.name)
            .putBoolean("evcc_on", s.evccOn)
            .putString("evcc_url", s.evccUrl)
            .putBoolean("evcc_import", s.evccImport)
            .putBoolean("notify_charging", s.notifyCharging)
            .putBoolean("notify_alerts", s.notifyAlerts)
            .putBoolean("auto_wake", s.autoWake)
            .putBoolean("day_roads", s.dayRoads)
            .putBoolean("commute_tax", s.commuteTax).putBoolean("commute_first", s.commuteFirst)
            .putBoolean("day_roads_asked", s.dayRoadsAsked)
            .putBoolean("map_arrow", s.mapArrow)
            .putBoolean("map_3d", s.map3d)
            .putBoolean("map_houses", s.ownHouses)
            .putString("car_body", s.carBody)
            .putString("car_roof", s.carRoof)
            .putStringSet("pref_networks", s.preferredNetworks)
            .putBoolean("aa_remote", s.aaRemote)
            .putBoolean("aa_confirm", s.aaConfirm)
            .putInt("aa_radius", s.aaRadiusKm)
            .putInt("aa_min_kw", s.aaMinKw)
            .putString("aa_plug", s.aaPlug.name)
            .putInt("aa_count", s.aaCount)
            .putString("nav_app", s.navApp)
            .putBoolean("notify_service", s.notifyService)
            .putString("vehicle", s.selectedVehicleId)
            .putInt("image_index", s.imageIndex)
            .putString("logo_path", s.logoPath)
            .putInt("merge_pause", s.mergePauseMinutes)
            .putBoolean("demo", s.demo)
            .putBoolean("beta_updates", s.betaUpdates)
            .putBoolean("auto_update", s.autoUpdate)
            .putInt("delayed_start", when (s.delayedStart) { null -> -1; false -> 0; true -> 1 })
            .putInt("charge_image", s.chargeImageIndex)
            .putFloat("charge_port_x", s.chargePortX)
            .putFloat("charge_port_y", s.chargePortY)
            .putString("charge_flap", s.chargeFlap)
            .putInt("drive_image", s.driveImageIndex)
            .putString("drive_wheels", s.driveWheels)
            .putBoolean("drive_turned", s.driveTurned)
            .putBoolean("weather_on", s.weatherOn)
            .putBoolean("weather_fixed", s.weatherFixed)
            .putString("weather_place", s.weatherPlace)
            .putFloat("weather_lat", s.weatherLat.toFloat())
            .putBoolean("weather_here", s.weatherHere)
            .putFloat("weather_lon", s.weatherLon.toFloat())
            .putBoolean("fahrenheit", s.fahrenheit)
            .putString("distance_unit", s.distanceUnit.name)
            .putString("currency", s.currency.name)
            .putBoolean("units_chosen", s.unitsChosen)
            .putStringSet("unsupported", s.unsupported)
            .putStringSet("unsupported_before", s.unsupportedBefore)
            .putStringSet("keep_shown", s.keepShown)
            .putBoolean("live_charging", s.liveCharging)
            .putBoolean("remind_low", s.remindLow)
            .putInt("remind_low_pct", s.remindLowPct)
            .putInt("remind_low_hour", s.remindLowHour)
            .putBoolean("remind_low_home", s.remindLowHome)
            .putBoolean("remind_limit", s.remindLimit)
            .putBoolean("ask_price", s.askPrice)
            .putBoolean("remind_interrupted", s.remindInterrupted)
            .putBoolean("remind_unlocked", s.remindUnlocked)
            .putBoolean("remind_frost", s.remindFrost)
            .putString("lock_mode", s.lockMode.name)
            .putInt("lock_grace", s.lockGraceMin)
            .putBoolean("setup_done", s.setupDone)
            .putBoolean("notes_asked", s.notesAsked)
            .putInt("route_min_arrive", s.routeMinArrive)
            .putInt("route_max_charge", s.routeMaxCharge)
            .putBoolean("chargers_fast", s.chargersFast)
            .putBoolean("route_weather", s.routeWeather)
            .putBoolean("route_weather_asked", s.routeWeatherAsked)
            .putString("drive_type", s.driveType)
            .putInt("terms_accepted", s.termsAccepted)
            .apply()
    }

    private companion object {
        /** Only valid on this phone (file paths, demo mode). */
        val LOCAL_ONLY = setOf("logo_path", "demo", "setup_done", "terms_accepted", "notes_asked")
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: fallback
}

/** Which plug a listed charging station must have. */
enum class PlugFilter { ANY, CCS, TYPE2 }
