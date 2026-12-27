package eu.kanade.tachiyomi.extension.all.teldrive

import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal class TeldriveShareProvider(
    private val client: OkHttpClient,
    private val instanceSettings: (Int) -> InstanceSettings,
) {
    private val currentShares = mutableMapOf<Int, ConfiguredShare>()

    fun configuredInstances(): List<InstanceSettings> {
        val configured = instanceSettings(1)
        if (configured.apiUrl.toHttpUrlOrNull() == null || configured.apiKey.isBlank()) {
            throw Exception("Teldrive 인스턴스 설정에서 API URL과 API Key를 입력하세요.")
        }
        return listOf(configured)
    }

    fun share(index: Int): Share {
        val settings = instanceSettings(1)
        if (settings.apiUrl.toHttpUrlOrNull() == null) throw Exception("${settings.name}: API URL을 입력하세요.")
        if (settings.apiKey.isBlank()) throw Exception("${settings.name}: API Key를 입력하세요.")
        currentShares[index]?.takeIf { it.settings == settings }?.let { return it.share }
        return TeldriveShare(client, settings.apiUrl, settings.apiKey, settings.rootFolderId)
            .also { currentShares[index] = ConfiguredShare(settings, it) }
    }
}
