package eu.kanade.tachiyomi.extension.all.teldrive

import android.content.SharedPreferences
import android.text.InputType
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceScreen
import kotlinx.coroutines.CoroutineScope
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal class TeldriveSettings(
    private val suffix: String,
    private val preferences: SharedPreferences,
    private val client: OkHttpClient,
    private val scope: CoroutineScope,
    private val instanceSettings: (Int) -> InstanceSettings,
) {
    private val SharedPreferences.displayName
        get() = getString(Teldrive.PREF_CUSTOM_LABEL, suffix)?.trim().orEmpty().ifBlank { suffix }

    fun setup(screen: PreferenceScreen) {
        if (suffix == "1") {
            ListPreference(screen.context).apply {
                key = Teldrive.EXTRA_SOURCES_COUNT_KEY
                title = "인스턴스 개수"
                summary = "생성할 Teldrive 확장앱 인스턴스 수입니다. 변경 후 앱을 재시작하세요."
                entries = (1..Teldrive.MAX_INSTANCES).map { "${it}개" }.toTypedArray()
                entryValues = (1..Teldrive.MAX_INSTANCES).map(Int::toString).toTypedArray()
                setDefaultValue(Teldrive.EXTRA_SOURCES_COUNT_DEFAULT)
            }.also(screen::addPreference)
        }

        val current = instanceSettings(1)
        EditTextPreference(screen.context).apply {
            key = Teldrive.PREF_CUSTOM_LABEL
            title = "인스턴스 이름"
            summary = "확장앱 이름 뒤에 표시할 인스턴스 이름입니다. 변경 후 앱을 재시작하세요. (${preferences.displayName})"
            dialogTitle = title
            setDefaultValue(suffix)
            setOnPreferenceChangeListener { _, value ->
                summary = (value as String).trim().ifBlank { suffix }
                true
            }
        }.also(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = Teldrive.PREF_SERVER_URL
            title = "API URL"
            summary = current.apiUrl.ifBlank { Teldrive.DEFAULT_API_URL }
            dialogTitle = title
            setDefaultValue(Teldrive.DEFAULT_API_URL)
            setOnBindEditTextListener {
                it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                it.hint = Teldrive.DEFAULT_API_URL
                it.setHorizontallyScrolling(true)
            }
            setOnPreferenceChangeListener { _, value ->
                val text = (value as String).trim()
                val valid = text == Teldrive.DEFAULT_API_URL || text.toHttpUrlOrNull() != null
                if (valid) summary = text
                valid
            }
        }.also(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = Teldrive.PREF_API_KEY
            title = "API Key"
            summary = if (current.apiKey.isEmpty()) "X-Api-Key" else "설정됨"
            dialogTitle = title
            setOnBindEditTextListener {
                it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            setOnPreferenceChangeListener { _, value ->
                summary = if ((value as String).isBlank()) "X-Api-Key" else "설정됨"
                true
            }
        }.also(screen::addPreference)

        Preference(screen.context).apply {
            key = Teldrive.PREF_ROOT_PICKER
            title = "루트 폴더"
            summary = current.rootFolderName
            setOnPreferenceClickListener {
                TeldriveFolderPicker(
                    preferences,
                    client,
                    scope,
                    instanceSettings,
                    Teldrive.PREF_ROOT_ID,
                    Teldrive.PREF_ROOT_NAME,
                    Teldrive.ROOT_FOLDER_NAME,
                ).show(screen.context, 1, "", this)
                true
            }
        }.also(screen::addPreference)
    }
}
