package ani.dantotsu.settings.saving.internal

import android.content.SharedPreferences
import ani.dantotsu.settings.saving.PrefManager
import ani.dantotsu.settings.saving.PrefName
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonParser

internal object PreferencePackager {
    private val supportedTypes = setOf(
        Boolean::class, Int::class, Long::class, Float::class, String::class, Set::class
    )
    private val keys = PrefName.entries.filter {
        it.data.prefLocation.exportable && it.data.type in supportedTypes
    }.associateBy { it.name }

    fun pack(map: Map<Location, SharedPreferences>): String {
        val result = map.filterKeys { it.exportable }.mapValues { (location, prefs) ->
            prefs.all.filterKeys { key -> keys[key]?.data?.prefLocation == location }
                .mapValues { (_, value) ->
                    mapOf(
                        "type" to if (value is Set<*>) "java.util.HashSet" else value?.javaClass?.kotlin?.qualifiedName,
                        "value" to value
                    )
                }
        }.mapKeys { it.key.name }
        return Gson().toJson(result)
    }

    fun unpack(decryptedJson: String): Boolean {
        val imports = parse(decryptedJson)?.takeIf { it.isNotEmpty() } ?: return false
        PrefManager.applyImportedPrefs(imports)
        return true
    }

    internal fun parse(json: String): Map<PrefName, Any>? = runCatching {
        val result = mutableMapOf<PrefName, Any>()
        val root = JsonParser.parseString(json).asJsonObject
        for ((section, entries) in root.entrySet()) {
            val location = Location.entries.firstOrNull { it.name == section && it.exportable }
                ?: continue
            for ((name, record) in entries.asJsonObject.entrySet()) {
                val key = keys[name] ?: continue
                val expected = key.data.prefLocation
                // Older exports placed Reader and NovelReader keys in the same file.
                if (expected != location &&
                    !(location == Location.Reader && expected == Location.NovelReader) &&
                    !(location == Location.NovelReader && expected == Location.Reader)) continue
                val value = record.asJsonObject.get("value") ?: error("Missing preference value")
                result[key] = parseValue(key, value)
            }
        }
        result
    }.getOrNull()

    private fun parseValue(key: PrefName, value: JsonElement): Any {
        if (key.data.type == Set::class) {
            return value.asJsonArray.map { item ->
                require(item.asJsonPrimitive.isString)
                item.asString
            }.toSet()
        }

        val primitive = value.asJsonPrimitive
        return when (key.data.type) {
            String::class -> {
                require(primitive.isString)
                primitive.asString
            }
            Boolean::class -> {
                require(primitive.isBoolean)
                primitive.asBoolean
            }
            Int::class -> {
                require(primitive.isNumber)
                primitive.asString.toInt()
            }
            Long::class -> {
                require(primitive.isNumber)
                primitive.asString.toLong()
            }
            Float::class -> {
                require(primitive.isNumber)
                primitive.asFloat.also { require(it.isFinite()) }
            }
            else -> error("Unsupported preference type")
        }
    }
}
