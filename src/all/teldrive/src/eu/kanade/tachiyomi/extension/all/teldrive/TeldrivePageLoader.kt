package eu.kanade.tachiyomi.extension.all.teldrive

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.utils.long

internal class TeldrivePageLoader(
    private val paths: TeldrivePaths,
    private val share: (Int) -> Share,
    private val instanceMemoKey: String,
) {
    suspend fun load(chapter: SChapter): List<Page> {
        val scoped = paths.decode(chapter.url, chapter.memo[instanceMemoKey]?.long?.toInt())
        val instance = scoped.instance
        val source = share(instance)
        val path = scoped.path
        return when (path.format ?: Format.FOLDER) {
            Format.ZIP -> source.zipDirectory(path).entries
                .filter { it.name.isImage() && !it.name.isJunk() }
                .sortedWith(compareBy(NATURAL_ORDER) { it.name })
                .mapIndexed { index, entry -> Page(index, imageUrl = paths.entry(instance, path, entry)) }

            Format.EPUB -> Epub.open(source, path)?.images().orEmpty()
                .mapIndexed { index, entry -> Page(index, imageUrl = paths.entry(instance, path, entry)) }

            Format.UNSUPPORTED -> throw Exception("Only CBZ/ZIP, EPUB and folders of images can be read; convert ${path.substringAfterLast('.')} archives to CBZ")

            Format.FOLDER -> source.list(path)
                .filter { !it.isDirectory && it.name.isImage() && !it.name.isHidden() }
                .sortedWith(compareBy(NATURAL_ORDER) { it.name })
                .mapIndexed { index, file -> Page(index, imageUrl = paths.file(instance, "$path/${file.name}")) }
        }
    }
}
