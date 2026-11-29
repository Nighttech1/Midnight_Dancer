package com.midnightdancer.app.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.midnightdancer.app.R
import com.midnightdancer.app.ui.elements.AtelierColors
import com.midnightdancer.app.ui.theme.MdFonts

@Composable
internal fun CatalogTrashButton(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(
            imageVector = Icons.Filled.Delete,
            contentDescription = label,
            tint = AtelierColors.Flame.copy(alpha = if (enabled) 1f else 0.35f),
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
internal fun CatalogDeleteDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF12131A),
        title = { Text(title, color = Color.White, fontFamily = MdFonts.Display, fontWeight = FontWeight.Bold) },
        text = { Text(message, color = Color.White.copy(alpha = 0.75f), fontFamily = MdFonts.Display) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.catalog_delete), color = AtelierColors.Flame, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.catalog_delete_cancel), color = Color.White.copy(alpha = 0.75f))
            }
        },
    )
}
