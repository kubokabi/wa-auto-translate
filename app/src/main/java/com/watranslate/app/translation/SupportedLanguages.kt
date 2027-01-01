package com.watranslate.app.translation

data class LanguageItem(
    val code: String,
    val nameId: String,
    val nativeName: String,
    val isRtl: Boolean = false
)

object SupportedLanguages {
    val all: List<LanguageItem> = listOf(
        LanguageItem("id", "Indonesia", "Bahasa Indonesia"),
        LanguageItem("ar", "Arab", "العربية", isRtl = true),
        LanguageItem("en", "Inggris", "English"),
        LanguageItem("zh", "Mandarin", "中文"),
        LanguageItem("ja", "Jepang", "日本語"),
        LanguageItem("ko", "Korea", "한국어"),
        LanguageItem("tr", "Turki", "Türkçe"),
        LanguageItem("ms", "Melayu", "Bahasa Melayu"),
        LanguageItem("th", "Thailand", "ไทย"),
        LanguageItem("vi", "Vietnam", "Tiếng Việt"),
        LanguageItem("fr", "Prancis", "Français"),
        LanguageItem("de", "Jerman", "Deutsch"),
        LanguageItem("es", "Spanyol", "Español"),
        LanguageItem("ru", "Rusia", "Русский"),
        LanguageItem("hi", "Hindi", "हिन्दी"),
        LanguageItem("ur", "Urdu", "اردو", isRtl = true),
        LanguageItem("pt", "Portugis", "Português"),
        LanguageItem("nl", "Belanda", "Nederlands"),
        LanguageItem("it", "Italia", "Italiano")
    )

    private val byCode = all.associateBy { it.code }

    fun find(code: String?): LanguageItem? = code?.lowercase()?.let { byCode[it] }

    fun label(code: String): String = find(code)?.nameId ?: code.uppercase()

    fun isRtl(code: String): Boolean = find(code)?.isRtl ?: false
}
