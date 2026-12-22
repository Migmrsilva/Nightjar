package com.noop.ui.aura

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noop.ui.NoopType
import com.noop.ui.Palette
import fitness.ui.R as FitR

/** A page outside Settings that the search can open: its name and the group it lives in. */
data class SearchPage(val icon: ImageVector, val title: String, val group: String, val onOpen: () -> Unit)

/**
 * FORK: find a setting by a word (docs/FORK_CHANGES.md, FC-013). While there is a query, a SettingsCard that does not
 * match steps aside, so the result is the real control and not a link to it.
 */
internal object SettingsSearch {
    var query by mutableStateOf("")

    val active: Boolean get() = query.isNotBlank()

    /** Words people look for that a card does not say in its title or text, by the card's English title. */
    private val also = mapOf(
        "profile" to "age birthday sex height weight waist heart rate zones max hr steps",
        "units" to "metric imperial km miles kg pounds celsius fahrenheit effort scale clock 24",
        "appearance" to "accent today orb ring rings glow dials classic style theme dark light system cards transparency sky colour color widget animation motion charts",
        "bottom bar" to "tabs navigation size hide glass coach",
        "strap" to "bluetooth pair connect scan battery background hrv sync broadcast whoop model",
        "health & wellness" to "illness cycle stress nap strain caffeine alcohol hydration",
        "charge" to "recovery baseline recalibrate hrv",
        "backup & restore" to "export import file move phone",
        "automatic backups" to "schedule folder export",
        "about" to "version update licence license credits what's new help",
        "diagnostics" to "export raw sensor log",
        "test centre" to "debug log report bug",
    )

    /** Every word typed has to be somewhere in the card. */
    fun matches(query: String, title: String, blurb: String): Boolean {
        val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val text = "$title $blurb ${also[title.lowercase()].orEmpty()}".lowercase()
        return words.all { it in text }
    }

    fun shows(title: String, blurb: String): Boolean = !active || matches(query, title, blurb)
}

/** The search field and, while searching, the matching pages with the way to them. */
@Composable
internal fun AuraSettingsSearch(pages: List<SearchPage>) {
    DisposableEffect(Unit) { onDispose { SettingsSearch.query = "" } }
    val hint = stringResource(FitR.string.aura_search_settings)
    BasicTextField(
        value = SettingsSearch.query,
        onValueChange = { SettingsSearch.query = it },
        textStyle = NoopType.body.copy(color = Palette.textPrimary),
        cursorBrush = SolidColor(Palette.accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        singleLine = true,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
        decorationBox = { field ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clip(CircleShape)
                    .background(Palette.surfaceRaised)
                    .border(1.dp, Palette.textPrimary.copy(alpha = 0.06f), CircleShape)
                    .padding(start = 18.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = Palette.textTertiary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f)) {
                    if (SettingsSearch.query.isEmpty()) Text(hint, style = NoopType.body, color = Palette.textTertiary, maxLines = 1)
                    field()
                }
                if (SettingsSearch.active) AuraRoundButton(Icons.Filled.Close, stringResource(FitR.string.aura_clear), size = 34.dp) { SettingsSearch.query = "" }
            }
        },
    )
    if (!SettingsSearch.active) return
    val found = pages.filter { SettingsSearch.matches(SettingsSearch.query, it.title, it.group) }
    if (found.isEmpty()) return
    AuraCard(Modifier.fillMaxWidth(), padding = 6.dp) {
        Column {
            found.forEach { page ->
                Row(
                    Modifier.fillMaxWidth().clip(CircleShape).clickable(role = Role.Button, onClick = page.onOpen).padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(page.icon, contentDescription = null, tint = Palette.accent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(page.title, style = NoopType.headline, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(stringResource(FitR.string.aura_search_path, page.group), style = NoopType.caption, color = Palette.textTertiary, maxLines = 1)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Palette.textTertiary, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
