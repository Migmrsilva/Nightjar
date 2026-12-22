package fitness.ai.ondevice

/**
 * What this app and the on-device AI helper say to each other over a bound Messenger (D-044).
 *
 * The twin of `fitness.ai.helper.HelperProtocol` in android/fitness/ai-helper, which is a separate build: a
 * change here needs the same change there, and [VERSION] bumped in both.
 *
 * A request carries [KEY_VERSION] and a request id in `arg1`; the reply has the same `what` and `arg1`.
 * - [MSG_STATUS]: no fields; the reply has [KEY_STATE].
 * - [MSG_RUN]: [KEY_SYSTEM], [KEY_TEXT], optionally [KEY_IMAGE] (a content URI this app granted read access to);
 *   the reply has [KEY_OK] and either [KEY_RESULT] or [KEY_ERROR].
 */
object HelperProtocol {
    const val PACKAGE = "fitness.ai.helper"
    const val VERSION = 1
    const val ACTION = "fitness.ai.helper.RUN"

    const val MSG_STATUS = 1
    const val MSG_RUN = 2

    const val KEY_VERSION = "version"
    const val KEY_SYSTEM = "system"
    const val KEY_TEXT = "text"
    const val KEY_IMAGE = "image"
    const val KEY_OK = "ok"
    const val KEY_RESULT = "result"
    const val KEY_ERROR = "error"
    const val KEY_STATE = "state"

    const val STATE_READY = "ready"
    const val STATE_NO_MODEL = "no_model"
    const val STATE_DOWNLOADING = "downloading"

    const val ERROR_NOT_ALLOWED = "not_allowed"
    const val ERROR_VERSION = "version"
    const val ERROR_NO_MODEL = "no_model"
    const val ERROR_IMAGE = "image"
    const val ERROR_FAILED = "failed"
}
