package com.awd.huaface.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.awd.huaface.data.model.ScreenShape
import com.awd.huaface.data.model.WatchfaceSourceType
import com.awd.huaface.ui.i18n.tr

/**
 * Localized screen-shape label. The raw [ScreenShape.label] is Indonesian
 * only, so UI must go through this mapping instead of showing it directly.
 */
@Composable
fun screenShapeLabel(shape: ScreenShape): String = when (shape) {
    ScreenShape.ROUND -> tr("Bulat", "Round")
    ScreenShape.ROUNDED_SQUARE -> tr("Kotak", "Square")
    ScreenShape.BAND_CAPSULE -> tr("Persegi Panjang", "Rectangle")
}

/**
 * Localized watchface-source label. The raw [WatchfaceSourceType.label] is
 * Indonesian only, so UI must go through this mapping instead.
 */
@Composable
fun watchfaceSourceTypeLabel(sourceType: WatchfaceSourceType): String = when (sourceType) {
    WatchfaceSourceType.BUILT_IN -> tr("Bawaan", "Built-in")
    WatchfaceSourceType.LOCAL_UPLOAD -> tr("Upload", "Upload")
    WatchfaceSourceType.SHARED -> tr("Share", "Shared")
    WatchfaceSourceType.STORE -> tr("Store", "Store")
    WatchfaceSourceType.EDITED -> tr("Editan", "Edited")
}

@Composable
fun StatusBadge(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    Surface(
        modifier = modifier,
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(999.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(13.dp)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = color,
                maxLines = 1
            )
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        androidx.compose.foundation.layout.Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (trailing != null) {
            trailing()
        }
    }
}

@Composable
fun ColorDot(
    color: Color,
    selected: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(if (selected) 30.dp else 26.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) color.copy(alpha = 0.3f) else Color.Transparent),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(color)
        )
    }
}
