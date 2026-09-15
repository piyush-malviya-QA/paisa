package dev.piyush.paisa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.piyush.paisa.data.Brand

/**
 * The square that stands in for a service's logo.
 *
 * A recognised brand gets its own colour with the initial on top; anything else
 * falls back to a neutral tile, so an unknown payee looks deliberate rather than
 * broken. No image is loaded, bundled or fetched — see [dev.piyush.paisa.data.Brands]
 * for why.
 */
@Composable
fun BrandTile(name: String, brand: Brand?, size: Dp = 56.dp) {
    val container = brand?.let { Color(it.argb.toInt()) }
        ?: MaterialTheme.colorScheme.surfaceContainerHigh
    val tint = when {
        brand == null -> MaterialTheme.colorScheme.onSurfaceVariant
        // Netflix red takes white; Blinkit yellow needs black. Picking by the
        // container's own luminance keeps every tile legible without a second
        // colour in the registry for each brand.
        container.luminance() > 0.5f -> Color.Black
        else -> Color.White
    }
    val label = name.ifBlank { brand?.label.orEmpty() }

    // With nothing to take an initial from, Monogram would draw a literal "?", which
    // reads as an error rather than an empty field waiting to be filled.
    if (label.isBlank()) {
        Box(
            Modifier.size(size).clip(MaterialTheme.shapes.small).background(container),
            Alignment.Center
        ) {
            Icon(
                Icons.Default.Autorenew, null,
                Modifier.size(size * 0.45f),
                tint = tint
            )
        }
        return
    }

    Monogram(
        name = label,
        tint = tint,
        container = container,
        size = size,
        shape = MaterialTheme.shapes.small
    )
}
