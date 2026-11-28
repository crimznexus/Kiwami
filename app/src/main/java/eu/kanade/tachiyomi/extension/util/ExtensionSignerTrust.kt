package eu.kanade.tachiyomi.extension.util

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import eu.kanade.tachiyomi.util.lang.Hash

internal object ExtensionSignerTrust {
    private const val STORE = "kiwami.extension_signers"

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
        return preferences(context).getString(info.packageName, null) == fingerprint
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
}
