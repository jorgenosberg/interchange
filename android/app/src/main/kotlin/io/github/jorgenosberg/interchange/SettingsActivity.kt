package io.github.jorgenosberg.interchange

import android.app.role.RoleManager
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

// Hosts, paths and package names: autocorrect would turn "acme.no" into "acme. no".
private val literal = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri)

private data class SettingsState(
    val rules: List<Rule> = emptyList(),
    val prefs: Preferences = Preferences(),
    val targets: List<Target> = emptyList(),
    val isDefault: Boolean = false,
    val lastSource: Pair<String, String>? = null,
)

class SettingsActivity : ComponentActivity() {
    private var state by mutableStateOf(SettingsState())
    private val store by lazy { Store(this) }
    private val roles by lazy { getSystemService(RoleManager::class.java) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Only this screen writes these. Reloading later would give rules new ids under an open editor.
        state = SettingsState(rules = store.loadRules(), prefs = store.loadPreferences())
        setContent { AppTheme { SettingsScreen() } }
    }

    // Browsers can be installed or removed, and links arrive, while we're in the background.
    override fun onResume() {
        super.onResume()
        state = state.copy(
            targets = loadTargets(this),
            isDefault = roles.isRoleHeld(RoleManager.ROLE_BROWSER),
            lastSource = store.lastSource,
        )
    }

    private fun setRules(rules: List<Rule>) {
        state = state.copy(rules = rules)
        store.saveRules(rules)
    }

    private fun setPrefs(prefs: Preferences) {
        state = state.copy(prefs = prefs)
        store.savePreferences(prefs)
    }

    @Composable
    private fun SettingsScreen() {
        // The rule being edited. A new one has an id that isn't in the list.
        var editing by remember { mutableStateOf<Rule?>(null) }
        val visible = visibleTargets(state.targets, state.prefs.hiddenTargets)

        Scaffold { insets ->
            Column(
                Modifier.fillMaxSize().padding(insets).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Interchange", style = MaterialTheme.typography.headlineMedium)
                DefaultBrowser()

                Heading("Rules")
                if (state.rules.isEmpty()) Note("No rules yet. Every link shows the chooser.")
                state.rules.forEachIndexed { i, rule -> RuleCard(i, rule) { editing = rule } }
                OutlinedButton(onClick = { editing = Rule(target = visible.firstOrNull()?.id ?: CHOOSER_TARGET) }) { Text("Add rule") }
                Note("The first enabled rule that matches decides where a link opens. To get the chooser anyway, share the link to Interchange.")

                state.lastSource?.let { (id, name) ->
                    Note("Your last link came from $name ($id). A source app rule can send everything from that app to one browser.")
                    TextButton(onClick = {
                        editing = Rule(Field.SOURCE_APP, Op.EQUALS, id, visible.firstOrNull()?.id ?: CHOOSER_TARGET)
                    }) { Text("Add rule for $name") }
                }

                OtherLinks(visible)
                TryLink()
                Browsers()
            }
        }

        editing?.let { rule ->
            val index = state.rules.indexOfFirst { it.id == rule.id }
            RuleEditor(
                initial = rule,
                visible = visible,
                onSave = { r -> setRules(if (index < 0) state.rules + r else state.rules.map { if (it.id == r.id) r else it }); editing = null },
                onDelete = if (index < 0) null else ({ setRules(state.rules - state.rules[index]); editing = null }),
                onCancel = { editing = null },
            )
        }
    }

    @Composable
    private fun DefaultBrowser() {
        val request = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            state = state.copy(isDefault = roles.isRoleHeld(RoleManager.ROLE_BROWSER))
        }
        if (state.isDefault) {
            Note("Interchange is your default browser.")
        } else {
            Text("Links only come here once Interchange is your default browser.")
            Button(onClick = { request.launch(roles.createRequestRoleIntent(RoleManager.ROLE_BROWSER)) }) { Text("Set as default") }
            // Android stops showing the request dialog after it has been declined.
            TextButton(onClick = { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }) {
                Text("Open default app settings")
            }
        }
    }

    @Composable
    private fun RuleCard(index: Int, rule: Rule, onEdit: () -> Unit) {
        val target = state.targets.firstOrNull { it.id == rule.target }
        val broken = target == null && rule.target != CHOOSER_TARGET
        val destination = when {
            rule.target == CHOOSER_TARGET -> "Show the chooser"
            target == null -> "${rule.target} (not installed)"
            rule.privateWindow && target.canPrivate -> "${target.title} (${target.privateMode.label?.lowercase()})"
            else -> target.title
        }
        fun move(to: Int) = setRules(state.rules.toMutableList().apply { add(to, removeAt(index)) })

        Card(Modifier.fillMaxWidth().clickable(onClickLabel = "Edit rule", onClick = onEdit)) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${rule.field.label} ${rule.op.label(rule.field)} ${rule.value}")
                    Text("→ $destination", style = MaterialTheme.typography.bodyMedium)
                    if (broken) Text("This browser is missing, so the rule is skipped.", color = MaterialTheme.colorScheme.error)
                    rule.regexError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
                Switch(
                    checked = rule.enabled,
                    onCheckedChange = { on -> setRules(state.rules.map { if (it.id == rule.id) it.copy(enabled = on) else it }) },
                    modifier = Modifier.semantics { contentDescription = "Rule ${index + 1} enabled" },
                )
            }
            if (state.rules.size > 1) Row(Modifier.padding(horizontal = 4.dp)) {
                TextButton(onClick = { move(index - 1) }, enabled = index > 0) { Text("Move up") }
                TextButton(onClick = { move(index + 1) }, enabled = index < state.rules.lastIndex) { Text("Move down") }
            }
        }
    }

    @Composable
    private fun RuleEditor(initial: Rule, visible: List<Target>, onSave: (Rule) -> Unit, onDelete: (() -> Unit)?, onCancel: () -> Unit) {
        var rule by remember(initial.id) { mutableStateOf(initial) }
        val current = state.targets.firstOrNull { it.id == rule.target }
        // A hidden or uninstalled browser stays listed while the rule points at it.
        val options = buildList {
            add(CHOOSER_TARGET to "Show the chooser")
            visible.forEach { add(it.id to it.title) }
            if (rule.target != CHOOSER_TARGET && none { it.first == rule.target }) add(rule.target to (current?.title ?: "${rule.target} (not installed)"))
        }

        AlertDialog(
            onDismissRequest = onCancel,
            title = { Text(if (onDelete == null) "Add rule" else "Edit rule") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Picker("Match", Field.entries.map { it to it.label }, rule.field) { f ->
                        val op = when {
                            rule.op in f.operators && rule.field.operators.size > 1 -> rule.op
                            f.operators.size == 1 -> f.operators[0]
                            else -> Op.CONTAINS
                        }
                        rule = rule.copy(field = f, op = op)
                    }
                    if (rule.field.operators.size > 1) {
                        Picker("Operator", rule.field.operators.map { it to it.label(rule.field) }, rule.op) { rule = rule.copy(op = it) }
                    }
                    OutlinedTextField(
                        value = rule.value,
                        onValueChange = { rule = rule.copy(value = it) },
                        label = { Text("${rule.field.label} ${rule.op.label(rule.field)}") },
                        placeholder = { Text(rule.field.placeholder) },
                        isError = rule.regexError != null,
                        supportingText = rule.regexError?.let { { Text(it) } },
                        singleLine = true,
                        keyboardOptions = literal,
                    )
                    Picker("Open in", options, rule.target) { rule = rule.copy(target = it) }
                    current?.privateMode?.label?.let { label ->
                        Toggle(label, rule.privateWindow) { rule = rule.copy(privateWindow = it) }
                    }
                    onDelete?.let { TextButton(onClick = it) { Text("Delete rule", color = MaterialTheme.colorScheme.error) } }
                }
            },
            confirmButton = {
                TextButton(onClick = { onSave(rule) }, enabled = rule.value.isNotBlank() && rule.regexError == null) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
        )
    }

    @Composable
    private fun OtherLinks(visible: List<Target>) {
        val prefs = state.prefs
        val fallback = state.targets.firstOrNull { it.id == prefs.fallbackTarget }
        val options = buildList<Pair<String?, String>> {
            add(null to "Show the chooser")
            visible.forEach { add(it.id to it.title) }
            prefs.fallbackTarget?.let { id -> if (none { it.first == id }) add(id to (fallback?.title ?: "$id (not installed)")) }
        }
        Heading("Other links")
        Picker("Links that match no rule", options, prefs.fallbackTarget) { setPrefs(prefs.copy(fallbackTarget = it)) }
        fallback?.privateMode?.label?.let { label ->
            Toggle("Open as: ${label.lowercase()}", prefs.fallbackPrivate) { setPrefs(prefs.copy(fallbackPrivate = it)) }
        }
        Toggle("Remove tracking parameters", prefs.cleanTracking) { setPrefs(prefs.copy(cleanTracking = it)) }
        Note("Strips utm_*, fbclid, gclid and similar parameters before rules run and before the link opens. Nothing else changes.")
    }

    @Composable
    private fun TryLink() {
        var text by rememberSaveable { mutableStateOf("") }
        var from by rememberSaveable { mutableStateOf("") }
        Heading("Try a link")
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("URL") }, singleLine = true, keyboardOptions = literal)
        OutlinedTextField(from, { from = it }, Modifier.fillMaxWidth(), label = { Text("From app (optional package name)") }, singleLine = true, keyboardOptions = literal)

        var link = text.trim()
        if (link.isEmpty()) return
        if ("://" !in link) link = "https://$link"
        var url = LinkUrl(link)
        if (state.prefs.cleanTracking) url = cleanTracking(url)
        val source = from.trim().ifEmpty { null }
        val name = state.lastSource?.takeIf { it.first == source }?.second
        val result = decide(state.rules, LinkContext(url, source, name ?: source), state.targets, state.prefs.fallbackTarget, state.prefs.fallbackPrivate)
        val by = result.rule?.let { "Rule ${it + 1}" }
        Text(
            when (result) {
                is Decision.Open -> "${by ?: "Fallback"}, opens in ${result.target.title}" +
                    if (result.private) " (${result.target.privateMode.label?.lowercase()})" else ""
                is Decision.Chooser -> by?.let { "$it, shows the chooser" } ?: "No match, shows the chooser"
            },
        )
    }

    @Composable
    private fun Browsers() {
        val hidden = state.prefs.hiddenTargets
        Heading("Browsers")
        for (t in state.targets) {
            val shown = t.id !in hidden
            Row(
                Modifier.fillMaxWidth().toggleable(shown, role = Role.Checkbox) { on ->
                    setPrefs(state.prefs.copy(hiddenTargets = if (on) hidden - t.id else hidden + t.id))
                },
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(shown, onCheckedChange = null)
                AppIcon(t.id, 28)
                Text(t.title, Modifier.padding(vertical = 14.dp))
            }
        }
        Note("Ticked ones are offered in the chooser and the rule menu. Rules that already point at an unticked one keep working.")
    }
}

@Composable
private fun Heading(text: String) =
    Text(text, Modifier.padding(top = 16.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)

@Composable
private fun Note(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
private fun <T> Picker(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Box {
            OutlinedButton(onClick = { open = true }, Modifier.fillMaxWidth()) {
                Text(options.firstOrNull { it.first == selected }?.second.orEmpty())
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for ((value, title) in options) {
                    DropdownMenuItem(text = { Text(title) }, onClick = { open = false; onSelect(value) })
                }
            }
        }
    }
}
