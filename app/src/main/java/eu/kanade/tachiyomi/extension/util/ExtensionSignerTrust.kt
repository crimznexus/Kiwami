package eu.kanade.tachiyomi.extension.util

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import ani.dantotsu.media.MediaType
import ani.dantotsu.settings.ExtensionRepos
import ani.dantotsu.settings.saving.PrefManager
import ani.dantotsu.settings.saving.PrefName
import eu.kanade.tachiyomi.util.lang.Hash

/**
 * Decides which extension APKs Kiwami will load code from. An extension is trusted when
 *
 * - its signing key was approved for that package under "Review extension signers", or
 * - it is signed with the key a repository the user added publishes in its `repo.json`
 *   (`meta.signingKeyFingerprint`), the same model Mihon uses. Adding the repository is the
 *   trust decision; removing it withdraws that trust again.
 */
internal object ExtensionSignerTrust {
    private const val STORE = "kiwami.extension_signers"
    private const val REPO_STORE = "kiwami.repo_signers"

    @Suppress("DEPRECATION")
    fun fingerprint(info: PackageInfo): String? {
        val signers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            info.signatures
        }
        return signers?.takeIf { it.isNotEmpty() }
            ?.map { Hash.sha256(it.toByteArray()) }?.sorted()?.joinToString(",")
    }

    fun allows(context: Context, info: PackageInfo): Boolean {
        val fingerprint = fingerprint(info) ?: return false
        return preferences(context).getString(info.packageName, null) == fingerprint ||
            trustedByRepository(context, fingerprint)
    }

    /** Whether a repository the user currently has publishes [fingerprint] as its signing key. */
    private fun trustedByRepository(context: Context, fingerprint: String): Boolean {
        if (',' in fingerprint) return false // Several signers: never matches a single repo key.
        val configured = configuredRepositories().mapTo(HashSet()) { ExtensionRepos.key(it) }
        return repoPreferences(context).all.any { (repo, key) -> repo in configured && key == fingerprint }
    }

    private fun configuredRepositories(): Set<String> =
        PrefManager.getVal<Set<String>>(PrefName.AnimeExtensionRepos) +
            PrefManager.getVal<Set<String>>(PrefName.MangaExtensionRepos) +
            PrefManager.getVal<Set<String>>(PrefName.NovelExtensionRepos)

    /**
     * Remembers the signing key [repository] publishes, so extensions signed with it load at the
     * next launch before the repository is fetched again. Returns true when it changed.
     */
    @SuppressLint("ApplySharedPref", "UseKtx")
    fun recordRepositorySigner(context: Context, repository: String, published: String?): Boolean {
        val fingerprint = published?.lowercase()?.filter { it in '0'..'9' || it in 'a'..'f' }
            ?.takeIf { it.length == 64 } ?: return false
        val key = ExtensionRepos.key(repository)
        val prefs = repoPreferences(context)
        if (prefs.getString(key, null) == fingerprint) return false
        return prefs.edit().putString(key, fingerprint).commit()
    }

    /** Installed [type] extensions that are trusted now but are not in [loaded]. */
    fun trustedButNotLoaded(context: Context, type: MediaType, loaded: Set<String>): List<String> =
        try {
            context.packageManager.getInstalledPackages(ExtensionLoader.PACKAGE_FLAGS)
                .filter {
                    it.packageName !in loaded &&
                        ExtensionLoader.isPackageAnExtension(type, it) &&
                        allows(context, it)
                }
                .map { it.packageName }
        } catch (e: Exception) {
            emptyList()
        }

    // Persist the approval before allowing the loader to execute APK code.
    @SuppressLint("ApplySharedPref", "UseKtx")
    @Suppress("DEPRECATION")
    fun approve(context: Context, packageName: String, reviewedFingerprint: String): Boolean {
        val current = try {
            context.packageManager.getPackageInfo(packageName, ExtensionLoader.PACKAGE_FLAGS)
        } catch (_: PackageManager.NameNotFoundException) {
            return false
        }
        if (!ExtensionLoader.isExtension(current) || fingerprint(current) != reviewedFingerprint) return false
        return preferences(context).edit().putString(packageName, reviewedFingerprint).commit()
    }

    private fun preferences(context: Context) =
        context.getSharedPreferences(STORE, Context.MODE_PRIVATE)

    private fun repoPreferences(context: Context) =
        context.getSharedPreferences(REPO_STORE, Context.MODE_PRIVATE)
}
