package com.watranslate.app.translation

data class LanguageItem(
    val code: String,
    val badge: String,
    val nameId: String,
    val promptName: String,
    val isRegional: Boolean = false,
    val isRtl: Boolean = false
)

object SupportedLanguages {
    val world: List<LanguageItem> = listOf(
        LanguageItem("id", "ID", "Indonesia", "Indonesian (Bahasa Indonesia)"),
        LanguageItem("ar", "AR", "Arab", "Arabic", isRtl = true),
        LanguageItem("en", "EN", "Inggris", "English"),
        LanguageItem("zh", "ZH", "Mandarin", "Chinese (Simplified Mandarin)"),
        LanguageItem("ja", "JA", "Jepang", "Japanese"),
        LanguageItem("ko", "KO", "Korea", "Korean"),
        LanguageItem("ms", "MS", "Melayu", "Malay"),
        LanguageItem("tr", "TR", "Turki", "Turkish"),
        LanguageItem("th", "TH", "Thailand", "Thai"),
        LanguageItem("vi", "VI", "Vietnam", "Vietnamese"),
        LanguageItem("fr", "FR", "Prancis", "French"),
        LanguageItem("de", "DE", "Jerman", "German"),
        LanguageItem("es", "ES", "Spanyol", "Spanish"),
        LanguageItem("ru", "RU", "Rusia", "Russian"),
        LanguageItem("pt", "PT", "Portugis", "Portuguese"),
        LanguageItem("it", "IT", "Italia", "Italian"),
        LanguageItem("nl", "NL", "Belanda", "Dutch"),
        LanguageItem("hi", "HI", "Hindi", "Hindi"),
        LanguageItem("ur", "UR", "Urdu", "Urdu", isRtl = true),
        LanguageItem("fa", "FA", "Persia", "Persian (Farsi)", isRtl = true),
        LanguageItem("tl", "TL", "Tagalog", "Filipino (Tagalog)"),
        LanguageItem("pl", "PL", "Polandia", "Polish"),
        LanguageItem("uk", "UK", "Ukraina", "Ukrainian"),
        LanguageItem("el", "EL", "Yunani", "Greek"),
        LanguageItem("sv", "SV", "Swedia", "Swedish"),
        LanguageItem("no", "NO", "Norwegia", "Norwegian"),
        LanguageItem("da", "DA", "Denmark", "Danish"),
        LanguageItem("fi", "FI", "Finlandia", "Finnish"),
        LanguageItem("cs", "CS", "Ceko", "Czech"),
        LanguageItem("hu", "HU", "Hungaria", "Hungarian"),
        LanguageItem("ro", "RO", "Rumania", "Romanian"),
        LanguageItem("he", "HE", "Ibrani", "Hebrew", isRtl = true),
        LanguageItem("bn", "BN", "Bengali", "Bengali"),
        LanguageItem("ta", "TA", "Tamil", "Tamil"),
        LanguageItem("my", "MY", "Myanmar", "Burmese (Myanmar)"),
        LanguageItem("km", "KM", "Khmer", "Khmer (Cambodian)"),
        LanguageItem("sw", "SW", "Swahili", "Swahili")
    )

    val regional: List<LanguageItem> = listOf(
        LanguageItem("jv", "JW", "Jawa (Ngoko)", "Javanese Ngoko (casual Javanese)", isRegional = true),
        LanguageItem("jv-krama", "JWK", "Jawa (Krama Alus)", "Javanese Krama Alus (polite formal Javanese)", isRegional = true),
        LanguageItem("su", "SU", "Sunda", "Sundanese (Bahasa Sunda)", isRegional = true),
        LanguageItem("min", "MIN", "Minang", "Minangkabau (Bahasa Minang)", isRegional = true),
        LanguageItem("btk", "BTK", "Batak", "Batak Toba (Bahasa Batak)", isRegional = true),
        LanguageItem("ban", "BAL", "Bali", "Balinese (Bahasa Bali)", isRegional = true),
        LanguageItem("mad", "MAD", "Madura", "Madurese (Bahasa Madura)", isRegional = true),
        LanguageItem("bew", "BTW", "Betawi", "Betawi (Bahasa Betawi)", isRegional = true),
        LanguageItem("bug", "BUG", "Bugis", "Buginese (Bahasa Bugis)", isRegional = true),
        LanguageItem("mak", "MKS", "Makassar", "Makassarese (Bahasa Makassar)", isRegional = true),
        LanguageItem("bjn", "BJR", "Banjar", "Banjarese (Bahasa Banjar)", isRegional = true),
        LanguageItem("mui", "PLG", "Palembang", "Palembang Malay (Bahasa Palembang)", isRegional = true),
        LanguageItem("ace", "ACH", "Aceh", "Acehnese (Bahasa Aceh)", isRegional = true),
        LanguageItem("sas", "SAS", "Sasak", "Sasak Lombok (Bahasa Sasak)", isRegional = true),
        LanguageItem("xmm", "MND", "Manado", "Manado Malay (Bahasa Manado)", isRegional = true),
        LanguageItem("jv-ngapak", "NGP", "Ngapak (Banyumas)", "Banyumasan Javanese / Ngapak", isRegional = true)
    )

    val all: List<LanguageItem> = world + regional

    private val byCode = all.associateBy { it.code.lowercase() }

    fun find(code: String?): LanguageItem? = code?.trim()?.lowercase()?.let { byCode[it] }

    fun label(code: String): String = find(code)?.nameId ?: code.trim().replaceFirstChar { it.uppercase() }

    fun badge(code: String): String = find(code)?.badge ?: code.trim().take(3).uppercase()

    fun promptName(code: String): String = find(code)?.promptName ?: code.trim()

    fun isRtl(code: String): Boolean = find(code)?.isRtl ?: false
}
