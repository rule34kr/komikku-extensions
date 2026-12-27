package eu.kanade.tachiyomi.extension.all.teldrive

import keiyoushi.utils.long
import kotlinx.serialization.json.JsonElement

internal class TeldriveRemoteUrlResolver(
    private val paths: TeldrivePaths,
    private val share: (Int) -> Share,
    private val instanceMemoKey: String,
) {
    fun resolve(value: String, memoInstance: JsonElement?): String {
        val scoped = paths.decode(value, memoInstance?.long?.toInt())
        return share(scoped.instance).url(scoped.path)
    }
}
