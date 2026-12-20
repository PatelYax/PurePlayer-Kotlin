package com.pureplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pureplayer.theme.PurePlayerColors

data class MkvRepairDialogState(
    val visible: Boolean = false,
    val uri: String = "",
    val format: String = "mkv",
    val replaceInPlace: Boolean = true,
    val repairing: Boolean = false,
    val error: String? = null,
)

/**
 * Port of `MkvRepairModal` from `useMkvSeekFixer.tsx`.
 */
@Composable
fun MkvRepairModal(
    state: MkvRepairDialogState,
    onConfirm: () -> Unit,
    onSkip: () -> Unit,
    onToggleReplaceInPlace: () -> Unit,
) {
    if (!state.visible) return
    val colors = PurePlayerColors.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.78f))
            .clickable(enabled = false, onClick = {}),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 300.dp, max = 440.dp)
                .fillMaxWidth(0.88f)
                .clip(RoundedCornerShape(16.dp))
                .background(colors.surface)
                .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Optimize ${state.format.uppercase()} for Seeking",
                color = colors.text,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "This video's seek index is at the end of the file, which can make timeline scrubbing slow. Repairing patches the 14-byte header in milliseconds.",
                color = colors.muted,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !state.repairing, onClick = onToggleReplaceInPlace),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = state.replaceInPlace,
                    onCheckedChange = { if (!state.repairing) onToggleReplaceInPlace() },
                    colors = CheckboxDefaults.colors(
                        checkedColor = colors.primary,
                        uncheckedColor = colors.border,
                    ),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Repair in-place (recommended, no duplicate file)",
                    color = colors.text,
                    fontSize = 13.sp,
                )
            }

            if (!state.error.isNullOrBlank()) {
                Text(
                    text = state.error,
                    color = colors.error,
                    fontSize = 13.sp,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.field)
                        .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                        .clickable(enabled = !state.repairing, onClick = onSkip)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Play as-is", color = colors.muted, fontWeight = FontWeight.SemiBold)
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.primary)
                        .clickable(enabled = !state.repairing, onClick = onConfirm)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (state.repairing) "Repairing..." else "Repair & Play",
                        color = colors.text,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}
