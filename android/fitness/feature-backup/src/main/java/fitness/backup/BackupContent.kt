package fitness.backup

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import fitness.ui.ConfirmDialog
import fitness.ui.FitnessCard
import fitness.ui.FitnessSpacing
import fitness.ui.NoticeCard
import fitness.ui.Secondary
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * The fitness backup screen (D-057): save everything the fitness modules keep to one file, or restore from one.
 * [onOpenStrapBackup] opens NOOP's own backup, which holds the strap data.
 */
@Composable
fun BackupContent(onOpenStrapBackup: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<BackupPreview?>(null) }
    var savedAt by remember { mutableStateOf(FitnessBackup.lastSavedAt(context)) }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        message = null
        scope.launch {
            message = when (val result = FitnessBackup.export(context, uri)) {
                is ExportResult.Saved -> context.getString(R.string.backup_saved, countsText(context, result.counts))
                is ExportResult.Failed -> context.getString(result.reason.messageRes())
            }
            savedAt = FitnessBackup.lastSavedAt(context)
            busy = false
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        message = null
        scope.launch {
            when (val result = FitnessBackup.stage(context, uri)) {
                is StageResult.Ready -> preview = result.preview
                is StageResult.Rejected -> message = context.getString(result.reason.messageRes())
            }
            busy = false
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(FitnessSpacing.gap)) {
        Secondary(stringResource(R.string.backup_intro))
        FitnessCard {
            Text(stringResource(R.string.backup_save_title), style = MaterialTheme.typography.titleSmall)
            Secondary(
                savedAt?.let { stringResource(R.string.backup_last_saved, dateTime(it)) }
                    ?: stringResource(R.string.backup_never_saved),
            )
            Button(onClick = { save.launch(FitnessBackup.fileName()) }, enabled = !busy) {
                Text(stringResource(R.string.backup_save))
            }
        }
        FitnessCard {
            Text(stringResource(R.string.backup_restore_title), style = MaterialTheme.typography.titleSmall)
            Secondary(stringResource(R.string.backup_restore_text))
            OutlinedButton(onClick = { pick.launch(BACKUP_TYPES) }, enabled = !busy) {
                Text(stringResource(R.string.backup_restore))
            }
        }
        if (busy) Secondary(stringResource(R.string.backup_working))
        message?.let { NoticeCard(text = it) }
        NoticeCard(
            text = stringResource(R.string.backup_strap_note),
            action = { TextButton(onClick = onOpenStrapBackup) { Text(stringResource(R.string.backup_strap_open)) } },
        )
        Secondary(stringResource(R.string.backup_privacy))
    }

    preview?.let { p ->
        val text = listOf(
            stringResource(R.string.backup_confirm_made, dateTime(p.createdAtMs)),
            stringResource(R.string.backup_confirm_in_backup, countsText(context, p.backup)) + "\n" +
                stringResource(R.string.backup_confirm_on_phone, countsText(context, p.now)),
            stringResource(R.string.backup_confirm_warning),
        ).joinToString("\n\n")
        ConfirmDialog(
            title = stringResource(R.string.backup_confirm_title),
            text = text,
            confirmLabel = stringResource(R.string.backup_confirm),
            onConfirm = {
                preview = null
                busy = true
                scope.launch {
                    // The databases may already be swapped, so finishing (and the restart) must not depend on
                    // the screen staying open.
                    withContext(NonCancellable) {
                        if (FitnessBackup.restore(context, p)) {
                            Toast.makeText(context, context.getString(R.string.backup_restored), Toast.LENGTH_LONG).show()
                            delay(800)
                            FitnessBackup.restartApp(context)
                        } else {
                            FitnessBackup.discard(p)
                            message = context.getString(R.string.backup_restore_failed)
                            busy = false
                        }
                    }
                }
            },
            onDismiss = {
                FitnessBackup.discard(p)
                preview = null
            },
        )
    }
}

/** Zip files as the picker may label them: Drive and most phones say zip, files from Windows sometimes not. */
private val BACKUP_TYPES = arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")

private fun ExportFailure.messageRes(): Int = when (this) {
    ExportFailure.DAMAGED -> R.string.backup_failed_damaged
    ExportFailure.WRITE_FAILED -> R.string.backup_failed_write
    ExportFailure.CHECK_FAILED -> R.string.backup_failed_check
}

private fun Rejection.messageRes(): Int = when (this) {
    Rejection.NOT_A_BACKUP -> R.string.backup_rejected_not_backup
    Rejection.NEWER -> R.string.backup_rejected_newer
    Rejection.DAMAGED -> R.string.backup_rejected_damaged
    Rejection.TOO_LARGE -> R.string.backup_rejected_too_large
    Rejection.UNREADABLE -> R.string.backup_rejected_unreadable
}

private fun countsText(context: Context, c: BackupCounts): String {
    val r = context.resources
    val food = if (c.foodEntries == 0 || c.foodLastDay == null) {
        r.getString(R.string.backup_food_none)
    } else {
        r.getQuantityString(R.plurals.backup_food, c.foodEntries, c.foodEntries, day(c.foodLastDay))
    }
    val workouts = if (c.workouts == 0 || c.workoutLastDay == null) {
        r.getString(R.string.backup_workouts_none)
    } else {
        r.getQuantityString(R.plurals.backup_workouts, c.workouts, c.workouts, day(c.workoutLastDay))
    }
    val photos = r.getQuantityString(R.plurals.backup_photos, c.photos, c.photos)
    return r.getString(R.string.backup_counts, food, workouts, photos)
}

private fun day(d: LocalDate): String = d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

private fun dateTime(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
