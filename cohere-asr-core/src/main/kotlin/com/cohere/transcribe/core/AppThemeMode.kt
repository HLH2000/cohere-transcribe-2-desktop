package com.cohere.transcribe.core

/**
 * Cross-platform appearance mode for Desktop, Android, and iOS.
 */
enum class AppThemeMode(val id: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    fun displayName(lang: ResolvedUiLanguage): String = when (this) {
        SYSTEM -> pickText(lang, "跟隨系統", "System", "システム", "시스템", "跟随系统")
        LIGHT -> pickText(lang, "淺色模式", "Light", "ライト", "라이트", "浅色模式")
        DARK -> pickText(lang, "深色模式", "Dark", "ダーク", "다크", "深色模式")
    }

    fun shortLabel(lang: ResolvedUiLanguage): String = when (this) {
        SYSTEM -> pickText(lang, "系統", "Auto", "自動", "자동", "系统")
        LIGHT -> pickText(lang, "淺色", "Light", "白", "밝게", "浅色")
        DARK -> pickText(lang, "深色", "Dark", "黒", "어둡게", "深色")
    }

    fun next(): AppThemeMode = when (this) {
        DARK -> LIGHT
        LIGHT -> SYSTEM
        SYSTEM -> DARK
    }

    companion object {
        fun fromId(id: String?, default: AppThemeMode = DARK): AppThemeMode {
            if (id.isNullOrBlank()) return default
            return entries.firstOrNull { it.id.equals(id.trim(), ignoreCase = true) } ?: default
        }
    }
}
