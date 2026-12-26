package dev.parallax.app

import android.content.SharedPreferences
import java.util.Locale

enum class ExplanationLanguage {
    DEVICE, ENGLISH, PORTUGUESE;

    fun usePortuguese(locale: Locale = Locale.getDefault()) =
        this == PORTUGUESE || (this == DEVICE && locale.language == "pt")
}

enum class Appearance {
    DEVICE, LIGHT, DARK;

    fun isDark(deviceDark: Boolean) = this == DARK || (this == DEVICE && deviceDark)
}

enum class ArticleTypeface { SERIF, SANS_SERIF }
enum class LineSpacing { COMPACT, REGULAR, RELAXED }

/** How to treat ChatGPT requests the reader starts. Older installs keep being asked. */
enum class RequestConsent { UNDECIDED, ALLOWED, EACH_TIME }

data class AutoAnalysis(
    val enabled: Boolean = false,
    val compare: Boolean = true,
    val perspectives: Boolean = true,
    val documents: Boolean = true,
    val publishers: Boolean = true
) {
    val hasSteps get() = compare || documents || publishers
}

data class ReaderSettings(
    val preferredModel: String = "",
    val largeText: Boolean = false,
    val language: ExplanationLanguage = ExplanationLanguage.DEVICE,
    val simplerWording: Boolean = false,
    val appearance: Appearance = Appearance.DEVICE,
    val typeface: ArticleTypeface = ArticleTypeface.SERIF,
    val lineSpacing: LineSpacing = LineSpacing.REGULAR,
    val automatic: AutoAnalysis = AutoAnalysis(),
    val requests: RequestConsent = RequestConsent.UNDECIDED,
    val startInToday: Boolean = false
)

// Device preferences only. Credentials and the account's model list never go here.
internal class SettingsStore(private val preferences: SharedPreferences) {
    // Shares can open another reader in a different Android task. Both use the same account.
    fun observeRequests(changed: (RequestConsent) -> Unit): AutoCloseable {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "requests" || key == null) changed(load().requests)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        return AutoCloseable { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    fun load(): ReaderSettings {
        val saved = preferences.all
        return ReaderSettings(
            preferredModel = saved["model"] as? String ?: "",
            largeText = saved["largeText"] == true,
            language = ExplanationLanguage.entries.find { it.name == saved["language"] } ?: ExplanationLanguage.DEVICE,
            simplerWording = saved["simplerWording"] == true,
            appearance = Appearance.entries.find { it.name == saved["appearance"] } ?: Appearance.DEVICE,
            typeface = ArticleTypeface.entries.find { it.name == saved["typeface"] } ?: ArticleTypeface.SERIF,
            lineSpacing = LineSpacing.entries.find { it.name == saved["lineSpacing"] } ?: LineSpacing.REGULAR,
            automatic = loadAutomatic(saved),
            startInToday = saved["startInToday"] == true,
            requests = RequestConsent.entries.find { it.name == saved["requests"] } ?: RequestConsent.UNDECIDED
        )
    }

    private fun loadAutomatic(saved: Map<String, *>): AutoAnalysis {
        // Older installs have no opt-in. Never infer permission for a missing or malformed step.
        if (saved["autoEnabled"] !is Boolean) return AutoAnalysis()
        val options = AutoAnalysis(
            compare = saved["autoCompare"] == true,
            perspectives = saved["autoCompare"] == true && saved["autoPerspectives"] == true,
            documents = saved["autoDocuments"] == true,
            publishers = saved["autoPublishers"] == true
        )
        return options.copy(enabled = saved["autoEnabled"] == true && options.hasSteps)
    }

    fun save(settings: ReaderSettings) {
        preferences.edit()
            .putString("model", settings.preferredModel)
            .putBoolean("startInToday", settings.startInToday)
            .putBoolean("largeText", settings.largeText)
            .putString("language", settings.language.name)
            .putBoolean("simplerWording", settings.simplerWording)
            .putString("appearance", settings.appearance.name)
            .putString("typeface", settings.typeface.name)
            .putString("lineSpacing", settings.lineSpacing.name)
            .putBoolean("autoEnabled", settings.automatic.enabled)
            .putBoolean("autoCompare", settings.automatic.compare)
            .putBoolean("autoPerspectives", settings.automatic.perspectives)
            .putBoolean("autoDocuments", settings.automatic.documents)
            .putBoolean("autoPublishers", settings.automatic.publishers)
            .putString("requests", settings.requests.name)
            .apply()
    }
}
