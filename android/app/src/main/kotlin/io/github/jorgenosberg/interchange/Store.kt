package io.github.jorgenosberg.interchange

import android.content.Context
import android.util.AtomicFile
import java.io.File

/** rules.json and settings.json in app-private storage, plus the last app a link came from. */
class Store(context: Context) {
    private val dir = context.filesDir
    private val seen = context.getSharedPreferences("seen", Context.MODE_PRIVATE)

    private fun read(name: String): String? =
        runCatching { AtomicFile(File(dir, name)).readFully().decodeToString() }.getOrNull()

    private fun write(name: String, text: String) {
        val file = AtomicFile(File(dir, name))
        val out = file.startWrite()
        try {
            out.write(text.encodeToByteArray())
            file.finishWrite(out)
        } catch (e: java.io.IOException) {
            file.failWrite(out)
        }
    }

    fun loadRules() = read("rules.json")?.let(::decodeRules).orEmpty()
    fun saveRules(rules: List<Rule>) = write("rules.json", encodeRules(rules))

    fun loadPreferences() = read("settings.json")?.let(::decodePreferences) ?: Preferences()
    fun savePreferences(prefs: Preferences) = write("settings.json", encodePreferences(prefs))

    /** Package name and label. */
    val lastSource: Pair<String, String>?
        get() = seen.getString("id", null)?.let { it to (seen.getString("name", null) ?: it) }

    fun rememberSource(id: String, name: String?) = seen.edit().putString("id", id).putString("name", name).apply()
}
