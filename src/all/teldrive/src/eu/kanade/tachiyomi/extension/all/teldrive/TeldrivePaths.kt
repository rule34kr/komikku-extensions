package eu.kanade.tachiyomi.extension.all.teldrive

import keiyoushi.zip.Entry
import okhttp3.HttpUrl

internal class TeldrivePaths(private val sourceId: Long) {
    val host: String
        get() = "s$sourceId$HOST_SUFFIX"

    fun encode(instance: Int, path: String) = if (instance == 1) path else "i$instance|$path"

    fun decode(value: String, fallbackInstance: Int? = null): ScopedPath {
        val prefix = value.substringBefore('|')
        val index = if (value.contains('|') && prefix.startsWith('i')) prefix.drop(1).toIntOrNull() else null
        return if (index != null && index in 2..Teldrive.MAX_INSTANCES) {
            ScopedPath(index, value.substringAfter('|'))
        } else {
            ScopedPath(fallbackInstance ?: 1, value)
        }
    }

    fun localUrl(kind: String, instance: Int) = HttpUrl.Builder()
        .scheme("https")
        .host(host)
        .addPathSegment(kind)
        .addQueryParameter("instance", instance.toString())

    fun cover(instance: Int, series: String) =
        localUrl(TeldriveInterceptor.KIND_COVER, instance).addQueryParameter("path", series).build().toString()

    fun file(instance: Int, path: String) =
        localUrl(TeldriveInterceptor.KIND_FILE, instance).addQueryParameter("path", path).build().toString()

    fun entry(instance: Int, path: String, entry: Entry) =
        localUrl(TeldriveInterceptor.KIND_ENTRY, instance)
            .addQueryParameter("path", path)
            .addQueryParameter("name", entry.name)
            .addQueryParameter("method", entry.method.toString())
            .addQueryParameter("size", entry.compressedSize.toString())
            .addQueryParameter("offset", entry.localHeaderOffset.toString())
            .addQueryParameter("allowance", entry.localHeaderAllowance.toString())
            .build().toString()

    companion object {
        private const val HOST_SUFFIX = ".teldrive.invalid"
    }
}
