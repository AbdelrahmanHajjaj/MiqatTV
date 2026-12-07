@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package tv.miqat.core

import kotlin.js.JsExport

/** UI digit conversion shared by native screens, previews and widgets. */
@JsExport
object DisplayText {
    fun language(choice: String, locale: String): String = when (choice) {
        "ar", "en" -> choice
        "system" -> if (locale.isEmpty() || locale.substringBefore('-').substringBefore('_').equals("ar", ignoreCase = true)) "ar" else "en"
        else -> throw IllegalArgumentException("Unknown language choice")
    }

    fun clock(choice: String, systemClock: String, localeClock: String): String = when (choice) {
        "12", "24" -> choice
        "system" -> when {
            systemClock == "12" || systemClock == "24" -> systemClock
            localeClock == "24" -> "24"
            else -> "12"
        }
        else -> throw IllegalArgumentException("Unknown clock choice")
    }

    fun previewTwelveHourClock(choice: String?, systemClock: String?): Boolean =
        choice == "12" || choice == "system" && clock("system", systemClock.orEmpty(), "24") == "12"

    fun digitChoice(saved: String): String = when (saved) {
        "", "auto" -> "auto"
        "eastern" -> "eastern"
        else -> "western"
    }

    fun easternDigits(mode: String, arabic: Boolean): Boolean = mode == "eastern" || mode == "auto" && arabic

    fun digits(value: String, eastern: Boolean): String = buildString(value.length) {
        for (character in value) {
            val digit = when (character) {
                in '0'..'9' -> character - '0'
                in '٠'..'٩' -> character - '٠'
                in '۰'..'۹' -> character - '۰'
                else -> -1
            }
            append(if (digit < 0) character else (if (eastern) '٠' else '0') + digit)
        }
    }
}
