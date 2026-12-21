package app.plumen.api

/**
 * Login settings of the official Stellantis apps. The values are public: they ship inside
 * the official apps.
 * This project is unofficial and not affiliated with Stellantis.
 */
data class BrandConfig(
    val id: String,
    val label: String,
    val oauthBase: String,
    val realm: String,
    val scheme: String,
    val clientId: String,
    val clientSecret: String,
) {
    fun redirectUri(country: String) = "$scheme://oauth2redirect/${country.lowercase()}"
}

object Brands {
    val PEUGEOT = BrandConfig(
        id = "peugeot",
        label = "Peugeot",
        oauthBase = "https://idpcvs.peugeot.com/am/oauth2",
        realm = "clientsB2CPeugeot",
        scheme = "mymap",
        clientId = "1eebc2d5-5df3-459b-a624-20abfcf82530",
        clientSecret = "T5tP7iS0cO8sC0lA2iE2aR7gK6uE5rF3lJ8pC3nO1pR7tL8vU1",
    )

    /** Further brands (Citroën, DS, Opel, Vauxhall) use the same protocol and are added here. */
    val all = listOf(PEUGEOT)
    fun byId(id: String?) = all.firstOrNull { it.id == id } ?: PEUGEOT
}

data class Country(val code: String, val locale: String)

object Countries {
    val all = listOf(
        Country("de", "de-DE"), Country("at", "de-AT"), Country("ch", "de-CH"),
        Country("gb", "en-GB"), Country("fr", "fr-FR"), Country("it", "it-IT"),
        Country("es", "es-ES"), Country("nl", "nl-NL"), Country("be", "fr-BE"),
    )
    fun byCode(code: String?) = all.firstOrNull { it.code == code } ?: all.first()
}
