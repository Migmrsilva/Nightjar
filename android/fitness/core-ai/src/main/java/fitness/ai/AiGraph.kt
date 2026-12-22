package fitness.ai

import android.content.Context
import fitness.ai.cloud.ClaudeEngine
import fitness.ai.http.UrlConnectionHttp
import fitness.ai.local.LocalServer
import fitness.ai.local.LocalServerEngine
import fitness.ai.ondevice.HelperClient
import fitness.ai.ondevice.OnDeviceEngine
import fitness.ai.store.AiChoices
import fitness.ai.store.AiSettings

/** Builds the provider the user chose for a task, from [AiSettings]. Nothing is sent anywhere until asked. */
object AiGraph {
    private val http = UrlConnectionHttp()

    fun settings(context: Context): AiSettings = AiSettings.get(context)

    fun helper(context: Context): HelperClient = HelperClient(context)

    /** The provider for [task], or a failure saying why there is none. */
    fun provider(context: Context, task: AiTask): AiResult<AiProvider> {
        val settings = settings(context)
        val choices = settings.choices.value
        val kind = choices.provider(task) ?: return AiResult.Failed(AiFailure.OFF)
        return engine(context, kind, choices, settings).then { AiResult.Ok(Assistant(kind, it)) }
    }

    private fun engine(context: Context, kind: AiProviderKind, choices: AiChoices, settings: AiSettings): AiResult<AiEngine> =
        when (kind) {
            AiProviderKind.ON_DEVICE -> AiResult.Ok(OnDeviceEngine(helper(context)))
            AiProviderKind.LOCAL_SERVER -> {
                val endpoint = LocalServer.endpoint(choices.localUrl)
                if (endpoint == null || choices.localModel.isBlank()) {
                    AiResult.Failed(AiFailure.NOT_SET_UP)
                } else {
                    AiResult.Ok(LocalServerEngine(http, endpoint, choices.localModel))
                }
            }
            AiProviderKind.CLAUDE -> claude(settings, choices)?.let { AiResult.Ok(it) } ?: AiResult.Failed(AiFailure.NOT_SET_UP)
        }

    fun claude(settings: AiSettings, choices: AiChoices = settings.choices.value): ClaudeEngine? =
        settings.claudeKey()?.let { ClaudeEngine(http, it, choices.claudeModel) }

    fun localServer(url: String, model: String): LocalServerEngine? =
        LocalServer.endpoint(url)?.let { LocalServerEngine(http, it, model) }
}
