package eu.kanade.tachiyomi.extension.all.teldrive

import net.greypanther.natsort.CaseInsensitiveSimpleNaturalComparator
import okhttp3.MediaType.Companion.toMediaType

internal data class ScopedPath(val instance: Int, val path: String)

internal data class InstanceSettings(
    val index: Int,
    val name: String,
    val apiUrl: String,
    val apiKey: String,
    val rootFolderId: String?,
    val rootFolderName: String,
)

internal class ConfiguredShare(val settings: InstanceSettings, val share: Share)

internal enum class Format { FOLDER, ZIP, EPUB, UNSUPPORTED }

internal val RemoteFile.format: Format?
    get() = if (isDirectory) Format.FOLDER else name.fileFormat

internal val RemoteFile.isChapter: Boolean
    get() = !name.isHidden() && format != null

internal val RemoteFile.isEmptyFile: Boolean
    get() = !isDirectory && size == 0L

internal fun String.isHidden() = startsWith('.') || lowercase() in SYSTEM_FOLDERS

private val String.fileFormat: Format?
    get() = when (substringAfterLast('.', "").lowercase()) {
        "zip", "cbz" -> Format.ZIP
        "epub" -> Format.EPUB
        "rar", "cbr", "7z", "cb7", "tar", "cbt" -> Format.UNSUPPORTED
        else -> null
    }

internal fun String.isImage() = substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS

internal fun String.isJunk() = startsWith("__MACOSX/") || substringAfterLast('/').startsWith("._")

internal fun String.mimeType() = when (substringAfterLast('.').lowercase()) {
    "jpg", "jpeg" -> "image/jpeg"
    "heic" -> "image/heif"
    else -> "image/${substringAfterLast('.').lowercase()}"
}.toMediaType()

internal const val METADATA_READS = 4

internal val NATURAL_ORDER = CaseInsensitiveSimpleNaturalComparator.getInstance<String>()

private val SYSTEM_FOLDERS = setOf(
    "@eadir", "#recycle", "#snapshot", "@recycle", "@recently-snapshot",
    "\$recycle.bin", "system volume information",
)

private val IMAGE_EXTENSIONS = setOf(
    "avif", "gif", "heif", "heic", "jpg", "jpeg", "jxl", "png", "webp", "jp2", "jpx",
)
