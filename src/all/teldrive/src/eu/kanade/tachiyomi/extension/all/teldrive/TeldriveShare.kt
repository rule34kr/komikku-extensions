package eu.kanade.tachiyomi.extension.all.teldrive

import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.utils.parseAs
import keiyoushi.zip.ZipDirectory
import keiyoushi.zip.rangeSource
import keiyoushi.zip.zipDirectory
import kotlinx.serialization.Serializable
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okio.BufferedSource
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

class TeldriveShare(
    private val client: OkHttpClient,
    baseUrl: String,
    apiKey: String,
    private val rootFolderId: String? = null,
) : Share {
    private val root = baseUrl.trim().trimEnd('/').toHttpUrl()
    private val headers = Headers.Builder()
        .add("Accept", "application/json")
        .add("X-Api-Key", apiKey)
        .build()
    private val contentHeaders = Headers.Builder().add("X-Api-Key", apiKey).add("Accept", "*/*").build()
    private val filesByPath = ConcurrentHashMap<String, RemoteFile>()

    override suspend fun list(path: String): List<RemoteFile> {
        val parent = if (path.isBlank()) null else resolveFolder(path)
        val parentId = parent?.id ?: if (path.isBlank()) rootFolderId else null
        val result = mutableListOf<RemoteFile>()
        var cursor: String? = null
        do {
            val url = root.newBuilder()
                .addPathSegment("v1")
                .addPathSegment("files")
                .addQueryParameter("scope", "folder")
                .addQueryParameter("status", "active")
                .addQueryParameter("limit", "2000")
                .addQueryParameter("sort", "name")
                .addQueryParameter("order", "asc")
                .apply {
                    parentId?.let { addQueryParameter("parentId", it) }
                    cursor?.let { addQueryParameter("cursor", it) }
                }
                .build()
            val response = client.get(url, headers, Fetch.NONE)
            val page = response.parseAs<TeldriveFilesResponse>()
            result += page.items.map { it.toRemoteFile() }
            cursor = page.nextCursor
        } while (cursor != null)

        result.forEach { file ->
            val childPath = if (path.isBlank()) file.name else "$path/${file.name}"
            filesByPath[childPath] = file
        }
        return result
    }

    override suspend fun read(path: String, range: LongRange?): BufferedSource {
        val file = resolveFile(path)
        val requestHeaders = if (range == null) contentHeaders else {
            contentHeaders.newBuilder().set("Range", "bytes=${range.first}-${range.last}").build()
        }
        val response = client.get(contentUrl(file), requestHeaders, Fetch.NONE)
        return if (range == null) response.body.source() else response.rangeSource()
    }

    override suspend fun zipDirectory(path: String): ZipDirectory {
        val file = resolveFile(path)
        return client.zipDirectory(contentUrl(file).toString(), contentHeaders)
    }

    override fun url(path: String): String {
        val file = filesByPath[path] ?: return root.toString()
        return root.newBuilder()
            .addPathSegment("v1")
            .addPathSegment("files")
            .addPathSegment(file.id)
            .build()
            .toString()
    }

    suspend fun folder(path: String): RemoteFile? = resolveFolder(path)

    private suspend fun resolveFolder(path: String): RemoteFile? {
        if (path.isBlank()) return null
        filesByPath[path]?.takeIf { it.isDirectory }?.let { return it }
        val parentPath = path.substringBeforeLast('/', "")
        val name = path.substringAfterLast('/')
        return list(parentPath).firstOrNull { it.isDirectory && it.name == name }
            ?: throw IllegalStateException("Teldrive folder not found: $path")
    }

    private suspend fun resolveFile(path: String): RemoteFile {
        filesByPath[path]?.let { return it }
        val parentPath = path.substringBeforeLast('/', "")
        val name = path.substringAfterLast('/')
        return list(parentPath).firstOrNull { !it.isDirectory && it.name == name }
            ?: throw IllegalStateException("Teldrive file not found: $path")
    }

    private fun contentUrl(file: RemoteFile): HttpUrl = root.newBuilder()
        .addPathSegment("v1")
        .addPathSegment("files")
        .addPathSegment(file.id)
        .addPathSegment("content")
        .addPathSegment(file.name)
        .build()

    private fun TeldriveFile.toRemoteFile() = RemoteFile(
        id = id,
        name = name,
        isDirectory = kind == "folder",
        size = size ?: 0L,
        lastModified = runCatching { Instant.parse(modTime).toEpochMilli() }.getOrDefault(0L),
    )
}

@Serializable
class TeldriveFilesResponse(
    val items: List<TeldriveFile> = emptyList(),
    val nextCursor: String? = null,
)

@Serializable
class TeldriveFile(
    val id: String,
    val parentId: String? = null,
    val name: String,
    val kind: String,
    val mimeType: String? = null,
    val size: Long? = null,
    val encryption: Boolean = false,
    val status: String = "active",
    val modTime: String = "",
    val parentPath: String? = null,
)