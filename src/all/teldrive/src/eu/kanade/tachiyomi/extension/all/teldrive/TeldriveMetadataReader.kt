package eu.kanade.tachiyomi.extension.all.teldrive

import keiyoushi.source.model.SChapter
import okio.buffer
import java.util.zip.ZipException

internal class TeldriveMetadataReader {
    suspend fun readEpubMetadata(path: String, source: Share): Epub? =
        damagedAsNull { Epub.open(source, path) }

    suspend fun readChapterMetadata(path: String, file: RemoteFile, source: Share, chapter: SChapter) {
        if (file.isEmptyFile) return
        when (file.format) {
            Format.EPUB -> damagedAsNull { Epub.open(source, path) }?.applyTo(chapter)
            Format.ZIP, Format.FOLDER -> readComicInfo(path, file, source)?.applyTo(chapter)
            Format.UNSUPPORTED, null -> Unit
        }
    }

    suspend fun readComicInfoFile(path: String, source: Share): ComicInfo =
        ComicInfo.parse(source.read(path))

    suspend fun readComicInfo(path: String, file: RemoteFile, source: Share): ComicInfo? = if (file.isDirectory) {
        source.list(path).firstOrNull { !it.isDirectory && it.name == ComicInfo.FILE_NAME }
            ?.let { readComicInfoFile("$path/${it.name}", source) }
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
}