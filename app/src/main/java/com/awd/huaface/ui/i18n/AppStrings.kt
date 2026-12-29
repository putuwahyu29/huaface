package com.awd.huaface.ui.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

enum class AppLanguage(val code: String, val label: String) {
    ID("id", "Bahasa Indonesia"),
    EN("en", "English");

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: ID
    }
}

val LocalAppLanguage = compositionLocalOf { AppLanguage.ID }

fun tr(lang: AppLanguage, id: String, en: String): String =
    if (lang == AppLanguage.EN) en else id

@Composable
fun tr(id: String, en: String): String =
    tr(LocalAppLanguage.current, id, en)

enum class ThemeMode(val code: String) {
    SYSTEM("system"), LIGHT("light"), DARK("dark");
    companion object {
        fun fromCode(code: String?): ThemeMode =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: SYSTEM
    }
}

enum class LanguageMode(val code: String) {
    SYSTEM("system"), ID("id"), EN("en");
    companion object {
        fun fromCode(code: String?): LanguageMode =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: SYSTEM
    }
}
