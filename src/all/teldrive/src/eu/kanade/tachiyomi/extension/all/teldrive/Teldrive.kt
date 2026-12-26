package eu.kanade.tachiyomi.extension.all.teldrive

import android.app.AlertDialog
import android.content.SharedPreferences
import android.text.InputType
import android.widget.Toast
import androidx.preference.EditTextPreference
import androidx.preference.Preference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.UnmeteredSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.addListPreference
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.long
import keiyoushi.zip.Entry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.greypanther.natsort.CaseInsensitiveSimpleNaturalComparator
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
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
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipException

class Teldrive(private val suffix: String) :
    KeiSource(),
    ConfigurableSource,
    UnmeteredSource {
    internal val preferences by getPreferencesLazy {
        if (!contains(PREF_SERVER_URL)) {
            val legacyUrl = getString("teldrive_instance_1_url", null)
                ?: getString(PREF_LEGACY_API_URL, null)
                ?: getString(PREF_BASE_URL_KEY, null)?.takeIf { it.trimEnd('/') != DEFAULT_BASE_URL }
            if (!legacyUrl.isNullOrBlank()) edit().putString(PREF_SERVER_URL, legacyUrl).apply()
        }
        if (!contains(PREF_CUSTOM_LABEL)) {
            getString("teldrive_instance_1_name", null)?.takeIf { it.isNotBlank() && it != "인스턴스 1" }
                ?.let { edit().putString(PREF_CUSTOM_LABEL, it).apply() }
        }
        if (!contains(PREF_ROOT_ID)) {
            getString("teldrive_instance_1_root_id", null)?.let { edit().putString(PREF_ROOT_ID, it).apply() }
        }
        if (!contains(PREF_ROOT_NAME)) {
            getString("teldrive_instance_1_root_name", null)?.let { edit().putString(PREF_ROOT_NAME, it).apply() }
        }
    }
    private val settingsScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val currentShares = ConcurrentHashMap<Int, ConfiguredShare>()

    private val SharedPreferences.displayName
        get() = getString(PREF_CUSTOM_LABEL, suffix)?.trim().orEmpty().ifBlank { suffix }

    override val name by lazy { "Teldrive (${preferences.displayName})" }
    override val lang = "all"
    override val versionId = 1
    override val id by lazy {
        if (suffix == "1") LEGACY_SOURCE_ID else {
            val bytes = MessageDigest.getInstance("MD5").digest("teldrive ($suffix)/all/$versionId".toByteArray())
            (0..7).map { bytes[it].toLong() and 0xff shl 8 * (7 - it) }.reduce(Long::or) and Long.MAX_VALUE
        }
    }

    override val baseUrl: String
        get() = instanceSettings(1).apiUrl.toHttpUrlOrNull()?.toString() ?: DEFAULT_BASE_URL

    private fun instanceSettings(index: Int): InstanceSettings {
        val url = preferences.getString(PREF_SERVER_URL, DEFAULT_API_URL) ?: DEFAULT_API_URL
        val key = preferences.getString(PREF_API_KEY, "")!!
        return InstanceSettings(
            index,
            preferences.displayName,
            url.trim().trimEnd('/'),
            key.trim(),
            preferences.getString(PREF_ROOT_ID, null),
            preferences.getString(PREF_ROOT_NAME, ROOT_FOLDER_NAME) ?: ROOT_FOLDER_NAME,
        )
    }

    private fun configuredInstances(): List<InstanceSettings> {
        val configured = instanceSettings(1)
        if (configured.apiUrl.toHttpUrlOrNull() == null || configured.apiKey.isBlank()) {
            throw Exception("Teldrive 인스턴스 설정에서 API URL과 API Key를 입력하세요.")
        }
        return listOf(configured)
    }

    private fun share(index: Int): Share {
        val settings = instanceSettings(1)
        if (settings.apiUrl.toHttpUrlOrNull() == null) throw Exception("${settings.name}: API URL을 입력하세요.")
        if (settings.apiKey.isBlank()) throw Exception("${settings.name}: API Key를 입력하세요.")
        currentShares[index]?.takeIf { it.settings == settings }?.let { return it.share }
        return TeldriveShare(client, settings.apiUrl, settings.apiKey, settings.rootFolderId)
            .also { currentShares[index] = ConfiguredShare(settings, it) }
    }

    private val host get() = "s$id$HOST_SUFFIX"

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(::intercept)

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val folders = configuredInstances().flatMap { instance ->
            seriesFolders(instance.index).map { instance.index to it }
        }.sortedByDescending { it.second.lastModified }
            .map { (instance, file) -> file.toSManga(instance) }
        return MangasPage(folders, false)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val sort = filters.firstInstanceOrNull<SortFilter>()
        val folders = configuredInstances().flatMap { instance ->
            seriesFolders(instance.index)
                .filter { it.name.contains(query, ignoreCase = true) }
                .map { instance.index to it }
        }.let { files ->
            if (sort?.byDate == true) files.sortedBy { it.second.lastModified }
            else files.sortedWith(compareBy(NATURAL_ORDER) { it.second.name })
        }.let { if (sort?.ascending == false) it.reversed() else it }
            .map { (instance, file) -> file.toSManga(instance) }
        return MangasPage(folders, false)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val scoped = decodePath(manga.url, manga.memo[MEMO_INSTANCE]?.long?.toInt())
        val source = share(scoped.instance)
        val files = source.list(scoped.path)
        val chapterFiles = files.filter { it.isChapter }
        return SMangaUpdate(
            manga = { if (fetchDetails) mangaDetails(manga, scoped.instance, scoped.path, source, files, chapterFiles) else manga },
            chapters = { if (fetchChapters) chapterList(scoped.instance, scoped.path, source, chapterFiles, chapters) else chapters },
        )
    }

    private suspend fun mangaDetails(
        manga: SManga,
        instance: Int,
        path: String,
        source: Share,
        files: List<RemoteFile>,
        chapterFiles: List<RemoteFile>,
    ): SManga {
        manga.memo = buildJsonObject { put(MEMO_INSTANCE, instance) }
        manga.thumbnailUrl = coverUrl(instance, path)
        if (files.any { !it.isDirectory && it.name == ComicInfo.FILE_NAME }) {
            ComicInfo.parse(source.read("$path/${ComicInfo.FILE_NAME}")).applyTo(manga)
            manga.title = displayTitle(instance, manga.title)
            return manga
        }
        val first = chapterFiles.filter { !it.isEmptyFile && (it.format == Format.ZIP || it.format == Format.EPUB) }
            .minWithOrNull(compareBy(NATURAL_ORDER) { it.name })
            ?: return manga
        val chapterPath = "$path/${first.name}"
        if (first.format == Format.EPUB) {
            damagedAsNull { Epub.open(source, chapterPath) }?.applyTo(manga)
        } else {
            chapterComicInfo(chapterPath, first, source)?.applyTo(manga)
        }
        manga.title = displayTitle(instance, manga.title)
        return manga
    }

    private suspend fun chapterList(
        instance: Int,
        mangaPath: String,
        source: Share,
        chapterFiles: List<RemoteFile>,
        known: List<SChapter>,
    ): List<SChapter> {
        val knownByUrl = known.associateBy { it.url }
        val permits = Semaphore(METADATA_READS)
        return coroutineScope {
            chapterFiles.sortedWith(compareByDescending(NATURAL_ORDER) { it.name }).map { file ->
                async {
                    val path = "$mangaPath/${file.name}"
                    val scopedPath = encodePath(instance, path)
                    val previous = knownByUrl[scopedPath]
                    SChapter.create().apply {
                        url = scopedPath
                        name = if (file.isDirectory) file.name else file.name.substringBeforeLast('.')
                        dateUpload = file.lastModified
                        memo = buildJsonObject {
                            put(MEMO_SIZE, file.size)
                            put(MEMO_MODIFIED, file.lastModified)
                            put(MEMO_INSTANCE, instance)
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
                            permits.withPermit { readMetadata(path, file, source, this) }
                        }
                    }
                }
            }.awaitAll()
        }
    }

    private suspend fun readMetadata(path: String, file: RemoteFile, source: Share, chapter: SChapter) {
        if (file.isEmptyFile) return
        when (file.format) {
            Format.EPUB -> damagedAsNull { Epub.open(source, path) }?.applyTo(chapter)
            Format.ZIP, Format.FOLDER -> chapterComicInfo(path, file, source)?.applyTo(chapter)
            Format.UNSUPPORTED, null -> Unit
        }
    }

    private suspend fun chapterComicInfo(path: String, file: RemoteFile, source: Share): ComicInfo? = if (file.isDirectory) {
        source.list(path).firstOrNull { !it.isDirectory && it.name == ComicInfo.FILE_NAME }
            ?.let { ComicInfo.parse(source.read("$path/${it.name}")) }
    } else {
        damagedAsNull {
            source.zipDirectory(path).entries.firstOrNull { it.name == ComicInfo.FILE_NAME }
                ?.let { ComicInfo.parse(source.readZipEntry(path, it).buffer()) }
        }
    }

    private inline fun <T> damagedAsNull(read: () -> T?): T? = try {
        read()
    } catch (_: ZipException) {
        null
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val scoped = decodePath(chapter.url, chapter.memo[MEMO_INSTANCE]?.long?.toInt())
        val instance = scoped.instance
        val source = share(instance)
        val path = scoped.path
        return when (path.format ?: Format.FOLDER) {
            Format.ZIP -> source.zipDirectory(path).entries
                .filter { it.name.isImage() && !it.name.isJunk() }
                .sortedWith(compareBy(NATURAL_ORDER) { it.name })
                .mapIndexed { index, entry -> Page(index, imageUrl = entryUrl(instance, path, entry)) }

            Format.EPUB -> Epub.open(source, path)?.images().orEmpty()
                .mapIndexed { index, entry -> Page(index, imageUrl = entryUrl(instance, path, entry)) }

            Format.UNSUPPORTED -> throw Exception("Only CBZ/ZIP, EPUB and folders of images can be read; convert ${path.substringAfterLast('.')} archives to CBZ")

            Format.FOLDER -> source.list(path)
                .filter { !it.isDirectory && it.name.isImage() && !it.name.isHidden() }
                .sortedWith(compareBy(NATURAL_ORDER) { it.name })
                .mapIndexed { index, file -> Page(index, imageUrl = fileUrl(instance, "$path/${file.name}")) }
        }
    }

    override fun getMangaUrl(manga: SManga): String {
        val scoped = decodePath(manga.url, manga.memo[MEMO_INSTANCE]?.long?.toInt())
        return share(scoped.instance).url(scoped.path)
    }

    override fun getChapterUrl(chapter: SChapter): String {
        val scoped = decodePath(chapter.url, chapter.memo[MEMO_INSTANCE]?.long?.toInt())
        return share(scoped.instance).url(scoped.path)
    }

    override fun getFilterList(data: JsonElement?) = FilterList(SortFilter())

    private suspend fun seriesFolders(instance: Int): List<RemoteFile> =
        share(instance).list("").filter { it.isDirectory && !it.name.isHidden() }

    private fun RemoteFile.toSManga(instance: Int) = SManga.create().apply {
        url = encodePath(instance, name)
        title = displayTitle(instance, name)
        thumbnailUrl = coverUrl(instance, name)
        memo = buildJsonObject { put(MEMO_INSTANCE, instance) }
    }

    private fun displayTitle(instance: Int, title: String): String = title

    private fun encodePath(instance: Int, path: String) = if (instance == 1) path else "i$instance|$path"

    private fun decodePath(value: String, fallbackInstance: Int? = null): ScopedPath {
        val prefix = value.substringBefore('|')
        val index = if (value.contains('|') && prefix.startsWith('i')) prefix.drop(1).toIntOrNull() else null
        return if (index != null && index in 2..MAX_INSTANCES) {
            ScopedPath(index, value.substringAfter('|'))
        } else {
            ScopedPath(fallbackInstance ?: 1, value)
        }
    }

    private fun localUrl(kind: String, instance: Int) = HttpUrl.Builder()
        .scheme("https")
        .host(host)
        .addPathSegment(kind)
        .addQueryParameter("instance", instance.toString())

    private fun coverUrl(instance: Int, series: String) =
        localUrl(KIND_COVER, instance).addQueryParameter("path", series).build().toString()

    private fun fileUrl(instance: Int, path: String) =
        localUrl(KIND_FILE, instance).addQueryParameter("path", path).build().toString()

    private fun entryUrl(instance: Int, path: String, entry: Entry) = localUrl(KIND_ENTRY, instance)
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

        val instance = url.queryParameter("instance")?.toIntOrNull() ?: 1
        val image = try {
            runBlocking { open(url, instance) }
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

    private suspend fun open(url: HttpUrl, instance: Int): Pair<String, BufferedSource>? {
        val source = share(instance)
        val path = url.queryParameter("path")!!
        return when (url.pathSegments.first()) {
            KIND_FILE -> path.substringAfterLast('/') to source.read(path)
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
                    source.readZipEntry(path, entry, verify = true)
                } catch (e: IOException) {
                    if (e !is ZipException && e !is EOFException) throw e
                    val current = source.zipDirectory(path).entries.firstOrNull { it.name == name } ?: return null
                    source.readZipEntry(path, current, verify = true)
                }
                name to content.buffer()
            }
            KIND_COVER -> cover(instance, path)
            else -> null
        }
    }

    private suspend fun cover(instance: Int, series: String): Pair<String, BufferedSource>? {
        val source = share(instance)
        val files = source.list(series)
        files.firstOrNull {
            !it.isDirectory && it.name.substringBeforeLast('.').equals("cover", ignoreCase = true) && it.name.isImage()
        }?.let { return it.name to source.read("$series/${it.name}") }
        val first = files.filter { it.isChapter && it.format != Format.UNSUPPORTED && !it.isEmptyFile }
            .minWithOrNull(compareBy(NATURAL_ORDER) { it.name })
            ?: return null
        val chapter = "$series/${first.name}"
        if (first.format == Format.EPUB) {
            val image = Epub.open(source, chapter)?.firstImage() ?: return null
            return image.name to source.readZipEntry(chapter, image).buffer()
        }
        val chapterModel = SChapter.create().apply {
            url = encodePath(instance, chapter)
            memo = buildJsonObject { put(MEMO_INSTANCE, instance) }
        }
        val page = getPageList(chapterModel).firstOrNull() ?: return null
        return open(page.imageUrl!!.toHttpUrl(), instance)
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        if (suffix == "1") {
            screen.addListPreference(
                key = EXTRA_SOURCES_COUNT_KEY,
                default = EXTRA_SOURCES_COUNT_DEFAULT,
                title = "인스턴스 개수",
                summary = "생성할 Teldrive 확장앱 인스턴스 수입니다. 변경 후 앱을 재시작하세요.",
                entries = (1..MAX_INSTANCES).map { "${it}개" },
                entryValues = (1..MAX_INSTANCES).map(Int::toString),
                restartRequired = true,
            )
        }

        val current = instanceSettings(1)
        EditTextPreference(screen.context).apply {
            key = PREF_CUSTOM_LABEL
            title = "인스턴스 이름"
            summary = "확장앱 이름에 표시할 이름입니다. 변경 후 앱을 재시작하세요. (${preferences.displayName})"
            dialogTitle = title
            setDefaultValue(suffix)
            setOnPreferenceChangeListener { _, value ->
                summary = (value as String).trim().ifBlank { suffix }
                true
            }
        }.also(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = PREF_SERVER_URL
            title = "API URL"
            summary = current.apiUrl.ifBlank { DEFAULT_API_URL }
            dialogTitle = title
            setDefaultValue(DEFAULT_API_URL)
            setOnBindEditTextListener {
                it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                it.hint = DEFAULT_API_URL
                it.setHorizontallyScrolling(true)
            }
            setOnPreferenceChangeListener { _, value ->
                val text = (value as String).trim()
                val valid = text == DEFAULT_API_URL || text.toHttpUrlOrNull() != null
                if (valid) summary = text
                valid
            }
        }.also(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = PREF_API_KEY
            title = "API Key"
            summary = if (current.apiKey.isEmpty()) "X-Api-Key" else "설정됨"
            dialogTitle = title
            setOnBindEditTextListener {
                it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            setOnPreferenceChangeListener { _, value ->
                summary = if ((value as String).isBlank()) "X-Api-Key" else "설정됨"
                true
            }
        }.also(screen::addPreference)

        Preference(screen.context).apply {
            key = PREF_ROOT_PICKER
            title = "루트 폴더"
            summary = current.rootFolderName
            setOnPreferenceClickListener {
                showFolderPicker(screen.context, 1, "", this)
                true
            }
        }.also(screen::addPreference)
    }

    private fun showFolderPicker(context: android.content.Context, instance: Int, path: String, rootPreference: Preference) {
        val settings = instanceSettings(instance)
        if (settings.apiUrl.toHttpUrlOrNull() == null || settings.apiKey.isBlank()) {
            Toast.makeText(context, "먼저 인스턴스의 API URL과 API Key를 입력하세요.", Toast.LENGTH_LONG).show()
            return
        }
        settingsScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val browser = TeldriveShare(client, settings.apiUrl, settings.apiKey)
                    browser.list(path).filter { it.isDirectory && !it.name.isHidden() } to browser.folder(path)
                }
            }
            result.onSuccess { (folders, currentFolder) ->
                val labels = buildList {
                    if (path.isNotBlank()) add(".. (상위 폴더)")
                    addAll(folders.map { "폴더 · " + it.name })
                }.toTypedArray()
                AlertDialog.Builder(context)
                    .setTitle("루트 폴더 선택 · " + path.ifBlank { ROOT_FOLDER_NAME })
                    .setItems(labels) { _, which ->
                        val parentOffset = if (path.isBlank()) 0 else 1
                        if (parentOffset == 1 && which == 0) {
                            showFolderPicker(context, instance, path.substringBeforeLast('/', ""), rootPreference)
                        } else {
                            val folder = folders[which - parentOffset]
                            val childPath = if (path.isBlank()) folder.name else "$path/" + folder.name
                            showFolderPicker(context, instance, childPath, rootPreference)
                        }
                    }
                    .setPositiveButton("현재 폴더 선택") { _, _ ->
                        val editor = preferences.edit()
                        if (currentFolder == null) editor.remove(PREF_ROOT_ID)
                        else editor.putString(PREF_ROOT_ID, currentFolder.id)
                        editor.putString(PREF_ROOT_NAME, path.substringAfterLast('/').ifBlank { ROOT_FOLDER_NAME }).apply()
                        rootPreference.summary = path.substringAfterLast('/').ifBlank { ROOT_FOLDER_NAME }
                        Toast.makeText(context, "루트 폴더를 저장했습니다.", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("취소", null)
                    .show()
            }.onFailure {
                Toast.makeText(context, "폴더 목록을 불러오지 못했습니다: " + it.message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private data class ScopedPath(val instance: Int, val path: String)

    private data class InstanceSettings(
        val index: Int,
        val name: String,
        val apiUrl: String,
        val apiKey: String,
        val rootFolderId: String?,
        val rootFolderName: String,
    )

    private class ConfiguredShare(val settings: InstanceSettings, val share: Share)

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

    internal fun migrateLegacyInstance(oldPreferences: android.content.SharedPreferences, index: Int) {
        val editor = preferences.edit()
        if (!preferences.contains(PREF_SERVER_URL)) {
            oldPreferences.getString(legacyUrlKey(index), null)?.takeIf { it.isNotBlank() }
                ?.let { editor.putString(PREF_SERVER_URL, it) }
        }
        if (!preferences.contains(PREF_API_KEY)) {
            oldPreferences.getString(legacyKeyKey(index), null)?.takeIf { it.isNotBlank() }
                ?.let { editor.putString(PREF_API_KEY, it) }
        }
        if (!preferences.contains(PREF_CUSTOM_LABEL)) {
            oldPreferences.getString(legacyNameKey(index), null)
                ?.takeIf { it.isNotBlank() && it != "인스턴스 $index" }
                ?.let { editor.putString(PREF_CUSTOM_LABEL, it) }
        }
        if (!preferences.contains(PREF_ROOT_ID)) {
            oldPreferences.getString(legacyRootIdKey(index), null)?.let { editor.putString(PREF_ROOT_ID, it) }
        }
        if (!preferences.contains(PREF_ROOT_NAME)) {
            oldPreferences.getString(legacyRootNameKey(index), null)?.let { editor.putString(PREF_ROOT_NAME, it) }
        }
        editor.apply()
    }

    companion object {
        private const val LEGACY_SOURCE_ID = 5819495366209846687L
        private const val PREF_API_KEY = "teldrive_api_key"
        private const val PREF_LEGACY_API_URL = "teldrive_api_url"
        private const val PREF_BASE_URL_KEY = "overrideBaseUrl"
        private const val PREF_SERVER_URL = "teldrive_server_url"
        private const val PREF_CUSTOM_LABEL = "pref_label"
        private const val PREF_ROOT_ID = "teldrive_root_folder_id"
        private const val PREF_ROOT_NAME = "teldrive_root_folder_name"
        private const val PREF_ROOT_PICKER = "teldrive_root_folder_picker"
        internal const val EXTRA_SOURCES_COUNT_KEY = "extraSourcesCount"
        internal const val EXTRA_SOURCES_COUNT_DEFAULT = "1"
        private const val DEFAULT_BASE_URL = "https://example.com/api"
        private const val DEFAULT_API_URL = "http://"
        private const val ROOT_FOLDER_NAME = "전체 폴더"
        internal const val MAX_INSTANCES = 10

        private fun legacyNameKey(index: Int) = "teldrive_instance_${index}_name"
        private fun legacyUrlKey(index: Int) = "teldrive_instance_${index}_url"
        private fun legacyKeyKey(index: Int) = if (index == 1) PREF_API_KEY else "teldrive_instance_${index}_key"
        private fun legacyRootIdKey(index: Int) = "teldrive_instance_${index}_root_id"
        private fun legacyRootNameKey(index: Int) = "teldrive_instance_${index}_root_name"

        private const val HOST_SUFFIX = ".teldrive.invalid"
        private const val KIND_FILE = "file"
        private const val KIND_ENTRY = "entry"
        private const val KIND_COVER = "cover"

        private const val MEMO_INSTANCE = "instance"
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