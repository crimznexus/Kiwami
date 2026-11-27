package ani.dantotsu.parsers.novel.lnreader

import java.io.Serializable

/**
 * Represents a single LNReader plugin entry from the plugin index JSON.
 */
data class LnReaderPlugin(
    val id: String,
    val name: String,
    val site: String,
    val lang: String,
    val version: String,
    val url: String,       // URL to the .js plugin file
    val iconUrl: String,
    val customCSS: String? = null
) : Serializable {
    companion object {
        private const val serialVersionUID = 1L
        internal const val REVISION = "0c8c4a369cd2dfcf89bcc81bfa23c946af834b7a"
        internal const val SOURCE = "https://raw.githubusercontent.com/LNReader/lnreader-plugins"
        const val PLUGIN_INDEX_URL = "$SOURCE/$REVISION/.dist/plugins.min.json"
    }
}
