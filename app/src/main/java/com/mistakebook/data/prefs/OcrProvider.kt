package com.mistakebook.data.prefs

enum class OcrProvider {
    MINERU;

    companion object {
        val DEFAULT = MINERU

        fun fromKey(key: String?): OcrProvider =
            entries.firstOrNull { it.name.equals(key, ignoreCase = true) } ?: DEFAULT
    }
}
