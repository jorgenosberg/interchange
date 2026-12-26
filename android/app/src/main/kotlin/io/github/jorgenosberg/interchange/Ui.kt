package io.github.jorgenosberg.interchange

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val colors = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors, content = content)
}

/** The browser's icon, or blank space if it's gone. Decorative: the name is always next to it. */
@Composable
fun AppIcon(id: String, size: Int = 32) {
    val context = LocalContext.current
    val bitmap = remember(id) {
        appIcon(context, id)?.let { icon ->
            val b = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
            icon.setBounds(0, 0, 128, 128)
            icon.draw(Canvas(b))
            b.asImageBitmap()
        }
    }
    if (bitmap == null) Spacer(Modifier.size(size.dp)) else Image(bitmap, contentDescription = null, Modifier.size(size.dp))
}
