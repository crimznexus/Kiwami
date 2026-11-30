package ani.dantotsu.settings

import ani.dantotsu.media.MediaType

/**
 * Well-known extension repositories offered as one-tap suggestions in the Add repository
 * sheet, plus the URL normalisation used to keep the saved repository lists free of
 * duplicates.
 */
object ExtensionRepos {

    data class Suggestion(val name: String, val description: String, val url: String)

    /** Checked 2026-11-29: both are maintained and list the current extensions. */
    private val manga = listOf(
        Suggestion(
            name = "Keiyoushi",
            description = "Mihon / Tachiyomi manga extensions",
            url = "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.pb",
        ),
    )

    private val anime = listOf(
        Suggestion(
            name = "Yuzono",
            description = "Aniyomi anime extensions",
            url = "https://raw.githubusercontent.com/yuzono/anime-repo/repo/index.min.json",
        ),
    )

    fun suggestionsFor(type: MediaType): List<Suggestion> = when (type) {
        MediaType.MANGA -> manga
        MediaType.ANIME -> anime
        MediaType.NOVEL -> emptyList()
    }

    /** Suggestions for [type] that are not already among [saved]. */
    fun missingSuggestions(type: MediaType, saved: Collection<String>): List<Suggestion> {
        val keys = saved.mapTo(HashSet()) { key(it) }
        return suggestionsFor(type).filter { key(it.url) !in keys }
    }

    /** github.com/…/blob/… page links become raw file links. */
    fun toRawUrl(input: String): String {
        val trimmed = input.trim()
        return if (trimmed.contains("github.com") && trimmed.contains("/blob/")) {
            trimmed.replace("://github.com/", "://raw.githubusercontent.com/").replace("/blob/", "/")
        } else trimmed
    }

    /**
     * Identity of a repository regardless of how its URL was written: scheme, query, case,
     * trailing slash, blob-vs-raw links and which index file (index.pb, index.min.json, …)
     * it points at do not matter.
     */
    fun key(url: String): String {
        var s = toRawUrl(url).substringBefore('?').substringBefore('#').trim().lowercase()
        s = s.removePrefix("https://").removePrefix("http://").removePrefix("www.")
        s = s.trimEnd('/')
        for (index in listOf("index.pb.gz", "index.pb", "index.min.json", "repo.json", "plugins.min.json")) {
            if (s.endsWith("/$index")) {
                s = s.removeSuffix(index).trimEnd('/')
                break
            }
        }
        return s
    }

    /**
     * [existing] with [url] added unless the same repository is already there, and with any
     * duplicates already in [existing] collapsed (first one kept).
     */
    fun merge(existing: Collection<String>, url: String): Set<String> {
        val result = LinkedHashMap<String, String>()
        for (repo in existing) result.putIfAbsent(key(repo), repo)
        result.putIfAbsent(key(url), toRawUrl(url))
        return LinkedHashSet(result.values)
    }

    fun contains(existing: Collection<String>, url: String): Boolean =
        existing.any { key(it) == key(url) }
}
