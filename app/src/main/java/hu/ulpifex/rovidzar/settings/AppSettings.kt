package hu.ulpifex.rovidzar.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import hu.ulpifex.rovidzar.detect.Options
import hu.ulpifex.rovidzar.detect.ReelsApp
import hu.ulpifex.rovidzar.detect.ReelsMode

/** The colour of the cover: like the phone (light or dark theme), or always light / dark. */
enum class CoverColor { AUTO, LIGHT, DARK }

/** One snapshot of the settings, for the screen. */
data class Prefs(
    val enabled: Boolean,
    val hideHome: Boolean,
    val hideSubscriptions: Boolean,
    val pickVideosChip: Boolean,
    val exitShortsPlayer: Boolean,
    val coverShortsTab: Boolean,
    val hideSearch: Boolean,
    val showLabel: Boolean,
    val coverColor: CoverColor,
    val instagram: ReelsMode,
    val facebook: ReelsMode,
    val introSeen: Boolean,
)

/** The few on/off settings of the app, in one private SharedPreferences file (never backed up). */
class AppSettings(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean(ENABLED, true)
        set(value) = prefs.edit { putBoolean(ENABLED, value) }
    var hideHome: Boolean
        get() = prefs.getBoolean(HIDE_HOME, true)
        set(value) = prefs.edit { putBoolean(HIDE_HOME, value) }
    var hideSubscriptions: Boolean
        get() = prefs.getBoolean(HIDE_SUBSCRIPTIONS, true)
        set(value) = prefs.edit { putBoolean(HIDE_SUBSCRIPTIONS, value) }
    var pickVideosChip: Boolean
        get() = prefs.getBoolean(PICK_VIDEOS_CHIP, true)
        set(value) = prefs.edit { putBoolean(PICK_VIDEOS_CHIP, value) }
    var exitShortsPlayer: Boolean
        get() = prefs.getBoolean(EXIT_SHORTS_PLAYER, true)
        set(value) = prefs.edit { putBoolean(EXIT_SHORTS_PLAYER, value) }
    var coverShortsTab: Boolean
        get() = prefs.getBoolean(COVER_SHORTS_TAB, true)
        set(value) = prefs.edit { putBoolean(COVER_SHORTS_TAB, value) }
    var hideSearch: Boolean
        get() = prefs.getBoolean(HIDE_SEARCH, false)
        set(value) = prefs.edit { putBoolean(HIDE_SEARCH, value) }
    var showLabel: Boolean
        get() = prefs.getBoolean(SHOW_LABEL, false)
        set(value) = prefs.edit { putBoolean(SHOW_LABEL, value) }
    var coverColor: CoverColor
        get() = prefs.getString(COVER_COLOR, null)?.let { name -> CoverColor.entries.firstOrNull { it.name == name } }
            ?: CoverColor.AUTO
        set(value) = prefs.edit { putString(COVER_COLOR, value.name) }
    var introSeen: Boolean
        get() = prefs.getBoolean(INTRO_SEEN, false)
        set(value) = prefs.edit { putBoolean(INTRO_SEEN, value) }

    /** Off until the person chooses otherwise: only then does the service watch that app at all. */
    fun reels(app: ReelsApp): ReelsMode =
        prefs.getString(app.key, null)?.let { name -> ReelsMode.entries.firstOrNull { it.name == name } } ?: ReelsMode.OFF

    fun setReels(app: ReelsApp, mode: ReelsMode) = prefs.edit { putString(app.key, mode.name) }

    private val ReelsApp.key: String
        get() = when (this) {
            ReelsApp.INSTAGRAM -> INSTAGRAM
            ReelsApp.FACEBOOK -> FACEBOOK
        }

    fun options(): Options = Options(
        hideHome = hideHome,
        hideSubscriptions = hideSubscriptions,
        hideSearch = hideSearch,
        coverShortsTab = coverShortsTab,
        pickVideosChip = pickVideosChip,
    )

    fun snapshot(): Prefs = Prefs(
        enabled = enabled,
        hideHome = hideHome,
        hideSubscriptions = hideSubscriptions,
        pickVideosChip = pickVideosChip,
        exitShortsPlayer = exitShortsPlayer,
        coverShortsTab = coverShortsTab,
        hideSearch = hideSearch,
        showLabel = showLabel,
        coverColor = coverColor,
        instagram = reels(ReelsApp.INSTAGRAM),
        facebook = reels(ReelsApp.FACEBOOK),
        introSeen = introSeen,
    )

    fun register(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.registerOnSharedPreferenceChangeListener(listener)

    fun unregister(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.unregisterOnSharedPreferenceChangeListener(listener)

    private companion object {
        const val ENABLED = "enabled"
        const val HIDE_HOME = "hide_home"
        const val HIDE_SUBSCRIPTIONS = "hide_subscriptions"
        const val PICK_VIDEOS_CHIP = "pick_videos_chip"
        const val EXIT_SHORTS_PLAYER = "exit_shorts_player"
        const val COVER_SHORTS_TAB = "cover_shorts_tab"
        const val HIDE_SEARCH = "hide_search"
        const val SHOW_LABEL = "show_label"
        const val COVER_COLOR = "cover_color"
        const val INSTAGRAM = "instagram_reels"
        const val FACEBOOK = "facebook_reels"
        const val INTRO_SEEN = "intro_seen"
    }
}
