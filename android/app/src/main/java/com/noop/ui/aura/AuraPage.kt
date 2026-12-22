package com.noop.ui.aura

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noop.ui.NoopType
import com.noop.ui.Palette
import com.noop.ui.ScreenScaffold
import fitness.ui.R as FitR

/** FORK: a page of the look (FC-013): the glow, a round back button, the title and anything on the right. */
@Composable
internal fun AuraPage(
    title: String,
    onBack: () -> Unit,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    titleContent: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    ScreenScaffold(title = null, topPadding = 10.dp, topBackground = { AuraGlowBackdrop() }) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            AuraRoundButton(Icons.AutoMirrored.Filled.ArrowBack, stringResource(FitR.string.fitness_back), size = 42.dp, onClick = onBack)
            Spacer(Modifier.width(13.dp))
            if (titleContent != null) {
                titleContent()
            } else {
                Text(title, style = AuraType.title(22f), color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
            trailing?.invoke(this)
        }
        content()
    }
}

/** Two or three choices in one capsule; the picked one is white, as on the Timeline header. */
@Composable
internal fun <T> AuraSegmented(options: List<Pair<T, String>>, selected: T, modifier: Modifier = Modifier, onPick: (T) -> Unit) {
    Row(
        modifier
            .clip(CircleShape)
            .background(Palette.textPrimary.copy(alpha = 0.07f))
            .border(1.dp, Palette.textPrimary.copy(alpha = 0.05f), CircleShape)
            .padding(3.dp),
    ) {
        options.forEach { (value, label) ->
            val isOn = value == selected
            Text(
                label,
                style = NoopType.subhead.copy(fontWeight = if (isOn) FontWeight.SemiBold else FontWeight.Medium),
                color = if (isOn) Palette.surfaceBase else Palette.textSecondary,
                maxLines = 1,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (isOn) Palette.textPrimary else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable(role = Role.Tab) { onPick(value) }
                    .semantics { this.selected = isOn }
                    .padding(horizontal = 14.dp, vertical = 9.dp),
            )
        }
    }
}
