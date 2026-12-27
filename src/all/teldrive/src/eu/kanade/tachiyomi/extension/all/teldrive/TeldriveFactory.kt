package eu.kanade.tachiyomi.extension.all.teldrive

import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceFactory

@Suppress("unused")
class TeldriveFactory : SourceFactory {
    override fun createSources(): List<Source> {
        val first = Teldrive("1", SOURCE_IDS[0])
        val preferences = first.preferences
        val savedCount = preferences.getString(Teldrive.EXTRA_SOURCES_COUNT_KEY, null)
        val migrateOldDefault = !preferences.getBoolean(PREF_COUNT_INITIALIZED, false) && savedCount == "1"
        val count = if (migrateOldDefault) {
            Teldrive.EXTRA_SOURCES_COUNT_DEFAULT.toInt()
        } else {
            (savedCount ?: Teldrive.EXTRA_SOURCES_COUNT_DEFAULT).toIntOrNull()
                ?.coerceIn(1, Teldrive.MAX_INSTANCES)
                ?: Teldrive.EXTRA_SOURCES_COUNT_DEFAULT.toInt()
        }

        preferences.edit()
            .putBoolean(PREF_COUNT_INITIALIZED, true)
            .putString(Teldrive.EXTRA_SOURCES_COUNT_KEY, count.toString())
            .apply()

        return buildList(count) {
            add(first)
            for (index in 2..count) {
                val source = Teldrive(index.toString(), SOURCE_IDS[index - 1])
                TeldriveInstanceMigrator.migrate(source.preferences, first.preferences, index)
                add(source)
            }
        }
    }

    private companion object {
        const val PREF_COUNT_INITIALIZED = "teldrive_instance_count_initialized"

        val SOURCE_IDS = longArrayOf(
            5819495366209846687L,
            5748254415763359382L,
            5047828311580099984L,
            7426690357675189201L,
            8403475926545195074L,
            741281696112899937L,
            375734556146472187L,
            7730217944579696978L,
            8704608051171024206L,
            5727409459880724166L,
        )
    }
}
