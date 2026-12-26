package eu.kanade.tachiyomi.extension.all.teldrive

import keiyoushi.zip.Entry
import keiyoushi.zip.ZipDirectory
import keiyoushi.zip.dataRange
import keiyoushi.zip.readEntry
import okio.BufferedSource
import okio.Source
import java.util.zip.ZipException

interface Share {
    suspend fun list(path: String): List<RemoteFile>
    suspend fun read(path: String, range: LongRange? = null): BufferedSource
    suspend fun zipDirectory(path: String): ZipDirectory
    fun url(path: String): String
}

class RemoteFile(
    val id: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
)

suspend fun Share.readZipEntry(path: String, entry: Entry, verify: Boolean = false): Source {
    val raw = read(path, entry.dataRange)
    if (verify && !raw.peek().hasLocalHeader(entry.name)) {
        raw.close()
        throw ZipException("${entry.name} moved in $path")
    }
    return readEntry(raw, entry.compressedSize, entry.method)
}

private fun BufferedSource.hasLocalHeader(name: String): Boolean {
    if (!request(LOCAL_HEADER_LENGTH.toLong()) || readIntLe() != LOCAL_HEADER_SIGNATURE) return false
    skip(LOCAL_HEADER_NAME_LENGTH_OFFSET - 4L)
    val nameLength = readShortLe().toLong() and 0xFFFF
    skip(LOCAL_HEADER_LENGTH - LOCAL_HEADER_NAME_LENGTH_OFFSET - 2L)
    return request(nameLength) && readUtf8(nameLength) == name
}

private const val LOCAL_HEADER_SIGNATURE = 0x04034b50
private const val LOCAL_HEADER_LENGTH = 30
private const val LOCAL_HEADER_NAME_LENGTH_OFFSET = 26