package io.github.jorgenosberg.interchange

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Row showing the picked app, which opens the picker. `value` is a package name, or whatever was typed. */
@Composable
fun AppField(value: String, lastSource: String?, onClear: (() -> Unit)? = null, onPick: (String) -> Unit) {
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf(false) }
    val title = remember(value) { appTitle(context, value) }
    SegmentedListItem(
        onClick = { open = true },
        shapes = ListItemDefaults.segmentedShapes(0, 1),
        leadingContent = if (title == null) null else ({ AppIcon(value) }),
        trailingContent = onClear?.takeIf { value.isNotEmpty() }?.let {
            { IconButton(onClick = it) { Icon(painterResource(R.drawable.ic_close), "Clear app") } }
        },
        supportingContent = if (title == null) null else ({ Text(value) }),
        verticalAlignment = Alignment.CenterVertically,
    ) { Text(title ?: value.ifEmpty { "Choose app" }) }

    if (open) AppPicker(lastSource, onDismiss = { open = false }) { open = false; onPick(it) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppPicker(lastSource: String?, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val context = LocalContext.current
    // Reading a few hundred names takes a moment.
    val apps by produceState<List<InstalledApp>?>(null) { value = withContext(Dispatchers.IO) { loadApps(context) } }
    val shared = remember(apps) { apps.orEmpty().groupingBy { it.title }.eachCount().filterValues { it > 1 }.keys }
    val search = rememberTextFieldState()
    val query = search.text.toString().trim()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
    ) {
        // Full height, so the sheet doesn't jump as the list gets shorter.
        Column(Modifier.fillMaxHeight()) {
            OutlinedTextField(
                state = search,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                label = { Text("Search apps") },
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = literalKeyboard.copy(imeAction = ImeAction.Search),
            )
            LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) {
                val all = apps ?: return@LazyColumn
                if (query.isEmpty() && lastSource != null) item("last") {
                    AppRow(lastSource, appTitle(context, lastSource) ?: lastSource, "Your last link came from this app", onPick)
                }
                items(
                    all.filter { query.isEmpty() || it.title.contains(query, ignoreCase = true) || it.id.contains(query, ignoreCase = true) },
                    key = { it.id },
                ) { AppRow(it.id, it.title, it.id.takeIf { _ -> it.title in shared }, onPick) }
                // Apps without a launcher icon aren't listed.
                if (query.isNotEmpty() && all.none { it.id == query }) item("typed") {
                    ListItem(
                        onClick = { onPick(query) },
                        supportingContent = { Text("Matches this exact app name or package name") },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    ) { Text("Use “$query”") }
                }
            }
        }
    }
}

@Composable
private fun AppRow(id: String, title: String, supporting: String?, onPick: (String) -> Unit) {
    val context = LocalContext.current
    // Off the main thread, unlike AppIcon, to keep scrolling smooth.
    val icon by produceState<ImageBitmap?>(null, id) { value = withContext(Dispatchers.IO) { iconBitmap(context, id) } }
    ListItem(
        onClick = { onPick(id) },
        leadingContent = { Box(Modifier.size(40.dp)) { icon?.let { Image(it, contentDescription = null, Modifier.size(40.dp)) } } },
        supportingContent = supporting?.let { { Text(it) } },
        verticalAlignment = Alignment.CenterVertically,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    ) { Text(title) }
}
