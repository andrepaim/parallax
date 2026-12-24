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

data class ReaderSettings(
    val preferredModel: String = "",
    val largeText: Boolean = false,
    val language: ExplanationLanguage = ExplanationLanguage.DEVICE,
    val simplerWording: Boolean = false,
    val appearance: Appearance = Appearance.DEVICE,
    val typeface: ArticleTypeface = ArticleTypeface.SERIF,
    val lineSpacing: LineSpacing = LineSpacing.REGULAR
)

// Device preferences only. Credentials and the account's model list never go here.
internal class SettingsStore(private val preferences: SharedPreferences) {
    fun load(): ReaderSettings {
        val saved = preferences.all
        return ReaderSettings(
            preferredModel = saved["model"] as? String ?: "",
            largeText = saved["largeText"] == true,
            language = ExplanationLanguage.entries.find { it.name == saved["language"] } ?: ExplanationLanguage.DEVICE,
            simplerWording = saved["simplerWording"] == true,
            appearance = Appearance.entries.find { it.name == saved["appearance"] } ?: Appearance.DEVICE,
            typeface = ArticleTypeface.entries.find { it.name == saved["typeface"] } ?: ArticleTypeface.SERIF,
            lineSpacing = LineSpacing.entries.find { it.name == saved["lineSpacing"] } ?: LineSpacing.REGULAR
        )
    }

    fun save(settings: ReaderSettings) {
        preferences.edit()
            .putString("model", settings.preferredModel)
            .putBoolean("largeText", settings.largeText)
            .putString("language", settings.language.name)
            .putBoolean("simplerWording", settings.simplerWording)
            .putString("appearance", settings.appearance.name)
            .putString("typeface", settings.typeface.name)
            .putString("lineSpacing", settings.lineSpacing.name)
            .apply()
    }
}
