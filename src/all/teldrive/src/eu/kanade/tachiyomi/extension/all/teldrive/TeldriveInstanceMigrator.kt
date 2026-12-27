package eu.kanade.tachiyomi.extension.all.teldrive

import android.content.SharedPreferences

internal object TeldriveInstanceMigrator {
    fun migratePrimary(preferences: SharedPreferences) {
        if (!preferences.contains(Teldrive.PREF_SERVER_URL)) {
            val legacyUrl = preferences.getString("teldrive_instance_1_url", null)
                ?: preferences.getString("teldrive_api_url", null)
                ?: preferences.getString("overrideBaseUrl", null)
                    ?.takeIf { it.trimEnd('/') != "https://example.com/api" }
            if (!legacyUrl.isNullOrBlank()) {
                preferences.edit().putString(Teldrive.PREF_SERVER_URL, legacyUrl).apply()
            }
        }
        if (!preferences.contains(Teldrive.PREF_CUSTOM_LABEL)) {
            preferences.getString("teldrive_instance_1_name", null)
                ?.takeIf { it.isNotBlank() && it != "인스턴스 1" }
                ?.let { preferences.edit().putString(Teldrive.PREF_CUSTOM_LABEL, it).apply() }
        }
        if (!preferences.contains(Teldrive.PREF_ROOT_ID)) {
            preferences.getString("teldrive_instance_1_root_id", null)
                ?.let { preferences.edit().putString(Teldrive.PREF_ROOT_ID, it).apply() }
        }
        if (!preferences.contains(Teldrive.PREF_ROOT_NAME)) {
            preferences.getString("teldrive_instance_1_root_name", null)
                ?.let { preferences.edit().putString(Teldrive.PREF_ROOT_NAME, it).apply() }
        }
    }

    fun migrate(
        preferences: SharedPreferences,
        oldPreferences: SharedPreferences,
        index: Int,
    ) {
        val editor = preferences.edit()
        if (!preferences.contains(Teldrive.PREF_SERVER_URL)) {
            oldPreferences.getString(legacyUrlKey(index), null)?.takeIf { it.isNotBlank() }
                ?.let { editor.putString(Teldrive.PREF_SERVER_URL, it) }
        }
        if (!preferences.contains(Teldrive.PREF_API_KEY)) {
            oldPreferences.getString(legacyKeyKey(index), null)?.takeIf { it.isNotBlank() }
                ?.let { editor.putString(Teldrive.PREF_API_KEY, it) }
        }
        if (!preferences.contains(Teldrive.PREF_CUSTOM_LABEL)) {
            oldPreferences.getString(legacyNameKey(index), null)
                ?.takeIf { it.isNotBlank() && it != "인스턴스 $index" }
                ?.let { editor.putString(Teldrive.PREF_CUSTOM_LABEL, it) }
        }
        if (!preferences.contains(Teldrive.PREF_ROOT_ID)) {
            oldPreferences.getString(legacyRootIdKey(index), null)?.let { editor.putString(Teldrive.PREF_ROOT_ID, it) }
        }
        if (!preferences.contains(Teldrive.PREF_ROOT_NAME)) {
            oldPreferences.getString(legacyRootNameKey(index), null)?.let { editor.putString(Teldrive.PREF_ROOT_NAME, it) }
        }
        editor.apply()
    }

    private fun legacyNameKey(index: Int) = "teldrive_instance_${index}_name"
    private fun legacyUrlKey(index: Int) = "teldrive_instance_${index}_url"
    private fun legacyKeyKey(index: Int) = if (index == 1) Teldrive.PREF_API_KEY else "teldrive_instance_${index}_key"
    private fun legacyRootIdKey(index: Int) = "teldrive_instance_${index}_root_id"
    private fun legacyRootNameKey(index: Int) = "teldrive_instance_${index}_root_name"
}
