package io.github.jorgenosberg.interchange

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Receives links: opens them by rule, or shows the chooser. */
class LinkActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        route(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        route(intent) // the referrer is only the new sender's during this call
    }

    private fun route(intent: Intent) {
        val shared = intent.action == Intent.ACTION_SEND
        val text = if (shared) intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.let { firstLink(it.toString()) } else intent.dataString
        var url = text?.let(::LinkUrl)
        if (url == null || url.scheme.lowercase() !in listOf("http", "https")) return fail("No web link found")

        val store = Store(this)
        val prefs = store.loadPreferences()
        if (prefs.cleanTracking) url = cleanTracking(url)

        val targets = loadTargets(this)
        if (targets.isEmpty()) return fail("No browser found")

        // Best effort: an app can leave this out or fake it.
        val source = referrer?.takeIf { it.scheme == "android-app" }?.host?.takeIf { it != packageName }
        val name = source?.let {
            runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(it, 0)).toString() }.getOrNull()
        }
        if (source != null && !shared) store.rememberSource(source, name)

        // Sharing a link to Interchange is how to get the chooser despite the rules.
        if (!shared) {
            val ctx = LinkContext(url, source, name)
            val d = decide(store.loadRules(), ctx, targets, prefs.fallbackTarget, prefs.fallbackPrivate)
            if (d is Decision.Open && openLink(this, d.target, url, d.private)) return finish()
        }

        val link = url
        val visible = visibleTargets(targets, prefs.hiddenTargets)
        setContent {
            AppTheme {
                key(link) {
                    Chooser(link, visible, onDismiss = ::finish) { target, private ->
                        if (openLink(this, target, link, private)) finish()
                        else Toast.makeText(this, "Couldn't open ${target.title}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun fail(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        finish()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Chooser(url: LinkUrl, targets: List<Target>, onDismiss: () -> Unit, onPick: (Target, Boolean) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text(
                url.host.ifEmpty { url.raw },
                Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
            for (t in targets) {
                ListItem(
                    headlineContent = { Text(t.title) },
                    leadingContent = { AppIcon(t.id) },
                    trailingContent = t.privateMode.label?.let { label ->
                        { TextButton(onClick = { onPick(t, true) }) { Text(label) } }
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { onPick(t, false) }.padding(horizontal = 8.dp),
                )
            }
        }
    }
}
