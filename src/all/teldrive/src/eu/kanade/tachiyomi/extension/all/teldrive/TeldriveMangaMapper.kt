package eu.kanade.tachiyomi.extension.all.teldrive

import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal class TeldriveMangaMapper(
    private val paths: TeldrivePaths,
    private val displayTitle: (Int, String) -> String,
) {
    fun map(instance: Int, file: RemoteFile): SManga = SManga.create().apply {
        url = paths.encode(instance, file.name)
        title = displayTitle(instance, file.name)
        thumbnailUrl = paths.cover(instance, file.name)
        memo = buildJsonObject { put(Teldrive.MEMO_INSTANCE, instance) }
    }
}
