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
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch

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
        // Only this screen writes these, so there's no need to reload them later.
        state = SettingsState(rules = store.loadRules(), prefs = store.loadPreferences())
        setContent { AppTheme { App() } }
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
    private fun App() {
        var draft by rememberSaveable(stateSaver = draftSaver) { mutableStateOf<Draft?>(null) }
        val saved = rememberSaveableStateHolder()
        val snackbar = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        val visible = visibleTargets(state.targets, state.prefs.hiddenTargets)

        AnimatedContent(draft, contentKey = { it != null }, label = "screen") { d ->
            if (d == null) {
                saved.SaveableStateProvider("settings") { SettingsScreen(visible, snackbar) { draft = it } }
            } else RuleEditor(
                d,
                state.targets,
                visible,
                // The editor can still be tapped while it animates away, hence the draft checks.
                onSave = { r ->
                    if (draft != null) setRules(if (d.index == null) state.rules + r else state.rules.mapIndexed { i, old -> if (i == d.index) r else old })
                    draft = null
                },
                onDelete = {
                    val i = d.index
                    if (draft != null && i != null) {
                        val removed = state.rules[i]
                        setRules(state.rules - removed)
                        scope.launch {
                            if (snackbar.showSnackbar("Rule deleted", "Undo", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                                setRules(state.rules.toMutableList().apply { add(i.coerceAtMost(size), removed) })
                            }
                        }
                    }
                    draft = null
                },
                onClose = { draft = null },
            )
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun SettingsScreen(visible: List<Target>, snackbar: SnackbarHostState, onEdit: (Draft) -> Unit) {
        val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
        Page(
            topBar = { LargeFlexibleTopAppBar(title = { Text("Interchange") }, colors = pageBarColors(), scrollBehavior = scroll) },
            modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
            snackbarHost = { SnackbarHost(snackbar) },
        ) {
            DefaultBrowser()

            Heading("Rules")
            Rules(visible, onEdit)
            Note("The first enabled rule that matches decides where a link opens. To get the chooser anyway, share the link to Interchange.")

            Heading("Other links")
            OtherLinks(visible)

            Heading("Browsers in the chooser")
            Browsers()

            Heading("Try a link")
            TryLink()
        }
    }

    @Composable
    private fun DefaultBrowser() {
        val request = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            state = state.copy(isDefault = roles.isRoleHeld(RoleManager.ROLE_BROWSER))
        }
        val openSettings = { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
        if (state.isDefault) {
            SegmentedListItem(
                onClick = openSettings,
                shapes = ListItemDefaults.segmentedShapes(0, 1),
                supportingContent = { Text("Interchange") },
            ) { Text("Default browser") }
        } else Card(
            Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Links only come here once Interchange is your default browser.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { request.launch(roles.createRequestRoleIntent(RoleManager.ROLE_BROWSER)) }) { Text("Set as default") }
                    // Android stops showing the request dialog after it has been declined.
                    TextButton(
                        onClick = openSettings,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onPrimaryContainer),
                    ) { Text("Default app settings") }
                }
            }
        }
    }

    @Composable
    private fun Rules(visible: List<Target>, onEdit: (Draft) -> Unit) {
        // Reordered while dragging, saved when the finger lifts.
        var order by remember(state.rules) { mutableStateOf(state.rules) }
        var dragged by remember { mutableStateOf<String?>(null) }
        var offset by remember { mutableFloatStateOf(0f) }
        val heights = remember { mutableStateMapOf<String, Int>() }
        val gap = with(LocalDensity.current) { ListItemDefaults.SegmentedGap.toPx() }
        val source = state.lastSource
        val count = order.size + if (source == null) 1 else 2
        val newTarget = visible.firstOrNull()?.id ?: CHOOSER_TARGET

        fun moved(from: Int, to: Int) = order.toMutableList().apply { add(to, removeAt(from)) }
        fun drag(id: String, delta: Float) {
            offset += delta
            val i = order.indexOfFirst { it.id == id }
            val to = if (offset > 0) i + 1 else i - 1
            val step = (heights[order.getOrNull(to)?.id] ?: return) + gap
            if (kotlin.math.abs(offset) > step / 2) {
                order = moved(i, to)
                offset -= if (to > i) step else -step
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            order.forEachIndexed { i, rule ->
                key(rule.id) {
                    val handle = Modifier.draggable(
                        rememberDraggableState { drag(rule.id, it) },
                        Orientation.Vertical,
                        startDragImmediately = true,
                        onDragStarted = { dragged = rule.id; offset = 0f },
                        onDragStopped = { dragged = null; setRules(order) },
                    )
                    val held = dragged == rule.id
                    RuleRow(
                        rule, i, count,
                        Modifier
                            .onSizeChanged { heights[rule.id] = it.height }
                            .zIndex(if (held) 1f else 0f)
                            .graphicsLayer { translationY = if (dragged == rule.id) offset else 0f }
                            .semantics {
                                customActions = buildList {
                                    if (i > 0) add(CustomAccessibilityAction("Move up") { setRules(moved(i, i - 1)); true })
                                    if (i < order.lastIndex) add(CustomAccessibilityAction("Move down") { setRules(moved(i, i + 1)); true })
                                }
                            },
                        handle.takeIf { order.size > 1 },
                        held,
                    ) { onEdit(Draft(i, rule)) }
                }
            }
            SegmentedListItem(
                onClick = { onEdit(Draft(null, Rule(target = newTarget))) },
                shapes = ListItemDefaults.segmentedShapes(order.size, count),
                leadingContent = { Icon(painterResource(R.drawable.ic_add), null) },
                supportingContent = if (order.isEmpty()) ({ Text("No rules yet") }) else null,
                verticalAlignment = Alignment.CenterVertically,
            ) { Text("Add rule") }
            source?.let { (id, name) ->
                SegmentedListItem(
                    onClick = { onEdit(Draft(null, Rule(Field.SOURCE_APP, Op.EQUALS, id, newTarget))) },
                    shapes = ListItemDefaults.segmentedShapes(count - 1, count),
                    leadingContent = { AppIcon(id, 24) },
                    supportingContent = { Text("Your last link came from this app") },
                    verticalAlignment = Alignment.CenterVertically,
                ) { Text("Add rule for $name") }
            }
        }
    }

    @Composable
    private fun RuleRow(rule: Rule, index: Int, count: Int, modifier: Modifier, handle: Modifier?, held: Boolean, onEdit: () -> Unit) {
        val target = state.targets.firstOrNull { it.id == rule.target }
        val broken = target == null && rule.target != CHOOSER_TARGET
        val condition = "${rule.field.label} ${rule.op.label(rule.field)} ${rule.value}"
        val private = target?.privateMode?.label?.takeIf { rule.privateWindow }?.let { " (${it.lowercase()})" }.orEmpty()
        SegmentedListItem(
            onClick = onEdit,
            shapes = ListItemDefaults.segmentedShapes(index, count),
            modifier = modifier,
            // For TalkBack, reordering is in the row's actions instead.
            leadingContent = handle?.let {
                { Box(Modifier.size(24.dp).requiredSize(48.dp).then(it), Alignment.Center) { Icon(painterResource(R.drawable.ic_drag_indicator), null) } }
            },
            trailingContent = {
                Switch(
                    checked = rule.enabled,
                    onCheckedChange = { on -> setRules(state.rules.map { if (it.id == rule.id) it.copy(enabled = on) else it }) },
                    modifier = Modifier.semantics { contentDescription = condition },
                )
            },
            supportingContent = {
                Column {
                    Text(targetTitle(rule.target, state.targets) + private)
                    if (broken) Text("This browser is missing, so the rule is skipped.", color = MaterialTheme.colorScheme.error)
                    rule.regexError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            verticalAlignment = Alignment.CenterVertically,
            colors = if (held) ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest)
            else ListItemDefaults.segmentedColors(),
        ) { Text(condition) }
    }

    @Composable
    private fun OtherLinks(visible: List<Target>) {
        val prefs = state.prefs
        val selected = prefs.fallbackTarget ?: CHOOSER_TARGET
        val privateLabel = state.targets.firstOrNull { it.id == selected }?.privateMode?.label
        val count = if (privateLabel == null) 2 else 3
        var choosing by rememberSaveable { mutableStateOf(false) }

        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            SegmentedListItem(
                onClick = { choosing = true },
                shapes = ListItemDefaults.segmentedShapes(0, count),
                supportingContent = { Text(targetTitle(selected, state.targets)) },
            ) { Text("Links that match no rule") }
            privateLabel?.let { label ->
                SwitchRow(label, prefs.fallbackPrivate, shapes = ListItemDefaults.segmentedShapes(1, count)) {
                    setPrefs(prefs.copy(fallbackPrivate = it))
                }
            }
            SwitchRow(
                "Remove tracking parameters",
                prefs.cleanTracking,
                shapes = ListItemDefaults.segmentedShapes(count - 1, count),
                supporting = "utm_*, fbclid, gclid and similar, before rules run and the link opens",
            ) { setPrefs(prefs.copy(cleanTracking = it)) }
        }

        if (choosing) AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text("Links that match no rule") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    TargetChoices(selected, state.targets, visible) { id ->
                        setPrefs(prefs.copy(fallbackTarget = id.takeIf { it != CHOOSER_TARGET }))
                        choosing = false
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosing = false }) { Text("Cancel") } },
        )
    }

    @Composable
    private fun Browsers() {
        val hidden = state.prefs.hiddenTargets
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            state.targets.forEachIndexed { i, t ->
                SwitchRow(
                    t.title,
                    t.id !in hidden,
                    shapes = ListItemDefaults.segmentedShapes(i, state.targets.size),
                    leading = { AppIcon(t.id) },
                ) { on -> setPrefs(state.prefs.copy(hiddenTargets = if (on) hidden - t.id else hidden + t.id)) }
            }
        }
        Note("Rules that already point at a hidden browser keep working.")
    }

    @Composable
    private fun TryLink() {
        val text = rememberTextFieldState()
        val from = rememberTextFieldState()
        val result = tryLink(text.text.toString().trim(), from.text.toString().trim())
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                state = text,
                modifier = Modifier.fillMaxWidth().aboveKeyboard(),
                label = { Text("URL") },
                supportingText = { Text(result ?: "Shows where it would open", Modifier.semantics { liveRegion = LiveRegionMode.Polite }) },
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = literalKeyboard.copy(imeAction = ImeAction.Next),
            )
            OutlinedTextField(
                state = from,
                modifier = Modifier.fillMaxWidth().aboveKeyboard(),
                label = { Text("From app (optional)") },
                placeholder = { Text(Field.SOURCE_APP.placeholder) },
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = literalKeyboard,
            )
        }
    }

    private fun tryLink(text: String, from: String): String? {
        if (text.isEmpty()) return null
        var url = LinkUrl(if ("://" in text) text else "https://$text")
        if (state.prefs.cleanTracking) url = cleanTracking(url)
        val source = from.ifEmpty { null }
        val name = state.lastSource?.takeIf { it.first == source }?.second
        val result = decide(state.rules, LinkContext(url, source, name ?: source), state.targets, state.prefs.fallbackTarget, state.prefs.fallbackPrivate)
        val by = result.rule?.let { "Rule ${it + 1}" }
        return when (result) {
            is Decision.Open -> "${by ?: "No match"}, opens in ${result.target.title}" +
                if (result.private) " (${result.target.privateMode.label?.lowercase()})" else ""
            is Decision.Chooser -> "${by ?: "No match"}, shows the chooser"
        }
    }
}

@Composable
private fun Note(text: String) = Text(
    text,
    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)
