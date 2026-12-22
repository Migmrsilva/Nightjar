package fitness.ai.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import fitness.ai.AiFailure
import fitness.ai.AiProviderKind
import fitness.ai.AiResult
import fitness.ai.AiTask
import fitness.ai.R
import fitness.ai.ondevice.HelperState

@StringRes
fun AiProviderKind.labelRes(): Int = when (this) {
    AiProviderKind.ON_DEVICE -> R.string.ai_kind_on_device
    AiProviderKind.LOCAL_SERVER -> R.string.ai_kind_local_server
    AiProviderKind.CLAUDE -> R.string.ai_kind_claude
}

@StringRes
fun AiTask.labelRes(): Int = when (this) {
    AiTask.FOOD_PHOTO -> R.string.ai_task_food_photo
    AiTask.WEEK_SUMMARY -> R.string.ai_task_week_summary
    AiTask.PROGRAM_DRAFT -> R.string.ai_task_program_draft
}

@StringRes
internal fun AiTask.noteRes(): Int = when (this) {
    AiTask.FOOD_PHOTO -> R.string.ai_task_food_photo_note
    AiTask.WEEK_SUMMARY -> R.string.ai_task_week_summary_note
    AiTask.PROGRAM_DRAFT -> R.string.ai_task_program_draft_note
}

@StringRes
fun AiFailure.messageRes(): Int = when (this) {
    AiFailure.OFF -> R.string.ai_fail_off
    AiFailure.NOT_SET_UP -> R.string.ai_fail_not_set_up
    AiFailure.NOT_SUPPORTED -> R.string.ai_fail_not_supported
    AiFailure.NO_HELPER -> R.string.ai_fail_no_helper
    AiFailure.HELPER_UNTRUSTED -> R.string.ai_fail_helper_untrusted
    AiFailure.HELPER_VERSION -> R.string.ai_fail_helper_version
    AiFailure.NO_MODEL -> R.string.ai_fail_no_model
    AiFailure.MODEL_DOWNLOADING -> R.string.ai_fail_model_downloading
    AiFailure.OLD_ANDROID -> R.string.ai_fail_old_android
    AiFailure.NO_NETWORK -> R.string.ai_fail_no_network
    AiFailure.NOT_LOCAL -> R.string.ai_fail_not_local
    AiFailure.BAD_KEY -> R.string.ai_fail_bad_key
    AiFailure.BAD_MODEL -> R.string.ai_fail_bad_model
    AiFailure.RATE_LIMITED -> R.string.ai_fail_rate_limited
    AiFailure.OVERLOADED -> R.string.ai_fail_overloaded
    AiFailure.REFUSED -> R.string.ai_fail_refused
    AiFailure.CUT_OFF -> R.string.ai_fail_cut_off
    AiFailure.BAD_REPLY -> R.string.ai_fail_bad_reply
    AiFailure.TIMEOUT -> R.string.ai_fail_timeout
    AiFailure.FAILED -> R.string.ai_fail_failed
}

/** Where the helper stands, null while it is being asked. */
@StringRes
fun HelperState?.textRes(): Int = when (this) {
    null -> R.string.ai_helper_checking
    HelperState.READY -> R.string.ai_helper_ready
    HelperState.NO_MODEL -> R.string.ai_helper_no_model
    HelperState.DOWNLOADING -> R.string.ai_helper_downloading
    HelperState.NOT_INSTALLED -> R.string.ai_helper_not_installed
    HelperState.UNTRUSTED -> R.string.ai_helper_untrusted
    HelperState.OLD_ANDROID -> R.string.ai_helper_old_android
    HelperState.WRONG_VERSION -> R.string.ai_helper_wrong_version
    HelperState.UNREACHABLE -> R.string.ai_helper_unreachable
}

/** The failure for the user, with the server's own words after it when there are any. */
@Composable
fun failureText(failed: AiResult.Failed): String {
    val message = stringResource(failed.failure.messageRes())
    val detail = failed.detail?.take(MAX_DETAIL)
    return if (detail.isNullOrBlank()) message else stringResource(R.string.ai_fail_detail, message, detail)
}

private const val MAX_DETAIL = 160

/**
 * "Copy for Claude" (spec): puts [text] on the clipboard to paste into the Claude app. No network. It is
 * marked sensitive, so Android 13+ does not show it in the copy preview.
 */
fun copyForClaude(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText(label, text)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    }
    clipboard.setPrimaryClip(clip)
}
