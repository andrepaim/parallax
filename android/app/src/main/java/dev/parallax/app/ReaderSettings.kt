package dev.parallax.app

import android.content.SharedPreferences
import java.util.Locale

enum class ExplanationLanguage {
    DEVICE, ENGLISH, PORTUGUESE;

    fun usePortuguese(locale: Locale = Locale.getDefault()) =
        this == PORTUGUESE || (this == DEVICE && locale.language == "pt")
}

data class ReaderSettings(
    val preferredModel: String = "",
    val largeText: Boolean = false,
    val language: ExplanationLanguage = ExplanationLanguage.DEVICE,
    val simplerWording: Boolean = false
)

// Device preferences only. Credentials and the account's model list never go here.
internal class SettingsStore(private val preferences: SharedPreferences) {
    fun load(): ReaderSettings {
        val language = preferences.getString("language", null)
        return ReaderSettings(
            preferredModel = preferences.getString("model", null).orEmpty(),
            largeText = preferences.getBoolean("largeText", false),
            language = ExplanationLanguage.entries.find { it.name == language } ?: ExplanationLanguage.DEVICE,
            simplerWording = preferences.getBoolean("simplerWording", false)
        )
    }

    fun save(settings: ReaderSettings) {
        preferences.edit()
            .putString("model", settings.preferredModel)
            .putBoolean("largeText", settings.largeText)
            .putString("language", settings.language.name)
            .putBoolean("simplerWording", settings.simplerWording)
            .apply()
    }
}
