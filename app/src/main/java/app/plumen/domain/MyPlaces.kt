package app.plumen.domain

import app.plumen.core.AppJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** Home and Work are fixed entries (one each, name from the app); the user adds any number of own places. */
enum class PlaceKind { HOME, WORK, CUSTOM }

/** A place the user saved for the map (Settings › Map › My places). Stays on the phone and is part of the backup. */
@Serializable
data class MyPlace(
    val id: String,
    val kind: PlaceKind,
    /** Own name for CUSTOM; empty for HOME and WORK (their name comes from the app texts). */
    val name: String = "",
    /** First line: "street number" or the place name. */
    val address: String = "",
    /** Second line: "postcode town, country". */
    val detail: String = "",
    val lat: Double,
    val lon: Double,
)

object MyPlaces {
    /** kv key of the list; kv rows go into the backup. */
    const val KEY = "my_places"

    fun decode(json: String?): List<MyPlace> =
        json?.let { runCatching { AppJson.decodeFromString(ListSerializer(MyPlace.serializer()), it) }.getOrNull() }.orEmpty()

    fun encode(list: List<MyPlace>): String = AppJson.encodeToString(ListSerializer(MyPlace.serializer()), list)

    /** Home and Work first (in that order), then the own places as saved. */
    fun sorted(list: List<MyPlace>): List<MyPlace> = list.sortedBy { it.kind.ordinal }

    /** Saves [p]: replaces the entry with the same id; Home and Work stay one each. */
    fun put(list: List<MyPlace>, p: MyPlace): List<MyPlace> {
        val rest = list.filterNot { it.id == p.id || (p.kind != PlaceKind.CUSTOM && it.kind == p.kind) }
        return sorted(rest + p)
    }

    fun remove(list: List<MyPlace>, id: String): List<MyPlace> = list.filterNot { it.id == id }
}
