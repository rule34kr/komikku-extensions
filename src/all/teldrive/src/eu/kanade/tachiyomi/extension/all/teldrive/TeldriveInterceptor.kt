package eu.kanade.tachiyomi.extension.all.teldrive

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.BufferedSource
import java.io.IOException

internal class TeldriveInterceptor(
    private val host: String,
    private val openFile: suspend (HttpUrl, Int) -> Pair<String, BufferedSource>?,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        if (url.host != host) return chain.proceed(request)

        val instance = url.queryParameter("instance")?.toIntOrNull() ?: 1
        val file = try {
            runBlocking { openFile(url, instance) }
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException(e.message, e)
        }

        val response = Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
        if (file == null) {
            return response.code(404).message("Not Found").body("".toResponseBody()).build()
        }

        val (name, source) = file
        return response.code(200).message("OK").body(source.asResponseBody(name.mimeType())).build()
    }

    companion object {
        const val KIND_FILE = "file"
        const val KIND_ENTRY = "entry"
        const val KIND_COVER = "cover"
    }
}
