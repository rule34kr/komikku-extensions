package eu.kanade.tachiyomi.extension.all.teldrive

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.long
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal class TeldriveMangaUpdateLoader(
    private val paths: TeldrivePaths,
    private val share: (Int) -> Share,
    private val mangaDetailsLoader: TeldriveMangaDetailsLoader,
    private val chapterLoader: TeldriveChapterLoader,
    private val instanceMemoKey: String,
    private val displayTitle: (Int, String) -> String,
) {
    suspend fun load(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val scoped = paths.decode(manga.url, manga.memo[instanceMemoKey]?.long?.toInt())
        val source = share(scoped.instance)
        val files = source.list(scoped.path)
        val chapterFiles = files.filter { it.isChapter }
        return SMangaUpdate(
            manga = {
                if (fetchDetails) {
                    manga.memo = buildJsonObject { put(instanceMemoKey, scoped.instance) }
                    manga.thumbnailUrl = paths.cover(scoped.instance, scoped.path)
                    if (mangaDetailsLoader.load(manga, scoped.path, source, files, chapterFiles)) {
                        manga.title = displayTitle(scoped.instance, manga.title)
                    }
                    manga
                } else manga
            },
            chapters = {
                if (fetchChapters) chapterLoader.load(scoped.instance, scoped.path, source, chapterFiles, chapters)
                else chapters
            },
        )
    }
}
