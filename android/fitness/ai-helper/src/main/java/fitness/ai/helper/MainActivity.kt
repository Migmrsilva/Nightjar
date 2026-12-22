package fitness.ai.helper

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.Formatter
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The helper's only screen: what it is, and the model's download. Plain Android views, so the helper needs no
 * library beyond the runtime itself.
 */
class MainActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var poll: Job? = null
    private lateinit var store: ModelStore

    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var primary: Button
    private lateinit var secondary: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ModelStore(this)
        setContentView(layout())
    }

    override fun onResume() {
        super.onResume()
        poll = scope.launch {
            while (isActive) {
                show(store.state())
                delay(1_000)
            }
        }
    }

    override fun onPause() {
        poll?.cancel()
        super.onPause()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun show(state: ModelState) {
        progress.visibility = View.GONE
        secondary.visibility = View.GONE
        primary.visibility = View.VISIBLE
        when (state) {
            ModelState.Missing -> {
                status.text = getString(R.string.helper_status_missing, size(GemmaModel.APPROX_BYTES))
                primary.text = getString(R.string.helper_download)
                primary.setOnClickListener { download() }
            }
            is ModelState.Downloading -> {
                status.text = getString(R.string.helper_status_downloading, size(state.bytes), size(state.total))
                progress.visibility = View.VISIBLE
                progress.isIndeterminate = state.bytes <= 0
                progress.progress = (1000 * state.bytes / state.total.coerceAtLeast(1)).toInt()
                primary.visibility = View.GONE
                secondary.visibility = View.VISIBLE
                secondary.text = getString(R.string.helper_cancel)
                secondary.setOnClickListener { store.cancelDownload(); show(store.state()) }
            }
            ModelState.Checking -> {
                status.text = getString(R.string.helper_status_checking)
                progress.visibility = View.VISIBLE
                primary.visibility = View.GONE
                check()
            }
            ModelState.Ready -> {
                status.text = getString(R.string.helper_status_ready, size(store.file.length()))
                primary.visibility = View.GONE
                secondary.visibility = View.VISIBLE
                secondary.text = getString(R.string.helper_delete)
                secondary.setOnClickListener { store.delete(); show(store.state()) }
            }
            is ModelState.Failed -> {
                status.text = when (state.reason) {
                    FailReason.DOWNLOAD -> getString(R.string.helper_failed_download)
                    FailReason.MISMATCH -> getString(R.string.helper_failed_mismatch)
                    FailReason.NO_SPACE -> getString(
                        R.string.helper_failed_space,
                        size(GemmaModel.APPROX_BYTES + GemmaModel.SPARE_BYTES),
                        size(store.freeBytes()),
                    )
                }
                primary.text = getString(R.string.helper_try_again)
                primary.setOnClickListener { download() }
            }
        }
    }

    private var checkJob: Job? = null

    /** Checks a finished download once; the poll keeps showing Checking until it is done. */
    private fun check() {
        if (checkJob?.isActive == true) return
        checkJob = scope.launch {
            val result = withContext(Dispatchers.IO) {
                store.finishDownload { share -> progress.post { progress.isIndeterminate = false; progress.progress = (share * 1000).toInt() } }
            }
            show(result)
        }
    }

    private fun download() {
        store.startDownload(getString(R.string.helper_download_title), getString(R.string.helper_download_text))
        show(store.state())
    }

    private fun size(bytes: Long): String = Formatter.formatShortFileSize(this, bytes)

    private fun layout(): View {
        val pad = dp(24)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        fun text(value: CharSequence, sp: Float, bold: Boolean = false) = TextView(this).apply {
            text = value
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, 0, 0, dp(12))
        }
        column.addView(text(getString(R.string.helper_app_name), 24f, bold = true))
        column.addView(text(getString(R.string.helper_about), 16f))
        status = text("", 16f, bold = true)
        column.addView(status)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
        column.addView(progress)
        primary = Button(this)
        secondary = Button(this)
        column.addView(primary)
        column.addView(secondary)
        column.addView(text(getString(R.string.helper_privacy), 14f))
        column.addView(Button(this).apply {
            text = getString(R.string.helper_license)
            setOnClickListener { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GemmaModel.LICENSE_URL))) }
        })
        return ScrollView(this).apply { addView(column) }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
