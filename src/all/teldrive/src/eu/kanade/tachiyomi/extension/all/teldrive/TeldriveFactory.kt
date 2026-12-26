package eu.kanade.tachiyomi.extension.all.teldrive

import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceFactory

@Suppress("unused")
class TeldriveFactory : SourceFactory {
    override fun createSources(): List<Source> {
        val first = Teldrive("1")
        val legacyCount = first.preferences.getString("teldrive_instance_count", null)
        val count = (
            first.preferences.getString(Teldrive.EXTRA_SOURCES_COUNT_KEY, null)
                ?: legacyCount
                ?: Teldrive.EXTRA_SOURCES_COUNT_DEFAULT
            ).toIntOrNull()?.coerceIn(1, Teldrive.MAX_INSTANCES) ?: 1

        first.preferences.edit()
            .putString(Teldrive.EXTRA_SOURCES_COUNT_KEY, count.toString())
            .apply()

        return buildList(count) {
            add(first)
            for (index in 2..count) {
                val source = Teldrive(index.toString())
                source.migrateLegacyInstance(first.preferences, index)
                add(source)
            }
        }
    }
}
