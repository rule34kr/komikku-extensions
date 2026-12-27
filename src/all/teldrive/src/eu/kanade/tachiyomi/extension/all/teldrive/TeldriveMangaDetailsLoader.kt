package eu.kanade.tachiyomi.extension.all.teldrive

import keiyoushi.source.model.SManga

internal class TeldriveMangaDetailsLoader(
    private val metadataReader: TeldriveMetadataReader,
) {
    suspend fun load(
        manga: SManga,
        path: String,
        source: Share,
        files: List<RemoteFile>,
        chapterFiles: List<RemoteFile>,
    ): Boolean {
        if (files.any { !it.isDirectory && it.name == ComicInfo.FILE_NAME }) {
            metadataReader.readComicInfoFile("$path/${ComicInfo.FILE_NAME}", source).applyTo(manga)
            return true
        }
        val first = chapterFiles.filter { !it.isEmptyFile && (it.format == Format.ZIP || it.format == Format.EPUB) }
            .minWithOrNull(compareBy(NATURAL_ORDER) { it.name })
            ?: return false
        val chapterPath = "$path/${first.name}"
        if (first.format == Format.EPUB) {
            metadataReader.readEpubMetadata(chapterPath, source)?.applyTo(manga)
        } else {
            metadataReader.readComicInfo(chapterPath, first, source)?.applyTo(manga)
        }
        return true
    }
}