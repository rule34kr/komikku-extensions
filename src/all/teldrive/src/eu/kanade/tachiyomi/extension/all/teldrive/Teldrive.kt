package eu.kanade.tachiyomi.extension.all.teldrive

import android.text.InputType
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.UnmeteredSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.long
import keiyoushi.zip.Entry
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.greypanther.natsort.CaseInsensitiveSimpleNaturalComparator
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.BufferedSource
import okio.buffer
import java.io.EOFException
import java.io.IOException
import java.util.zip.ZipException

@Source
abstract class Teldrive :
    KeiSource(),
    ConfigurableSource,
    UnmeteredSource {
    private val preferences by getPreferencesLazy()

    private val apiUrl get() = baseUrl.trim().trimEnd('/')
    private val apiKey get() = preferences.getString(PREF_API_KEY, "")!!.trim()

    private var current: ConfiguredShare? = null

    private val share: Share
        @Synchronized get() {
            val settings = Settings(apiUrl, apiKey)
            current?.takeIf { it.settings == settings }?.let { return it.share }
            if (settings.apiUrl.isBlank()) throw Exception("확장앱 설정에서 Teldrive API 주소를 입력하세요.")
            if (settings.apiKey.isBlank()) throw Exception("확장앱 설정에서 Teldrive API 키를 입력하세요.")
            return TeldriveShare(client, settings.apiUrl, settings.apiKey)
                .also { current = ConfiguredShare(settings, it) }
        }

    private val host get() = "s$id$HOST_SUFFIX"

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(::intercept)

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage =
        MangasPage(seriesFolders().sortedByDescending { it.lastModified }.map { it.toSManga() }, false)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val sort = filters.firstInstanceOrNull<SortFilter>()
        val folders = seriesFolders()
            .filter { it.name.contains(query, ignoreCase = true) }
            .let { files ->
                if (sort?.byDate == true) files.sortedBy { it.lastModified }
                else files.sortedWith(compareBy(NATURAL_ORDER) { it.name })
            }
            .let { if (sort?.ascending == false) it.reversed() else it }
        return MangasPage(folders.map { it.toSManga() }, false)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val files = share.list(manga.url)
        val chapterFiles = files.filter { it.isChapter }
        return SMangaUpdate(
            manga = { if (fetchDetails) mangaDetails(manga, files, chapterFiles) else manga },
            chapters = { if (fetchChapters) chapterList(manga, chapterFiles, chapters) else chapters },
        )
    }

    private suspend fun mangaDetails(manga: SManga, files: List<RemoteFile>, chapterFiles: List<RemoteFile>): SManga {
        manga.thumbnailUrl = coverUrl(manga.url)
        if (files.any { !it.isDirectory && it.name == ComicInfo.FILE_NAME }) {
            ComicInfo.parse(share.read("${manga.url}/${ComicInfo.FILE_NAME}")).applyTo(manga)
            return manga
        }
        val first = chapterFiles.filter { !it.isEmptyFile && (it.format == Format.ZIP || it.format == Format.EPUB) }
            .minWithOrNull(compareBy(NATURAL_ORDER) { it.name })
            ?: return manga
        val path = "${manga.url}/${first.name}"
        if (first.format == Format.EPUB) {
            damagedAsNull { Epub.open(share, path) }?.applyTo(manga)
        } else {
            chapterComicInfo(path, first)?.applyTo(manga)
        }
        return manga
    }

    private suspend fun chapterList(manga: SManga, chapterFiles: List<RemoteFile>, known: List<SChapter>): List<SChapter> {
        val knownByUrl = known.associateBy { it.url }
        val permits = Semaphore(METADATA_READS)
        return coroutineScope {
            chapterFiles.sortedWith(compareByDescending(NATURAL_ORDER) { it.name }).map { file ->
                async {
                    val path = "${manga.url}/${file.name}"
                    val previous = knownByUrl[path]
                    SChapter.create().apply {
                        url = path
                        name = if (file.isDirectory) file.name else file.name.substringBeforeLast('.')
                        dateUpload = file.lastModified
                        memo = buildJsonObject {
                            put(MEMO_SIZE, file.size)
                            put(MEMO_MODIFIED, file.lastModified)
                        }
                        if (previous != null &&
                            previous.memo[MEMO_SIZE]?.long == file.size &&
                            previous.memo[MEMO_MODIFIED]?.long == file.lastModified
                        ) {
                            name = previous.name
                            chapterNumber = previous.chapterNumber
                            scanlators = previous.scanlators
                            dateUpload = previous.dateUpload
                        } else {
                            permits.withPermit { readMetadata(path, file, this) }
                        }
                    }
                }
            }.awaitAll()
        }
    }

    private suspend fun readMetadata(path: String, file: RemoteFile, chapter: SChapter) {
        if (file.isEmptyFile) return
        when (file.format) {
            Format.EPUB -> damagedAsNull { Epub.open(share, path) }?.applyTo(chapter)
            Format.ZIP, Format.FOLDER -> chapterComicInfo(path, file)?.applyTo(chapter)
            Format.UNSUPPORTED, null -> Unit
        }
    }

    private suspend fun chapterComicInfo(path: String, file: RemoteFile): ComicInfo? = if (file.isDirectory) {
        share.list(path).firstOrNull { !it.isDirectory && it.name == ComicInfo.FILE_NAME }
            ?.let { ComicInfo.parse(share.read("$path/${it.name}")) }
    } else {
        damagedAsNull {
            share.zipDirectory(path).entries.firstOrNull { it.name == ComicInfo.FILE_NAME }
                ?.let { ComicInfo.parse(share.readZipEntry(path, it).buffer()) }
        }
    }

    private inline fun <T> damagedAsNull(read: () -> T?): T? = try {
        read()
    } catch (_: ZipException) {
        null
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val path = chapter.url
        return when (path.format ?: Format.FOLDER) {
            Format.ZIP -> share.zipDirectory(path).entries
                .filter { it.name.isImage() && !it.name.isJunk() }
                .sortedWith(compareBy(NATURAL_ORDER) { it.name })
                .mapIndexed { index, entry -> Page(index, imageUrl = entryUrl(path, entry)) }

            Format.EPUB -> Epub.open(share, path)?.images().orEmpty()
                .mapIndexed { index, entry -> Page(index, imageUrl = entryUrl(path, entry)) }

            Format.UNSUPPORTED -> throw Exception("Only CBZ/ZIP, EPUB and folders of images can be read; convert ${path.substringAfterLast('.')} archives to CBZ")

            Format.FOLDER -> share.list(path)
                .filter { !it.isDirectory && it.name.isImage() && !it.name.isHidden() }
                .sortedWith(compareBy(NATURAL_ORDER) { it.name })
                .mapIndexed { index, file -> Page(index, imageUrl = fileUrl("$path/${file.name}")) }
        }
    }

    override fun getMangaUrl(manga: SManga): String = share.url(manga.url)

    override fun getChapterUrl(chapter: SChapter): String = share.url(chapter.url)

    override fun getFilterList(data: JsonElement?) = FilterList(SortFilter())

    private suspend fun seriesFolders(): List<RemoteFile> =
        share.list("").filter { it.isDirectory && !it.name.isHidden() }

    private fun RemoteFile.toSManga() = SManga.create().apply {
        url = name
        title = name
        thumbnailUrl = coverUrl(name)
    }

    private fun localUrl(kind: String) = HttpUrl.Builder().scheme("https").host(host).addPathSegment(kind)

    private fun coverUrl(series: String) = localUrl(KIND_COVER).addQueryParameter("path", series).build().toString()

    private fun fileUrl(path: String) = localUrl(KIND_FILE).addQueryParameter("path", path).build().toString()

    private fun entryUrl(path: String, entry: Entry) = localUrl(KIND_ENTRY)
        .addQueryParameter("path", path)
        .addQueryParameter("name", entry.name)
        .addQueryParameter("method", entry.method.toString())
        .addQueryParameter("size", entry.compressedSize.toString())
        .addQueryParameter("offset", entry.localHeaderOffset.toString())
        .addQueryParameter("allowance", entry.localHeaderAllowance.toString())
        .build().toString()

    private fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        if (url.host != host) return chain.proceed(request)

        val image = try {
            runBlocking { open(url) }
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException(e.message, e)
        }
        val response = Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
        if (image == null) return response.code(404).message("Not Found").body("".toResponseBody()).build()
        val (name, source) = image
        return response.code(200).message("OK").body(source.asResponseBody(name.mimeType())).build()
    }

    private suspend fun open(url: HttpUrl): Pair<String, BufferedSource>? {
        val path = url.queryParameter("path")!!
        return when (url.pathSegments.first()) {
            KIND_FILE -> path.substringAfterLast('/') to share.read(path)
            KIND_ENTRY -> {
                val name = url.queryParameter("name")!!
                val entry = Entry(
                    name = name,
                    method = url.queryParameter("method")!!.toInt(),
                    compressedSize = url.queryParameter("size")!!.toLong(),
                    localHeaderOffset = url.queryParameter("offset")!!.toLong(),
                    localHeaderAllowance = url.queryParameter("allowance")!!.toInt(),
                )
                val content = try {
                    share.readZipEntry(path, entry, verify = true)
                } catch (e: IOException) {
                    if (e !is ZipException && e !is EOFException) throw e
                    val current = share.zipDirectory(path).entries.firstOrNull { it.name == name } ?: return null
                    share.readZipEntry(path, current, verify = true)
                }
                name to content.buffer()
            }
            KIND_COVER -> cover(path)
            else -> null
        }
    }

    private suspend fun cover(series: String): Pair<String, BufferedSource>? {
        val files = share.list(series)
        files.firstOrNull {
            !it.isDirectory && it.name.substringBeforeLast('.').equals("cover", ignoreCase = true) && it.name.isImage()
        }?.let { return it.name to share.read("$series/${it.name}") }
        val first = files.filter { it.isChapter && it.format != Format.UNSUPPORTED && !it.isEmptyFile }
            .minWithOrNull(compareBy(NATURAL_ORDER) { it.name })
            ?: return null
        val chapter = "$series/${first.name}"
        if (first.format == Format.EPUB) {
            val image = Epub.open(share, chapter)?.firstImage() ?: return null
            return image.name to share.readZipEntry(chapter, image).buffer()
        }
        val page = getPageList(SChapter.create().apply { url = chapter }).firstOrNull() ?: return null
        return open(page.imageUrl!!.toHttpUrl())
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        super.setupPreferenceScreen(screen)

        EditTextPreference(screen.context).apply {
            key = PREF_API_KEY
            title = "API key"
            summary = if (apiKey.isEmpty()) "Teldrive API key (X-Api-Key)" else "Hidden"
            dialogTitle = "Teldrive API key"
            setOnBindEditTextListener {
                it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
        }.also(screen::addPreference)
    }

    private data class Settings(val apiUrl: String, val apiKey: String)

    private class ConfiguredShare(val settings: Settings, val share: Share)

    private enum class Format { FOLDER, ZIP, EPUB, UNSUPPORTED }

    private val RemoteFile.format get() = if (isDirectory) Format.FOLDER else name.format

    private val RemoteFile.isChapter get() = !name.isHidden() && format != null

    private val RemoteFile.isEmptyFile get() = !isDirectory && size == 0L

    private fun String.isHidden() = startsWith('.') || lowercase() in SYSTEM_FOLDERS

    private val String.format get() = when (substringAfterLast('.', "").lowercase()) {
        "zip", "cbz" -> Format.ZIP
        "epub" -> Format.EPUB
        "rar", "cbr", "7z", "cb7", "tar", "cbt" -> Format.UNSUPPORTED
        else -> null
    }

    private fun String.isImage() = substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS

    private fun String.isJunk() = startsWith("__MACOSX/") || substringAfterLast('/').startsWith("._")

    private fun String.mimeType() = when (val extension = substringAfterLast('.').lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "heic" -> "image/heif"
        else -> "image/$extension"
    }.toMediaType()

    companion object {
        private const val PREF_API_KEY = "teldrive_api_key"

        private const val HOST_SUFFIX = ".teldrive.invalid"
        private const val KIND_FILE = "file"
        private const val KIND_ENTRY = "entry"
        private const val KIND_COVER = "cover"

        private const val MEMO_SIZE = "size"
        private const val MEMO_MODIFIED = "modified"

        private const val METADATA_READS = 4

        private val SYSTEM_FOLDERS = setOf(
            "@eadir", "#recycle", "#snapshot", "@recycle", "@recently-snapshot",
            "\$recycle.bin", "system volume information",
        )

        private val IMAGE_EXTENSIONS = setOf(
            "avif", "gif", "heif", "heic", "jpg", "jpeg", "jxl", "png", "webp", "jp2", "jpx",
        )

        private val NATURAL_ORDER = CaseInsensitiveSimpleNaturalComparator.getInstance<String>()
    }
}