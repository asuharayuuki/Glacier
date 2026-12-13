package app.glacier.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.glacier.iconpack.IconLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The icon of [packageName], or null while it loads. Icons already in memory (the usual case
 * while scrolling) are returned at once, without starting a coroutine.
 */
@Composable
fun rememberAppIcon(packageName: String, iconPack: String?): ImageBitmap? {
    val context = LocalContext.current
    val cached = remember(packageName, iconPack) { IconLoader.cached(packageName, iconPack)?.asImageBitmap() }
    if (cached != null) return cached
    var loaded by remember(packageName, iconPack) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(packageName, iconPack) {
        loaded = withContext(Dispatchers.IO) { IconLoader.load(context, packageName, iconPack) }?.asImageBitmap()
    }
    return loaded
}

/**
 * App icon; frozen apps keep their normal colors and get a snowflake badge.
 */
@Composable
fun AppIcon(
    packageName: String,
    iconPack: String?,
    frozen: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
) {
    val bitmap = rememberAppIcon(packageName, iconPack)
    Box(modifier.size(size)) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = null,
                modifier = Modifier.size(size),
            )
        } else {
            Icon(
                Icons.Outlined.Android,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(size).padding(size / 6),
            )
        }
        if (frozen) {
            val badge = size * 0.42f
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(badge)
                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape)
                    .border(1.5.dp, MaterialTheme.colorScheme.surface, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.AcUnit,
                    contentDescription = "凍結中",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(badge * 0.68f),
                )
            }
        }
    }
}
