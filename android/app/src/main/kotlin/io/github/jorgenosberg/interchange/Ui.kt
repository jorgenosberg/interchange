package io.github.jorgenosberg.interchange

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val colors = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> expressiveLightColorScheme()
    }
    MaterialExpressiveTheme(colorScheme = colors, content = content)
}

fun iconBitmap(context: Context, id: String): ImageBitmap? = appIcon(context, id)?.let { icon ->
    val b = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
    icon.setBounds(0, 0, 128, 128)
    icon.draw(Canvas(b))
    b.asImageBitmap()
}

/** The app's icon, or blank space if it's gone. Decorative: the name is always next to it. */
@Composable
fun AppIcon(id: String, size: Int = 32) {
    val context = LocalContext.current
    val bitmap = remember(id) { iconBitmap(context, id) }
    if (bitmap == null) Spacer(Modifier.size(size.dp)) else Image(bitmap, contentDescription = null, Modifier.size(size.dp))
}

/** A scrolling screen of settings groups: keeps clear of the keyboard and doesn't stretch on wide screens. */
@Composable
fun Page(
    topBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHost: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    Scaffold(
        modifier,
        topBar = topBar,
        snackbarHost = snackbarHost,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentWindowInsets = bars,
    ) { insets ->
        Box(
            // Shrinks for the keyboard, but scrolls behind the navigation bar.
            Modifier
                .fillMaxSize()
                .padding(top = insets.calculateTopPadding())
                .windowInsetsPadding(bars.only(WindowInsetsSides.Horizontal))
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = insets.calculateBottomPadding()),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 24.dp), content = content)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun pageBarColors() = TopAppBarDefaults.topAppBarColors(
    containerColor = MaterialTheme.colorScheme.surfaceContainer,
    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
)

/** Keeps a focused text field's border and helper text above the keyboard. On its own only the cursor line is. */
@Composable
fun Modifier.aboveKeyboard(): Modifier {
    val requester = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    if (focused) LaunchedEffect(Unit) {
        snapshotFlow { ime.getBottom(density) }.collectLatest { requester.bringIntoView() }
    }
    return bringIntoViewRequester(requester).onFocusChanged { focused = it.hasFocus }
}

fun Modifier.padTop() = padding(top = 12.dp)

@Composable
fun Heading(text: String) = Text(
    text,
    Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp).semantics { heading() },
    style = MaterialTheme.typography.titleSmall,
    color = MaterialTheme.colorScheme.primary,
)

/** The whole row toggles. Not the checkable list item: that one is announced as a checkbox. */
@Composable
fun SwitchRow(
    label: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    shapes: ListItemShapes = ListItemDefaults.segmentedShapes(0, 1),
    supporting: String? = null,
    leading: @Composable (() -> Unit)? = null,
    onChange: (Boolean) -> Unit,
) = SegmentedListItem(
    shapes = shapes,
    modifier = modifier.clip(shapes.shape).toggleable(checked, role = Role.Switch, onValueChange = onChange),
    leadingContent = leading,
    trailingContent = { Switch(checked, onCheckedChange = null) },
    supportingContent = supporting?.let { { Text(it) } },
    verticalAlignment = Alignment.CenterVertically,
) { Text(label) }
