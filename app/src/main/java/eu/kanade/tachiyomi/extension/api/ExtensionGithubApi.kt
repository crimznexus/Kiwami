package eu.kanade.tachiyomi.extension.api

import eu.kanade.tachiyomi.extension.util.ExtensionSignerTrust
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.Injekt
import android.app.Application
import ani.dantotsu.parsers.novel.AvailableNovelSources
import ani.dantotsu.parsers.novel.NovelExtension
import ani.dantotsu.settings.saving.PrefManager
import ani.dantotsu.settings.saving.PrefName
import ani.dantotsu.util.Logger
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import eu.kanade.tachiyomi.extension.anime.model.AvailableAnimeSources
import eu.kanade.tachiyomi.extension.manga.model.AvailableMangaSources
import eu.kanade.tachiyomi.extension.manga.model.MangaExtension
import eu.kanade.tachiyomi.extension.util.ExtensionLoader
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.parseAs
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import org.json.JSONArray
import org.json.JSONObject
import tachiyomi.core.util.lang.withIOContext
import uy.kohesive.injekt.injectLazy
import java.util.zip.GZIPInputStream

internal class ExtensionGithubApi {
    private val networkService: NetworkHelper by injectLazy()
    private val json: Json by injectLazy()
    private val lenientJson = Json { ignoreUnknownKeys = true }

    private fun List<ExtensionSourceJsonObject>.toAnimeExtensionSources(): List<AvailableAnimeSources> {
        return this.map {
            AvailableAnimeSources(
                id = it.id,
                lang = it.lang,
                name = it.name,
                baseUrl = it.baseUrl,
            )
        }
    }

    private fun List<ExtensionJsonObject>.toAnimeExtensions(repository: String): List<AnimeExtension.Available> {
        return this
            .filter {
                val libVersion = it.extractLibVersion()
                libVersion >= ExtensionLoader.ANIME_LIB_VERSION_MIN && libVersion <= ExtensionLoader.ANIME_LIB_VERSION_MAX
            }
            .map {
                AnimeExtension.Available(
                    name = it.name.substringAfter("Aniyomi: "),
                    pkgName = it.pkg,
                    versionName = it.version,
                    versionCode = it.code,
                    libVersion = it.extractLibVersion(),
                    lang = it.lang,
                    isNsfw = it.nsfw == 1,
                    hasReadme = it.hasReadme == 1,
                    hasChangelog = it.hasChangelog == 1,
                    sources = it.sources?.toAnimeExtensionSources().orEmpty(),
                    apkName = it.apk,
                    repository = repository,
                    iconUrl = "${repository.removeSuffix("/index.min.json")}/icon/${it.pkg}.png",
                )
            }
    }

    private fun shouldFilter(pkgName: String): Boolean {
        // TODO: Implement Regex filtering from preferences if needed
        // Example: return PrefManager.getVal<Set<String>>(PrefName.FilteredPackages).any { it.toRegex().matches(pkgName) }
        return false
    }

    suspend fun findAnimeExtensions(): List<AnimeExtension.Available> {
        return withIOContext {

            val extensions: ArrayList<AnimeExtension.Available> = arrayListOf()
            val seenPackages = mutableSetOf<String>()

            val repos =
                PrefManager.getVal<Set<String>>(PrefName.AnimeExtensionRepos).toMutableList()

            repos.forEach {
                try {
                    recordRepositorySigner(it)
                    val repoExtensions = storeExtensionsOrNull(it)?.toAnimeStoreExtensions(it)
                        ?: fetchLegacyExtensions(it).toAnimeExtensions(it)

                    val uniqueExtensions = repoExtensions.filter { ext ->
                        val isNew = !seenPackages.contains(ext.pkgName)
                        val isNotFiltered = !shouldFilter(ext.pkgName)
                        if (isNew && isNotFiltered) {
                            seenPackages.add(ext.pkgName)
                            true
                        } else {
                            false
                        }
                    }

                    extensions.addAll(uniqueExtensions)
                } catch (e: Throwable) {
                    Logger.log("Failed to get extensions from GitHub")
                    Logger.log(e)
                }
            }

            extensions
        }
    }

    fun getAnimeApkUrl(extension: AnimeExtension.Available): String {
        // Store-index repos give each extension an absolute APK URL.
        if (extension.apkName.startsWith("http")) return extension.apkName
        return "${extension.repository.removeSuffix("index.min.json")}/apk/${extension.apkName}"
    }

    private fun List<ExtensionSourceJsonObject>.toMangaExtensionSources(): List<AvailableMangaSources> {
        return this.map {
            AvailableMangaSources(
                id = it.id,
                lang = it.lang,
                name = it.name,
                baseUrl = it.baseUrl,
            )
        }
    }

    private fun List<ExtensionJsonObject>.toMangaExtensions(repository: String): List<MangaExtension.Available> {
        return this
            .filter {
                val libVersion = it.extractLibVersion()
                libVersion >= ExtensionLoader.MANGA_LIB_VERSION_MIN && libVersion <= ExtensionLoader.MANGA_LIB_VERSION_MAX
            }
            .map {
                MangaExtension.Available(
                    name = it.name.substringAfter("Tachiyomi: "),
                    pkgName = it.pkg,
                    versionName = it.version,
                    versionCode = it.code,
                    libVersion = it.extractLibVersion(),
                    lang = it.lang,
                    isNsfw = it.nsfw == 1,
                    hasReadme = it.hasReadme == 1,
                    hasChangelog = it.hasChangelog == 1,
                    sources = it.sources?.toMangaExtensionSources().orEmpty(),
                    apkName = it.apk,
                    repository = repository,
                    iconUrl = "${repository.removeSuffix("/index.min.json")}/icon/${it.pkg}.png",
                )
            }
    }

    suspend fun findMangaExtensions(): List<MangaExtension.Available> {
        return withIOContext {

            val extensions: ArrayList<MangaExtension.Available> = arrayListOf()
            val seenPackages = mutableSetOf<String>()

            val repos =
                PrefManager.getVal<Set<String>>(PrefName.MangaExtensionRepos).toMutableList()

            repos.forEach {
                try {
                    recordRepositorySigner(it)
                    val repoExtensions = storeExtensionsOrNull(it)?.toMangaStoreExtensions(it)
                        ?: fetchLegacyExtensions(it).toMangaExtensions(it)

                    val uniqueExtensions = repoExtensions.filter { ext ->
                        val isNew = !seenPackages.contains(ext.pkgName)
                        val isNotFiltered = !shouldFilter(ext.pkgName)
                        if (isNew && isNotFiltered) {
                            seenPackages.add(ext.pkgName)
                            true
                        } else {
                            false
                        }
                    }

                    extensions.addAll(uniqueExtensions)
                } catch (e: Throwable) {
                    Logger.log("Failed to get extensions from GitHub")
                    Logger.log(e)
                }
            }

            extensions
        }
    }

    fun getMangaApkUrl(extension: MangaExtension.Available): String {
        // Store-index repos give each extension an absolute APK URL.
        if (extension.apkName.startsWith("http")) return extension.apkName
        return "${extension.repository.removeSuffix("index.min.json")}/apk/${extension.apkName}"
    }

    suspend fun findNovelExtensions(): List<NovelExtension.Available> {
        return withIOContext {

            val extensions: ArrayList<NovelExtension.Available> = arrayListOf()
            val seenPackages = mutableSetOf<String>()

            val repos =
                PrefManager.getVal<Set<String>>(PrefName.NovelExtensionRepos).toMutableList()

            repos.forEach {
                val repoUrl = if (it.contains("index.min.json") || it.contains("plugins.min.json")) {
                    it
                } else {
                    "$it${if (it.endsWith('/')) "" else "/"}index.min.json"
                }
                try {
                    val githubResponse = try {
                        networkService.client
                            .newCall(GET(repoUrl))
                            .awaitSuccess()
                    } catch (e: Throwable) {
                        Logger.log("Failed to get repo: $repoUrl")
                        Logger.log(e)
                        null
                    }

                    val response = githubResponse ?: run {
                        val fallback = fallbackRepoUrl(it)
                        val url = if (it.contains("plugins.min.json")) {
                            "$fallback/plugins.min.json"
                        } else {
                            "$fallback/index.min.json"
                        }
                        networkService.client
                            .newCall(GET(url))
                            .awaitSuccess()
                    }

                    val responseBody = response.body?.string() ?: ""
                    var parsedStandard = false
                    
                    try {
                        val repoExtensions = json.decodeFromString<List<ExtensionJsonObject>>(responseBody).toNovelExtensions(it)
                        val uniqueExtensions = repoExtensions.filter { ext ->
                            val isNew = !seenPackages.contains(ext.pkgName)
                            val isNotFiltered = !shouldFilter(ext.pkgName)
                            if (isNew && isNotFiltered) {
                                seenPackages.add(ext.pkgName)
                                true
                            } else {
                                false
                            }
                        }
                        extensions.addAll(uniqueExtensions)
                        parsedStandard = true
                    } catch (e: Exception) {
                        // ignore standard parse error
                    }
                    
                    if (!parsedStandard) {
                        try {
                            val arr = JSONArray(responseBody)
                            for (i in 0 until arr.length()) {
                                val obj = arr.getJSONObject(i)
                                val pluginId = obj.getString("id")
                                val pkgName = "lnreader.plugin.$pluginId"
                                
                                if (!seenPackages.contains(pkgName)) {
                                    seenPackages.add(pkgName)
                                    val iconUrl = obj.optString("iconUrl", "")
                                    val urlForPlugin = obj.getString("url")
                                    val fallbackIcon = if (iconUrl.isNotBlank()) iconUrl else "https://raw.githubusercontent.com/LNReader/lnreader-plugins/plugins/v3.0.0/.dist/icon/default.png"
                                    
                                    extensions.add(
                                        NovelExtension.Available(
                                            name = obj.getString("name"),
                                            pkgName = pkgName,
                                            versionName = obj.getString("version"),
                                            versionCode = 1,
                                            repository = it,
                                            sources = emptyList(),
                                            iconUrl = fallbackIcon,
                                            apkName = urlForPlugin
                                        )
                                    )
                                }
                            }
                        } catch (e2: Exception) {
                            Logger.log("Failed to parse $it as either standard or LNReader repo")
                            Logger.log(e2)
                        }
                    }
                } catch (e: Throwable) {
                    Logger.log("Failed to get extensions from GitHub")
                    Logger.log(e)
                }
            }

            extensions
        }
    }

    private fun List<ExtensionJsonObject>.toNovelExtensions(repository: String): List<NovelExtension.Available> {
        return mapNotNull { extension ->
            val sources = extension.sources?.map { source ->
                ExtensionSourceJsonObject(
                    source.id,
                    source.lang,
                    source.name,
                    source.baseUrl,
                )
            }
            val iconUrl = "${repository.removeSuffix("/index.min.json")}/icon/${extension.pkg}.png"
            NovelExtension.Available(
                extension.name,
                extension.pkg,
                extension.apk,
                extension.code,
                repository,
                sources?.toNovelSources() ?: emptyList(),
                iconUrl,
            )
        }
    }

    private fun List<ExtensionSourceJsonObject>.toNovelSources(): List<AvailableNovelSources> {
        return map { source ->
            AvailableNovelSources(
                source.id,
                source.lang,
                source.name,
                source.baseUrl,
            )
        }
    }

    fun getNovelApkUrl(extension: NovelExtension.Available): String {
        return "${extension.repository.removeSuffix("index.min.json")}/apk/${extension.pkgName}.apk"
    }

    private suspend fun fetchLegacyExtensions(repo: String): List<ExtensionJsonObject> {
        val repoUrl = if (repo.contains("index.min.json")) {
            repo
        } else {
            "$repo${if (repo.endsWith('/')) "" else "/"}index.min.json"
        }
        val githubResponse = try {
            networkService.client
                .newCall(GET(repoUrl))
                .awaitSuccess()
        } catch (e: Throwable) {
            Logger.log("Failed to get repo: $repoUrl")
            Logger.log(e)
            null
        }

        val response = githubResponse ?: run {
            networkService.client
                .newCall(GET(fallbackRepoUrl(repo) + "/index.min.json"))
                .awaitSuccess()
        }

        return with(json) { response.parseAs<List<ExtensionJsonObject>>() }
    }

    /**
     * Reads the signing key [repo] publishes in its `repo.json` and remembers it, so extensions
     * signed with that key are trusted (see [ExtensionSignerTrust]).
     */
    private suspend fun recordRepositorySigner(repo: String) {
        val base = repo.substringBefore('?').trimEnd('/')
        val dir = if (base.substringAfterLast('/').let { it.endsWith(".json") || it.endsWith(".pb") || it.endsWith(".gz") }) {
            base.substringBeforeLast('/')
        } else base
        val fingerprint = try {
            val body = networkService.client.newCall(GET("$dir/repo.json")).awaitSuccess()
                .use { it.body.string() }
            lenientJson.decodeFromString<LegacyRepoJson>(body).meta?.signingKeyFingerprint
        } catch (e: Throwable) {
            null
        }
        val context = Injekt.get<Application>()
        ExtensionSignerTrust.recordRepositorySigner(context, repo, fingerprint)
    }

    /**
     * [fetchStoreExtensions], but a store index this app cannot decode (Aniyomi forks publish an
     * `index.pb` whose layout differs from Mihon's) gives null, so the caller falls back to the
     * repo's `index.min.json` instead of losing the whole repo.
     */
    private suspend fun storeExtensionsOrNull(repo: String): List<NetworkExtensionStore.Extension>? =
        try {
            fetchStoreExtensions(repo)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            Logger.log("Store index of $repo unreadable, using index.min.json: ${e.message}")
            null
        }

    /**
     * Returns the extensions of a repo that publishes Mihon's store index (`index.pb`), or null
     * if it only has the legacy `index.min.json`. The repo can be given as the index URL itself or
     * as its `index.min.json` / `repo.json`, whose `index_v2` field then points at the index.
     */
    private suspend fun fetchStoreExtensions(repo: String): List<NetworkExtensionStore.Extension>? {
        val indexUrl = if (repo.isStoreIndexUrl()) {
            repo
        } else {
            val repoJsonUrl = repo.removeSuffix("/")
                .removeSuffix("/index.min.json")
                .removeSuffix("/repo.json") + "/repo.json"
            try {
                val body = networkService.client.newCall(GET(repoJsonUrl)).awaitSuccess()
                    .use { it.body.string() }
                lenientJson.decodeFromString<LegacyRepoJson>(body).indexV2
            } catch (e: Throwable) {
                null
            } ?: return null
        }

        val store = decodeStoreBody<NetworkExtensionStore>(indexUrl)
        return store.extensionList?.extensions
            ?: store.extensionListUrl?.let {
                decodeStoreBody<NetworkExtensionStore.ExtensionList>(it).extensions
            }
            ?: emptyList()
    }

    @OptIn(ExperimentalSerializationApi::class)
    private suspend inline fun <reified T> decodeStoreBody(url: String): T {
        var bytes = networkService.client.newCall(GET(url)).awaitSuccess()
            .use { it.body.bytes() }
        if (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
            bytes = GZIPInputStream(bytes.inputStream()).use { it.readBytes() }
        }
        return if (bytes.firstOrNull() == '{'.code.toByte()) {
            lenientJson.decodeFromString<T>(bytes.decodeToString())
        } else {
            ProtoBuf.decodeFromByteArray<T>(bytes)
        }
    }

    private fun String.isStoreIndexUrl(): Boolean {
        val path = substringBefore('?').removeSuffix("/")
        return path.endsWith(".pb") || path.endsWith(".pb.gz")
    }

    private fun NetworkExtensionStore.Extension.libVersion(): Double =
        extensionLib.toDoubleOrNull() ?: 0.0

    private fun List<NetworkExtensionStore.Extension>.toMangaStoreExtensions(repository: String): List<MangaExtension.Available> {
        return this
            .filter {
                val libVersion = it.libVersion()
                libVersion >= ExtensionLoader.MANGA_LIB_VERSION_MIN && libVersion <= ExtensionLoader.MANGA_LIB_VERSION_MAX
            }
            .map {
                MangaExtension.Available(
                    name = it.name.substringAfter("Tachiyomi: "),
                    pkgName = it.packageName,
                    versionName = it.versionName,
                    versionCode = it.versionCode,
                    libVersion = it.libVersion(),
                    lang = it.lang,
                    isNsfw = it.isNsfw,
                    hasReadme = false,
                    hasChangelog = false,
                    sources = it.sources.map { source ->
                        AvailableMangaSources(source.id, source.language, source.name, source.homeUrl)
                    },
                    apkName = it.resources.apkUrl,
                    repository = repository,
                    iconUrl = it.resources.iconUrl,
                )
            }
    }

    private fun List<NetworkExtensionStore.Extension>.toAnimeStoreExtensions(repository: String): List<AnimeExtension.Available> {
        return this
            .filter {
                val libVersion = it.libVersion()
                libVersion >= ExtensionLoader.ANIME_LIB_VERSION_MIN && libVersion <= ExtensionLoader.ANIME_LIB_VERSION_MAX
            }
            .map {
                AnimeExtension.Available(
                    name = it.name.substringAfter("Aniyomi: "),
                    pkgName = it.packageName,
                    versionName = it.versionName,
                    versionCode = it.versionCode,
                    libVersion = it.libVersion(),
                    lang = it.lang,
                    isNsfw = it.isNsfw,
                    hasReadme = false,
                    hasChangelog = false,
                    sources = it.sources.map { source ->
                        AvailableAnimeSources(source.id, source.language, source.name, source.homeUrl)
                    },
                    apkName = it.resources.apkUrl,
                    repository = repository,
                    iconUrl = it.resources.iconUrl,
                )
            }
    }

    private fun fallbackRepoUrl(repoUrl: String): String? {
        var fallbackRepoUrl = "https://gcore.jsdelivr.net/gh/"
        val strippedRepoUrl = repoUrl
            .removePrefix("https://")
            .removePrefix("http://")
            .removeSuffix("/")
            .removeSuffix("/index.min.json")
            .removeSuffix("/plugins.min.json")
        val repoUrlParts = strippedRepoUrl.split("/")
        if (repoUrlParts.size < 3) {
            return null
        }
        val repoOwner = repoUrlParts[1]
        val repoName = repoUrlParts[2]
        fallbackRepoUrl += "$repoOwner/$repoName"
        val repoBranch = if (repoUrlParts.size > 3) {
            repoUrlParts[3]
        } else {
            "main"
        }
        fallbackRepoUrl += "@$repoBranch"
        return fallbackRepoUrl
    }
}

@Serializable
private data class ExtensionJsonObject(
    val name: String,
    val pkg: String,
    val apk: String,
    val lang: String,
    val code: Long,
    val version: String,
    val nsfw: Int,
    val hasReadme: Int = 0,
    val hasChangelog: Int = 0,
    val sources: List<ExtensionSourceJsonObject>?,
)

@Serializable
private data class ExtensionSourceJsonObject(
    val id: Long,
    val lang: String,
    val name: String,
    val baseUrl: String,
)

private fun ExtensionJsonObject.extractLibVersion(): Double {
    return version.substringBeforeLast('.').toDouble()
}
