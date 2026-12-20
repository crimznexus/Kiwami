package ani.dantotsu.connections.anilist

import com.google.gson.Gson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

// null means no equality filter. Mixed discovery must not send isAdult=false.
internal fun adultFilter(allowed: Boolean, exclusive: Boolean = false): Boolean? = when {
    !allowed -> false
    exclusive -> true
    else -> null
}

internal fun JsonObject?.confirmedListMutation(operation: String): JsonObject? {
    if (this == null || ("errors" in this && (this["errors"] as? JsonArray)?.isEmpty() != true)) return null
    return (this["data"] as? JsonObject)?.get(operation) as? JsonObject
}

internal fun JsonObject?.confirmedDeletion(): Boolean =
    (confirmedListMutation("DeleteCustomList")?.get("deleted") as? JsonPrimitive)?.booleanOrNull == true

internal fun JsonObject?.confirmedLists(anime: List<String>?, manga: List<String>?): Boolean {
    val options = confirmedListMutation("UpdateUser")?.get("mediaListOptions") as? JsonObject ?: return false
    fun matches(key: String, requested: List<String>?): Boolean {
        if (requested == null) return true
        val names = (options[key] as? JsonObject)?.get("customLists") as? JsonArray ?: return false
        return names == requested.map { JsonPrimitive(it) }
    }
    return matches("animeList", anime) && matches("mangaList", manga)
}

internal fun searchVariables(values: Map<String, Any?>): String =
    Gson().toJson(values.filterValues { it != null })
