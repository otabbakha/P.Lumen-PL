package app.plumen.api

import java.util.Locale

/** Login settings of one country in an official Stellantis app. */
data class CountryLogin(val locale: String, val clientId: String, val clientSecret: String)

/**
 * Login settings of an official Stellantis app (MyPeugeot, MyCitroën, MyDS, myOpel, myVauxhall).
 * The values are public: they ship inside the official apps. All five brands use the same
 * connected-car service; only the sign-in page and the client id differ (per brand and country).
 * This project is unofficial and not affiliated with Stellantis.
 */
data class BrandConfig(
    val id: String,
    val label: String,
    /** Name of the official app, as users know their account ("MyPeugeot"). */
    val appName: String,
    val oauthBase: String,
    val realm: String,
    val scheme: String,
    /** Lower-case country code -> login settings. */
    val countries: Map<String, CountryLogin>,
) {
    fun redirectUri(country: String) = "$scheme://oauth2redirect/${country.lowercase()}"

    /** The country if this brand serves it, else Great Britain, else the first one. */
    fun countryOrDefault(code: String?): String =
        code?.lowercase()?.takeIf { it in countries } ?: "gb".takeIf { it in countries } ?: countries.keys.first()

    fun login(code: String?): CountryLogin {
        val c = countryOrDefault(code)
        val base = countries.getValue(c)
        return base.copy(locale = localeFor(c, base.locale, Locale.getDefault().language))
    }

    companion object {
        /** Countries with several official languages: the official apps follow the phone language there. */
        private val MULTILINGUAL = mapOf("ch" to setOf("de", "fr", "it"), "be" to setOf("fr", "nl"), "lu" to setOf("fr", "de"))

        /** "de-CH" on a German phone in Switzerland, "fr-CH" on a French one; else the app's own locale. */
        fun localeFor(country: String, appLocale: String, phoneLanguage: String): String =
            if (phoneLanguage in MULTILINGUAL[country].orEmpty()) "$phoneLanguage-${country.uppercase()}" else appLocale
    }
}

object Brands {
    val all: List<BrandConfig> get() = BrandData.all
    fun byId(id: String?) = all.firstOrNull { it.id == id } ?: all.first()
}

object Countries {
    /** Country name in the app language ("Deutschland", "France"). */
    fun name(code: String, locale: Locale = app.plumen.core.wordLocale()): String =
        Locale("", code.uppercase()).getDisplayCountry(locale).ifEmpty { code.uppercase() }

    /** The phone's country, used as the first choice in the setup. */
    fun phone(): String = Locale.getDefault().country.lowercase()
}
