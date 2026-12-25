package com.polemarxos.scanleaf.data

import android.content.Context
import android.content.SharedPreferences
import com.polemarxos.scanleaf.core.Filter
import com.polemarxos.scanleaf.core.Paper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class PdfSize { FULL, MEDIUM, SMALL }

data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val autoShoot: Boolean = false,
    /** Two photos of every page, so that reflections can be taken out. */
    val glare: Boolean = false,
    /** Separate sheets in one photo become separate pages. */
    val sheets: Boolean = true,
    /** Curved lines of new pages are made straight. */
    val flat: Boolean = true,
    val filter: Filter = Filter.CLEAN,
    val paper: Paper = Paper.A4,
    val size: PdfSize = PdfSize.FULL,
    val autoText: Boolean = true,
    val lock: Boolean = false,
    val autoUpdate: Boolean = true,
    val lastUpdateCheck: Long = 0,
)

object Prefs {
    private lateinit var sp: SharedPreferences
    private val state = MutableStateFlow(Settings())
    val flow: StateFlow<Settings> get() = state
    val value get() = state.value

    fun init(c: Context) {
        if (::sp.isInitialized) return
        sp = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val d = Settings()
        state.value = Settings(
            theme = read("theme", d.theme), dynamicColor = sp.getBoolean("dynamic", d.dynamicColor),
            // A new name: the button is the standard now, also where the old one (automatic) had been saved.
            autoShoot = sp.getBoolean("autoPhoto", d.autoShoot), glare = sp.getBoolean("glare", d.glare), sheets = sp.getBoolean("sheets", d.sheets), flat = sp.getBoolean("flat", d.flat), filter = read("filter", d.filter),
            paper = read("paper", d.paper), size = read("size", d.size), autoText = sp.getBoolean("autoText", d.autoText),
            lock = sp.getBoolean("lock", d.lock), autoUpdate = sp.getBoolean("autoUpdate", d.autoUpdate),
            lastUpdateCheck = sp.getLong("lastUpdateCheck", 0),
        )
    }

    private inline fun <reified T : Enum<T>> read(key: String, d: T): T =
        runCatching { enumValueOf<T>(sp.getString(key, d.name)!!) }.getOrDefault(d)

    /** For tests and screenshots. */
    fun setForTest(s: Settings) { state.value = s }

    fun update(f: (Settings) -> Settings) {
        val n = f(state.value)
        state.value = n
        if (!::sp.isInitialized) return
        sp.edit().putString("theme", n.theme.name).putBoolean("dynamic", n.dynamicColor).putBoolean("autoPhoto", n.autoShoot).putBoolean("glare", n.glare).putBoolean("sheets", n.sheets).putBoolean("flat", n.flat)
            .putString("filter", n.filter.name).putString("paper", n.paper.name).putString("size", n.size.name)
            .putBoolean("autoText", n.autoText).putBoolean("lock", n.lock).putBoolean("autoUpdate", n.autoUpdate)
            .putLong("lastUpdateCheck", n.lastUpdateCheck).apply()
    }
}
