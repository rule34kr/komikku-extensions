package eu.kanade.tachiyomi.extension.all.teldrive

import kotlinx.serialization.Serializable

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

