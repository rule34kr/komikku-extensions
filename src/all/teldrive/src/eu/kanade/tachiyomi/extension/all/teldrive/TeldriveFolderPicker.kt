package eu.kanade.tachiyomi.extension.all.teldrive

import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.widget.Toast
import androidx.preference.Preference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal class TeldriveFolderPicker(
    private val preferences: SharedPreferences,
    private val client: OkHttpClient,
    private val scope: CoroutineScope,
    private val instanceSettings: (Int) -> InstanceSettings,
    private val rootFolderIdKey: String,
    private val rootFolderNameKey: String,
    private val rootFolderName: String,
) {

    fun show(context: Context, instance: Int, path: String, rootPreference: Preference) {
        val settings = instanceSettings(instance)
        if (settings.apiUrl.toHttpUrlOrNull() == null || settings.apiKey.isBlank()) {
            Toast.makeText(context, "먼저 인스턴스의 API URL과 API Key를 입력하세요.", Toast.LENGTH_LONG).show()
            return
        }

        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val browser = TeldriveShare(client, settings.apiUrl, settings.apiKey)
                    browser.list(path).filter { it.isDirectory && !it.name.isHidden() } to browser.folder(path)
                }
            }
            result.onSuccess { (folders, currentFolder) ->
                val labels = buildList {
                    if (path.isNotBlank()) add(".. (상위 폴더)")
                    addAll(folders.map { "폴더 · " + it.name })
                }.toTypedArray()
                AlertDialog.Builder(context)
                    .setTitle("루트 폴더 선택 · " + path.ifBlank { rootFolderName })
                    .setItems(labels) { _, which ->
                        val parentOffset = if (path.isBlank()) 0 else 1
                        if (parentOffset == 1 && which == 0) {
                            show(context, instance, path.substringBeforeLast('/', ""), rootPreference)
                        } else {
                            val folder = folders[which - parentOffset]
                            val childPath = if (path.isBlank()) folder.name else "$path/" + folder.name
                            show(context, instance, childPath, rootPreference)
                        }
                    }
                    .setPositiveButton("현재 폴더 선택") { _, _ ->
                        val editor = preferences.edit()
                        if (currentFolder == null) editor.remove(rootFolderIdKey)
                        else editor.putString(rootFolderIdKey, currentFolder.id)
                        val selectedName = path.substringAfterLast('/').ifBlank { rootFolderName }
                        editor.putString(rootFolderNameKey, selectedName).apply()
                        rootPreference.summary = selectedName
                        Toast.makeText(context, "루트 폴더를 저장했습니다.", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("취소", null)
                    .show()
            }.onFailure {
                Toast.makeText(context, "폴더 목록을 불러오지 못했습니다: " + it.message, Toast.LENGTH_LONG).show()
            }
        }
    }
}
