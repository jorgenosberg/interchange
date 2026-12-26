package io.github.jorgenosberg.interchange

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

// Hosts, paths and package names: autocorrect would turn "acme.no" into "acme. no".
val literalKeyboard = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done)

/** A rule being added or edited. By position, since ids don't survive the screen being recreated. */
data class Draft(val index: Int?, val initial: Rule)

val draftSaver = Saver<Draft?, String>(
    save = { d -> d?.let { "${it.index ?: ""}\n${encodeRules(listOf(it.initial))}" } },
    restore = { Draft(it.substringBefore('\n').toIntOrNull(), decodeRules(it.substringAfter('\n')).first()) },
)
private val ruleSaver = Saver<Rule, String>({ encodeRules(listOf(it)) }, { decodeRules(it).first() })

/** Full-screen form. `targets` is every installed browser, `visible` the ones on offer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RuleEditor(
    draft: Draft,
    targets: List<Target>,
    visible: List<Target>,
    lastSource: String?,
    onSave: (Rule) -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
    // Keyed on the draft: opening another rule while this one animates away reuses this composition.
    var form by rememberSaveable(draft, stateSaver = ruleSaver) { mutableStateOf(draft.initial) }
    val value = rememberSaveable(draft, saver = TextFieldState.Saver) { TextFieldState(draft.initial.value) }
    val rule = form.copy(value = value.text.toString())
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val close = { if (rule.copy(id = "") == draft.initial.copy(id = "")) onClose() else confirmDiscard = true }
    BackHandler(onBack = close)

    Page(
        topBar = {
            TopAppBar(
                title = { Text(if (draft.index == null) "Add rule" else "Edit rule") },
                navigationIcon = { IconButton(onClick = close) { Icon(painterResource(R.drawable.ic_close), "Close") } },
                actions = {
                    TextButton(onClick = { onSave(rule) }, enabled = rule.value.isNotBlank() && rule.regexError == null) { Text("Save") }
                },
                colors = pageBarColors(),
            )
        },
    ) {
        Heading("When")
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Picker("Match", Field.entries.map { it to it.label }, rule.field) { f ->
                // An app picked from the list means nothing to the other fields, and the other way round.
                if ((f == Field.SOURCE_APP) != (rule.field == Field.SOURCE_APP)) value.clearText()
                val op = when {
                    f == Field.SOURCE_APP && rule.field != f -> Op.EQUALS
                    rule.op in f.operators && rule.field.operators.size > 1 -> rule.op
                    f.operators.size == 1 -> f.operators[0]
                    else -> Op.CONTAINS
                }
                form = form.copy(field = f, op = op)
            }
            if (rule.field.operators.size > 1) {
                Picker("Condition", rule.field.operators.map { it to it.label(rule.field) }, rule.op) { form = form.copy(op = it) }
            }
            val hint = rule.regexError ?: when (rule.field) {
                Field.DOMAIN -> "Includes its subdomains"
                Field.QUERY_PARAM -> "A name, or name=value"
                Field.SOURCE_APP -> "The app's name or package name"
                else -> null
            }
            if (rule.field == Field.SOURCE_APP && rule.op == Op.EQUALS) {
                AppField(rule.value, lastSource) { value.setTextAndPlaceCursorAtEnd(it) }
            } else OutlinedTextField(
                state = value,
                modifier = Modifier.fillMaxWidth().aboveKeyboard(),
                label = { Text(rule.field.label) },
                placeholder = { Text(rule.field.placeholder) },
                isError = rule.regexError != null,
                supportingText = hint?.let { { Text(it) } },
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = literalKeyboard,
            )
        }

        Heading("Open in")
        TargetChoices(rule.target, targets, visible) { form = form.copy(target = it) }
        targets.firstOrNull { it.id == rule.target }?.privateMode?.label?.let { label ->
            SwitchRow(label, rule.privateWindow, Modifier.padTop()) { form = form.copy(privateWindow = it) }
        }

        if (draft.index != null) {
            TextButton(onClick = onDelete, Modifier.padTop()) { Text("Delete rule", color = MaterialTheme.colorScheme.error) }
        }
    }

    if (confirmDiscard) AlertDialog(
        onDismissRequest = { confirmDiscard = false },
        title = { Text("Discard changes?") },
        confirmButton = { TextButton(onClick = { confirmDiscard = false; onClose() }) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep editing") } },
    )
}

/** Name for a rule or fallback target. */
fun targetTitle(id: String, targets: List<Target>): String =
    if (id == CHOOSER_TARGET) "Show the chooser" else targets.firstOrNull { it.id == id }?.title ?: "$id (not installed)"

/** The chooser and each browser, one of them picked. */
@Composable
fun TargetChoices(selected: String, targets: List<Target>, visible: List<Target>, onSelect: (String) -> Unit) {
    // A hidden or uninstalled browser stays listed while it's the one picked.
    val ids = (listOf(CHOOSER_TARGET) + visible.map { it.id } + selected).distinct()
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        ids.forEachIndexed { i, id ->
            SegmentedListItem(
                selected = id == selected,
                onClick = { onSelect(id) },
                shapes = ListItemDefaults.segmentedShapes(i, ids.size),
                leadingContent = { RadioButton(selected = id == selected, onClick = null) },
                trailingContent = if (id == CHOOSER_TARGET) null else ({ AppIcon(id) }),
                verticalAlignment = Alignment.CenterVertically,
            ) { Text(targetTitle(id, targets)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Picker(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }) {
        OutlinedTextField(
            value = options.firstOrNull { it.first == selected }?.second.orEmpty(),
            onValueChange = {},
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((value, title) in options) {
                DropdownMenuItem(
                    text = { Text(title) },
                    onClick = { open = false; onSelect(value) },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
        }
    }
}
