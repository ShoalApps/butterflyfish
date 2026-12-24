package io.github.shoalapps.blobfish.data

/** Links to Google Translate, which opens its app where it's installed. */
object Translation {
    /** Google's code for a language tag such as "en-GB"; it only tells regions apart for a few. */
    fun language(tag: String): String {
        val parts = tag.replace('_', '-').split('-')
        return when (val language = parts.first().lowercase()) {
            "", "und" -> "en"
            "zh" -> if (parts.drop(1).any { it.lowercase() in setOf("hant", "tw", "hk", "mo") }) "zh-TW" else "zh-CN"
            "pt" -> if (parts.drop(1).any { it.equals("PT", ignoreCase = true) }) "pt-PT" else "pt"
            "nb", "nn" -> "no"
            "fil" -> "tl"
            "he" -> "iw"
            else -> language
        }
    }

    fun url(text: String, tag: String): String =
        "https://translate.google.com/?sl=auto&tl=${language(tag)}&text=" + java.net.URLEncoder.encode(text, "UTF-8").replace("+", "%20")
}
