package eu.kanade.tachiyomi.extension.all.teldrive

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SManga
import keiyoushi.utils.firstInstanceOrNull

internal class TeldriveCatalog(
    private val configuredInstances: () -> List<InstanceSettings>,
    private val seriesFolders: suspend (Int) -> List<RemoteFile>,
    private val toSManga: (Int, RemoteFile) -> SManga,
) {
    suspend fun latest(): MangasPage {
        val folders = configuredInstances().flatMap { instance ->
            seriesFolders(instance.index).map { instance.index to it }
        }.sortedByDescending { it.second.lastModified }
            .map { (instance, file) -> toSManga(instance, file) }
        return MangasPage(folders, false)
    }

    suspend fun search(query: String, filters: FilterList): MangasPage {
        val sort = filters.firstInstanceOrNull<SortFilter>()
        val folders = configuredInstances().flatMap { instance ->
            seriesFolders(instance.index)
                .filter { it.name.contains(query, ignoreCase = true) }
                .map { instance.index to it }
        }.let { files ->
            if (sort?.byDate == true) files.sortedBy { it.second.lastModified }
            else files.sortedWith(compareBy(NATURAL_ORDER) { it.second.name })
        }.let { if (sort?.ascending == false) it.reversed() else it }
            .map { (instance, file) -> toSManga(instance, file) }
        return MangasPage(folders, false)
    }
}
