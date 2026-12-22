package fitness.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * Shared pieces for the fitness screens (gym, food). Colours and type come only from MaterialTheme, which NOOP's
 * theme fills from its palette, and spacing from FitnessSpacing (docs/DECISIONS.md, D-009, D-016 and D-031).
 */

/** Side padding of every fitness screen, the same as NOOP's ScreenScaffold. */
val ScreenSide = FitnessSpacing.screenSide

/**
 * What every fitness screen draws behind its content. The app-side host supplies NOOP's own page backdrop, which
 * the modules cannot see (docs/DECISIONS.md, D-061); without it the page is the plain background colour.
 */
val LocalFitnessBackdrop = staticCompositionLocalOf<(@Composable () -> Unit)?> { null }

/**
 * One fitness screen: a fixed header (back, title, actions) over a lazy list. NOOP's own ScreenScaffold is a
 * scrolling Column that cannot hold a lazy list, and the library alone has 880 rows, so the gym screens
 * draw this frame themselves, with ScreenScaffold's side padding and title style (D-019).
 *
 * [bottomInset] is the height of NOOP's floating bottom bar, passed in by the app-side host, so the last
 * row scrolls clear of it. [bottomBar] (the gym's rest timer, say) sits above that bar.
 */
@Composable
fun FitnessScreen(
    title: String,
    bottomInset: Dp,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    /** NOOP's own side padding by default; the logging screen uses less, to fit two number fields per set. */
    sidePadding: Dp = ScreenSide,
    bottomBar: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val backdrop = LocalFitnessBackdrop.current
    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
    if (backdrop != null) Box(Modifier.matchParentSize()) { backdrop() }
    Column(
        Modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = FitnessSpacing.touchTarget)
                .padding(start = if (onBack != null) FitnessSpacing.space12 else ScreenSide, end = FitnessSpacing.space12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.fitness_back))
                }
                Spacer(Modifier.width(FitnessSpacing.space4))
            }
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            actions()
        }
        Box(Modifier.weight(1f)) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = sidePadding,
                    end = sidePadding,
                    top = FitnessSpacing.space12,
                    // Room for the rest bar too when it shows, so it never covers the last row.
                    bottom = ScreenSide + bottomInset + if (bottomBar != null) RestBarClearance else 0.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(FitnessSpacing.gap),
                content = content,
            )
            if (bottomBar != null) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = FitnessSpacing.space16, end = FitnessSpacing.space16, bottom = bottomInset + FitnessSpacing.space8),
                ) { bottomBar() }
            }
        }
    }
    }
}

private val RestBarClearance = 96.dp

/** A card on the NOOP surface colour and radius. */
@Composable
fun FitnessCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: Dp = FitnessSpacing.cardPadding,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(FitnessSpacing.cardRadius)
    val inner: @Composable () -> Unit = {
        Column(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space8), content = content)
    }
    // The same hairline edge as NOOP's cards, light enough to read as depth and not as a frame.
    val edge = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f))
    if (onClick != null) {
        Surface(onClick = onClick, modifier = modifier.fillMaxWidth(), shape = shape, color = MaterialTheme.colorScheme.surface, border = edge) { inner() }
    } else {
        Surface(modifier = modifier.fillMaxWidth(), shape = shape, color = MaterialTheme.colorScheme.surface, border = edge) { inner() }
    }
}

/**
 * A note that stands out from the cards around it (today's recovery, a lighter week), with an optional title
 * and action.
 */
@Composable
fun NoticeCard(text: String, modifier: Modifier = Modifier, title: String? = null, action: (@Composable () -> Unit)? = null) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(FitnessSpacing.cardRadius),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Column(Modifier.padding(FitnessSpacing.cardPadding), verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
            if (title != null) Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodyMedium)
            action?.invoke()
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().padding(top = FitnessSpacing.space16),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
        trailing()
    }
}

/** Secondary text: NOOP's subhead in its secondary colour. */
@Composable
fun Secondary(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** A label and its value on one line, for detail cards. */
@Composable
fun FactRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Secondary(label, Modifier.weight(1f))
        Spacer(Modifier.width(FitnessSpacing.space12))
        Text(value, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
}

/** A tappable full-width row with a title and an optional line under it. */
@Composable
fun NavRow(title: String, subtitle: String? = null, onClick: () -> Unit) {
    FitnessCard(onClick = onClick) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (subtitle != null) Secondary(subtitle)
    }
}

/** Minus, value, plus. Each button is a full touch target. */
@Composable
fun Stepper(
    label: String,
    value: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    minusEnabled: Boolean = true,
    plusEnabled: Boolean = true,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        IconButton(onClick = onMinus, enabled = minusEnabled, modifier = Modifier.size(FitnessSpacing.touchTarget)) {
            Icon(Icons.Filled.Remove, contentDescription = null)
        }
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 64.dp),
        )
        IconButton(onClick = onPlus, enabled = plusEnabled, modifier = Modifier.size(FitnessSpacing.touchTarget)) {
            Icon(Icons.Filled.Add, contentDescription = null)
        }
    }
}

/** Pick one of [options]. [nullLabel] adds a "none" choice that picks null. */
@Composable
fun <T : Any> ChoiceDialog(
    title: String,
    options: List<T>,
    selected: T?,
    label: @Composable (T) -> String,
    onPick: (T?) -> Unit,
    onDismiss: () -> Unit,
    nullLabel: String? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (nullLabel != null) ChoiceRow(nullLabel, selected == null) { onPick(null) }
                options.forEach { option -> ChoiceRow(label(option), option == selected) { onPick(option) } }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.fitness_cancel)) } },
    )
}

@Composable
fun ChoiceRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(FitnessSpacing.space12))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

/** A one-field text dialog (routine name, notes). Confirm is off while the text is blank, if [required]. */
@Composable
fun TextInputDialog(
    title: String,
    initial: String,
    label: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    required: Boolean = true,
    singleLine: Boolean = true,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(label) },
                singleLine = singleLine,
                minLines = if (singleLine) 1 else 3,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text.trim()) }, enabled = !required || text.isNotBlank()) {
                Text(stringResource(R.string.fitness_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.fitness_cancel)) } },
    )
}

@Composable
fun ConfirmDialog(
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    title: String? = null,
    dismissLabel: String = stringResource(R.string.fitness_cancel),
    /** Shows the confirm label in the error colour: it deletes or discards something. */
    destructive: Boolean = true,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = title?.let { { Text(it) } },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmLabel, color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } },
    )
}

/** A row with a check-style control and a label, the whole row tappable. */
@Composable
fun ToggleRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit, control: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = FitnessSpacing.touchTarget)
            .clickable { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        control()
    }
}
