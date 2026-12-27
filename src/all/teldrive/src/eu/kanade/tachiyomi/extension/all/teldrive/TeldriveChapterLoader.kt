package eu.kanade.tachiyomi.extension.all.teldrive

import keiyoushi.source.model.SChapter
import keiyoushi.utils.long
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal class TeldriveChapterLoader(
    private val paths: TeldrivePaths,
    private val metadataReader: TeldriveMetadataReader,
    private val memoSizeKey: String,
    private val memoModifiedKey: String,
    private val memoInstanceKey: String,
) {
    suspend fun load(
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
                    val scopedPath = paths.encode(instance, path)
                    val previous = knownByUrl[scopedPath]
                    SChapter.create().apply {
                        url = scopedPath
                        name = if (file.isDirectory) file.name else file.name.substringBeforeLast('.')
                        dateUpload = file.lastModified
                        memo = buildJsonObject {
                            put(memoSizeKey, file.size)
                            put(memoModifiedKey, file.lastModified)
                            put(memoInstanceKey, instance)
                        }
                        if (previous != null &&
                            previous.memo[memoSizeKey]?.long == file.size &&
                            previous.memo[memoModifiedKey]?.long == file.lastModified
                        ) {
                            name = previous.name
                            chapterNumber = previous.chapterNumber
                            scanlators = previous.scanlators
                            dateUpload = previous.dateUpload
                        } else {
                            permits.withPermit { metadataReader.readChapterMetadata(path, file, source, this) }
                        }
                    }
                }
            }.awaitAll()
        }
    }
}
