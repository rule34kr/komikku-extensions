package eu.kanade.tachiyomi.extension.all.teldrive

import keiyoushi.source.model.SChapter
import keiyoushi.zip.Entry
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okio.BufferedSource
import okio.buffer
import java.io.EOFException
import java.io.IOException
import java.util.zip.ZipException

internal class TeldriveFileOpener(
    private val paths: TeldrivePaths,
    private val share: (Int) -> Share,
    private val pageLoader: TeldrivePageLoader,
    private val openPage: suspend (HttpUrl, Int) -> Pair<String, BufferedSource>?,
) {
    suspend fun openFile(url: HttpUrl, instance: Int): Pair<String, BufferedSource>? {
        val source = share(instance)
        val path = url.queryParameter("path")!!
        return when (url.pathSegments.first()) {
            TeldriveInterceptor.KIND_FILE -> path.substringAfterLast('/') to source.read(path)
            TeldriveInterceptor.KIND_ENTRY -> {
                val name = url.queryParameter("name")!!
                val entry = Entry(
                    name = name,
                    method = url.queryParameter("method")!!.toInt(),
                    compressedSize = url.queryParameter("size")!!.toLong(),
                    localHeaderOffset = url.queryParameter("offset")!!.toLong(),
                    localHeaderAllowance = url.queryParameter("allowance")!!.toInt(),
                )
                val content = try {
                    source.readZipEntry(path, entry, verify = true)
                } catch (e: IOException) {
                    if (e !is ZipException && e !is EOFException) throw e
                    val current = source.zipDirectory(path).entries.firstOrNull { it.name == name } ?: return null
                    source.readZipEntry(path, current, verify = true)
                }
                name to content.buffer()
            }
            TeldriveInterceptor.KIND_COVER -> cover(instance, path)
            else -> null
        }
    }

    private suspend fun cover(instance: Int, series: String): Pair<String, BufferedSource>? {
        val source = share(instance)
        val files = source.list(series)
        files.firstOrNull {
            !it.isDirectory && it.name.substringBeforeLast('.').equals("cover", ignoreCase = true) && it.name.isImage()
        }?.let { return it.name to source.read(series + "/" + it.name) }
        val first = files.filter { it.isChapter && it.format != Format.UNSUPPORTED && !it.isEmptyFile }
            .minWithOrNull(compareBy(NATURAL_ORDER) { it.name }) ?: return null
        val chapter = series + "/" + first.name
        if (first.format == Format.EPUB) {
            val image = Epub.open(source, chapter)?.firstImage() ?: return null
            return image.name to source.readZipEntry(chapter, image).buffer()
        }
        val chapterModel = SChapter.create().apply {
            url = paths.encode(instance, chapter)
            memo = buildJsonObject { put(Teldrive.MEMO_INSTANCE, instance) }
        }
        val page = pageLoader.load(chapterModel).firstOrNull() ?: return null
        return openPage(page.imageUrl!!.toHttpUrl(), instance)
    }
}
