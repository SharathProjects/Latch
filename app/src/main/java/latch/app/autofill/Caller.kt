package latch.app.autofill

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.SigningInfo
import latch.app.R
import latch.core.AppLink
import latch.core.Item
import latch.core.SiteMatch
import latch.core.Vault
import org.json.JSONObject
import java.security.MessageDigest

/** Who is asking for a login: a website in a browser we trust to name it, or an app identified by its signature. */
data class Caller(val site: String?, val app: AppLink?, val unknownBrowser: Boolean = false) {
    fun matches(vault: Vault): List<Item> = when {
        site != null -> SiteMatch.find(vault, site)
        app != null && !unknownBrowser -> SiteMatch.find(vault, app)
        else -> emptyList()
    }

    /** Remembers this caller on a login. An unknown browser is never remembered: it could show any website. */
    fun link(item: Item): Item = when {
        site != null -> if (item.sites.any { SiteMatch.matches(it, site) }) item else item.copy(sites = item.sites + site)
        app != null && !unknownBrowser -> if (app in item.apps) item else item.copy(apps = item.apps + app)
        else -> item
    }
}

object Callers {
    fun identify(context: Context, packageName: String, site: String?): Caller {
        val app = link(context, packageName)
        return when {
            site == null -> Caller(null, app)
            app != null && isBrowser(context, app) -> Caller(site, null)
            else -> Caller(null, app, unknownBrowser = isBrowserLike(context, packageName))
        }
    }

    fun allowlist(context: Context) = context.resources.openRawResource(R.raw.browsers).bufferedReader().use { it.readText() }

    /** Matches both the package name and its signing certificate against Google's published browser list. */
    fun isBrowser(context: Context, app: AppLink): Boolean {
        val apps = JSONObject(allowlist(context)).getJSONArray("apps")
        for (i in 0 until apps.length()) {
            val info = apps.getJSONObject(i).getJSONObject("info")
            if (info.getString("package_name") != app.packageName) continue
            val signatures = info.getJSONArray("signatures")
            for (s in 0 until signatures.length()) if (signatures.getJSONObject(s).getString("cert_fingerprint_sha256").replace(":", "").equals(app.certSha256, true)) return true
        }
        return false
    }

    /** An app that opens any web address is a browser, listed or not. */
    private fun isBrowserLike(context: Context, packageName: String): Boolean {
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com")).addCategory(android.content.Intent.CATEGORY_BROWSABLE)
        return context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL).any { it.activityInfo.packageName == packageName }
    }

    private fun link(context: Context, packageName: String) = try {
        certificate(context.packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo)?.let { AppLink(packageName, hex(it)) }
    } catch (e: PackageManager.NameNotFoundException) { null }

    /** SHA-256 of the current signing certificate. */
    fun certificate(info: SigningInfo?): ByteArray? = info?.apkContentsSigners?.firstOrNull()?.let { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()) }

    fun hex(b: ByteArray) = b.joinToString("") { "%02X".format(it) }
}
