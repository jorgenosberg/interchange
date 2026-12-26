package io.github.jorgenosberg.interchange

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent

// These honor the "private_browsing_mode" extra (see IntentReceiverActivity in Firefox for Android).
private val firefoxPackages = setOf("org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.fenix")

/** Installed browsers, meaning apps that open any web link rather than particular sites or paths. */
fun loadTargets(context: Context): List<Target> {
    val pm = context.packageManager
    val mine = context.packageName.removeSuffix(".dev")
    fun handlers(scheme: String) = pm.queryIntentActivities(
        // No real host, so filters that name one can't match.
        Intent(Intent.ACTION_VIEW, Uri.parse("$scheme://example.invalid")).addCategory(Intent.CATEGORY_BROWSABLE),
        PackageManager.MATCH_ALL or PackageManager.GET_RESOLVED_FILTER,
    )
        // A path filter without a host is ignored by Android but shows the app isn't after every link.
        .filter { it.filter?.run { countDataAuthorities() == 0 && countDataPaths() == 0 } == true }
        .map { it.activityInfo }
    // Sign-in redirect catchers tend to claim only https; browsers take both.
    val http = handlers("http").map { it.packageName }.toSet()
    return handlers("https")
        .filter { it.packageName in http && it.packageName.removeSuffix(".dev") != mine }
        .distinctBy { it.packageName }
        .map {
            val id = it.packageName
            val mode = when {
                id in firefoxPackages -> PrivateMode.FIREFOX
                CustomTabsClient.isEphemeralBrowsingSupported(context, id) -> PrivateMode.EPHEMERAL
                else -> PrivateMode.NONE
            }
            Target(id, it.applicationInfo.loadLabel(pm).toString(), mode)
        }
        .sortedBy { it.title.lowercase() }
}

data class InstalledApp(val id: String, val title: String)

/** Apps with a launcher icon, which is all Android shows us without asking for more access. Slow. */
fun loadApps(context: Context): List<InstalledApp> {
    val pm = context.packageManager
    return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { it.activityInfo.applicationInfo }
        .distinctBy { it.packageName }
        .filter { it.packageName != context.packageName }
        .map { InstalledApp(it.packageName, it.loadLabel(pm).toString()) }
        .sortedBy { it.title.lowercase() }
}

/** Null when it isn't installed or visible to us. */
fun appTitle(context: Context, id: String): String? =
    runCatching { context.packageManager.run { getApplicationLabel(getApplicationInfo(id, 0)).toString() } }.getOrNull()

fun appIcon(context: Context, id: String): Drawable? =
    runCatching { context.packageManager.getApplicationIcon(id) }.getOrNull()

/** False when the browser couldn't be started. */
fun openLink(context: Context, target: Target, url: LinkUrl, private: Boolean): Boolean {
    // Android matches schemes case-sensitively, so "HTTPS://" needs lowering.
    val uri = Uri.parse(url.raw).normalizeScheme()
    // Its own task, so the page shows up in recents and isn't tied to our invisible one.
    val flags = Intent.FLAG_ACTIVITY_NEW_TASK
    return try {
        if (private && target.privateMode == PrivateMode.EPHEMERAL) {
            val tab = CustomTabsIntent.Builder().setEphemeralBrowsingEnabled(true).build()
            tab.intent.setPackage(target.id).addFlags(flags or Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
            tab.launchUrl(context, uri)
        } else {
            // A fresh intent: the one we received may carry Custom Tab extras.
            val intent = Intent(Intent.ACTION_VIEW, uri)
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .setPackage(target.id)
                .addFlags(flags)
            if (private && target.privateMode == PrivateMode.FIREFOX) intent.putExtra("private_browsing_mode", true)
            context.startActivity(intent)
        }
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }
}
