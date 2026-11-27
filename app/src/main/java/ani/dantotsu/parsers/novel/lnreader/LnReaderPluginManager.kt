package ani.dantotsu.parsers.novel.lnreader

import android.content.Context
import ani.dantotsu.util.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Manages LNReader JavaScript plugins:
 *  - Fetches the remote plugin index
 *  - Downloads / deletes individual plugin .js files to internal storage
 *  - Exposes StateFlows for the UI and parser to observe
 */
class LnReaderPluginManager(private val context: Context) {

    /** All plugins available in the remote index */
    private val _availablePlugins = MutableStateFlow<List<LnReaderPlugin>>(emptyList())
    val availablePlugins: StateFlow<List<LnReaderPlugin>> = _availablePlugins

    /** Plugins the user has installed (their .js has been downloaded) */
    private val _installedPlugins = MutableStateFlow<List<LnReaderPlugin>>(emptyList())
    val installedPlugins: StateFlow<List<LnReaderPlugin>> = _installedPlugins

    private val pluginDir: File
        get() = File(context.filesDir, "lnreader_plugins_${LnReaderPlugin.REVISION}").also { it.mkdirs() }

    init {
        refreshInstalled()
    }

    // ── Remote Index ──────────────────────────────────────────────────────────

    /**
     * Fetches the plugin index from GitHub and updates [availablePlugins].
     * Call from a coroutine (IO dispatcher).
     */
    suspend fun fetchAvailablePlugins() = withContext(Dispatchers.IO) {
        try {
            val json = readPinnedSource(LnReaderPlugin.PLUGIN_INDEX_URL)
            val arr = JSONArray(json)
            val plugins = mutableListOf<LnReaderPlugin>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                plugins.add(
                    LnReaderPlugin(
                        id = obj.getString("id"),
                        name = obj.getString("name"),
                        site = obj.optString("site", ""),
                        lang = obj.getString("lang"),
                        version = obj.getString("version"),
                        url = obj.getString("url"),
                        iconUrl = obj.optString("iconUrl", ""),
                        customCSS = obj.optString("customCSS").takeIf { it.isNotBlank() }
                    )
                )
            }
            _availablePlugins.value = plugins
            refreshInstalled()
        } catch (e: Exception) {
            Logger.log("LnReaderPluginManager: failed to fetch index — ${e.message}")
        }
    }

    // ── Install / Uninstall ───────────────────────────────────────────────────

    /**
     * Downloads the plugin's .js file into internal storage.
     * @return true if download succeeded.
     */
    suspend fun installPlugin(plugin: LnReaderPlugin): Boolean = withContext(Dispatchers.IO) {
        try {
            val file = pluginFile(plugin.id) ?: return@withContext false
            val entry = _availablePlugins.value.singleOrNull { it.id == plugin.id }
                ?: return@withContext false
            val publishedPrefix = "${LnReaderPlugin.SOURCE}/plugins/v3.0.0/"
            require(entry.url.startsWith(publishedPrefix, ignoreCase = true))
            val path = entry.url.substring(publishedPrefix.length)
            require(path.startsWith(".js/src/plugins/") && path.endsWith(".js"))
            require(path.split('/').none { it == ".." || it.isEmpty() } && '%' !in path && '\\' !in path)
            val content = readPinnedSource("${LnReaderPlugin.SOURCE}/${LnReaderPlugin.REVISION}/$path")
            val atomicFile = android.util.AtomicFile(file)
            val stream = atomicFile.startWrite()
            try {
                stream.write(content.toByteArray())
                atomicFile.finishWrite(stream)
            } catch (e: Exception) {
                atomicFile.failWrite(stream)
                throw e
            }
            refreshInstalled()
            true
        } catch (e: Exception) {
            Logger.log("LnReaderPluginManager: install failed for ${plugin.id} — ${e.message}")
            false
        }
    }

    /** Deletes the plugin's .js file from internal storage. */
    fun uninstallPlugin(plugin: LnReaderPlugin) {
        pluginFile(plugin.id)?.delete()
        refreshInstalled()
    }

    /** Returns whether the plugin's .js file exists on disk. */
    fun isInstalled(plugin: LnReaderPlugin): Boolean = pluginFile(plugin.id)?.exists() == true

    /** Reads the JS content of an installed plugin. */
    fun readPluginJs(pluginId: String): String? {
        return pluginFile(pluginId)?.takeIf { it.exists() }?.readText()
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private val validPluginId = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,127}")

    private fun pluginFile(pluginId: String): File? =
        if (validPluginId.matches(pluginId)) File(pluginDir, "$pluginId.js") else null

    private fun readPinnedSource(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            check(connection.responseCode == HttpURLConnection.HTTP_OK)
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun refreshInstalled() {
        val installedIds = pluginDir.listFiles()
            ?.filter { it.extension == "js" }
            ?.map { it.nameWithoutExtension }
            ?.toSet()
            ?: emptySet()

        _installedPlugins.value = _availablePlugins.value
            .filter { it.id in installedIds }
    }
}
