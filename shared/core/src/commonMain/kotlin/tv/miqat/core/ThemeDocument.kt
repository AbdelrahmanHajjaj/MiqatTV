package tv.miqat.core

class ThemeDocument private constructor(
    val colors: Map<String, String>?,
    val background: String?,
    val lighting: Int?,
    val surface: String?,
) {
    fun supports(roles: List<String>, backgrounds: List<String>, surfaces: List<String>): Boolean =
        colors.orEmpty().keys.all { it in roles } &&
            (background == null || background != "theme" && background in backgrounds) &&
            (surface == null || surface in surfaces)

    fun mergedColors(base: Map<String, String>): Map<String, String> = base + colors.orEmpty()

    enum class IntegerPolicy { TOKEN, EXACT_VALUE }

    companion object {
        fun matchesTvReadback(requested: String, readback: String, maximumBytes: Int): Boolean {
            val expected = parse(requested, maximumBytes, IntegerPolicy.EXACT_VALUE, allowLeadingBom = true) ?: return false
            val saved = parse(readback, maximumBytes, IntegerPolicy.TOKEN, allowLeadingBom = true) ?: return false
            return expected.colors == saved.colors && expected.background == saved.background &&
                expected.lighting == saved.lighting && expected.surface == saved.surface
        }

        fun parse(document: String, maximumBytes: Int): ThemeDocument? =
            parse(document, maximumBytes, IntegerPolicy.EXACT_VALUE, allowLeadingBom = false)

        fun parse(
            document: String, maximumBytes: Int, integerPolicy: IntegerPolicy, allowLeadingBom: Boolean,
        ): ThemeDocument? {
            if (document.length > maximumBytes || document.encodeToByteArray().size > maximumBytes) return null
            val reader = Reader(document, integerPolicy, allowLeadingBom)
            var version: Int? = null
            var colors: Map<String, String>? = null
            var background: String? = null
            var lighting: Int? = null
            var surface: String? = null
            val valid = reader.fields { name ->
                when (name) {
                    "version" -> version = reader.integer() ?: return null
                    "background" -> background = reader.string() ?: return null
                    "surface" -> surface = reader.string() ?: return null
                    "lighting" -> lighting = reader.integer() ?: return null
                    "colors" -> {
                        val overrides = mutableMapOf<String, String>()
                        if (!reader.fields { role ->
                            val color = reader.string() ?: return null
                            if (!ThemePalette.validColor(color)) return null
                            overrides[role] = color
                        }) return null
                        colors = overrides
                    }
                    else -> return null
                }
            }
            if (!valid || version != 1 || !reader.atEnd()) return null
            return ThemeDocument(colors, background, lighting, surface)
        }
    }

    private class Reader(private val source: String, private val integerPolicy: IntegerPolicy, allowLeadingBom: Boolean) {
        private var position = if (allowLeadingBom && source.startsWith('\uFEFF')) 1 else 0

        private fun space() {
            while (position < source.length && source[position] in " \t\r\n") position++
        }

        fun atEnd(): Boolean {
            space()
            return position == source.length
        }

        private fun consume(token: Char): Boolean {
            space()
            if (source.getOrNull(position) != token) return false
            position++
            return true
        }

        inline fun fields(value: (String) -> Unit): Boolean {
            if (!consume('{')) return false
            if (consume('}')) return true
            val seen = mutableSetOf<String>()
            do {
                val name = string() ?: return false
                if (!seen.add(name) || !consume(':')) return false
                value(name)
            } while (consume(','))
            return consume('}')
        }

        fun string(): String? {
            if (!consume('"')) return null
            val result = StringBuilder()
            while (position < source.length) {
                val character = source[position++]
                when {
                    character == '"' -> return result.toString()
                    character == '\\' -> result.append(escape() ?: return null)
                    character < ' ' -> return null
                    else -> result.append(character)
                }
            }
            return null
        }

        private fun escape(): Char? = when (val code = source.getOrNull(position++)) {
            '"', '\\', '/' -> code
            'b' -> '\b'
            'f' -> '\u000C'
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            'u' -> {
                if (position + 4 > source.length) null else {
                    val hex = source.substring(position, position + 4)
                    position += 4
                    if (hex.all { it in "0123456789abcdefABCDEF" }) hex.toInt(16).toChar() else null
                }
            }
            else -> null
        }

        private fun digits(): String {
            val start = position
            while (position < source.length && source[position] in '0'..'9') position++
            return source.substring(start, position)
        }

        fun integer(): Int? {
            space()
            val negative = source.getOrNull(position) == '-'
            if (negative) position++
            val whole = digits()
            if (whole.isEmpty() || whole.length > 1 && whole[0] == '0') return null
            var fraction = ""
            if (source.getOrNull(position) == '.') {
                if (integerPolicy == IntegerPolicy.TOKEN) return null
                position++
                fraction = digits()
                if (fraction.isEmpty()) return null
            }
            var exponent: Int? = 0
            if (source.getOrNull(position) == 'e' || source.getOrNull(position) == 'E') {
                if (integerPolicy == IntegerPolicy.TOKEN) return null
                position++
                val start = position
                if (source.getOrNull(position) == '+' || source.getOrNull(position) == '-') position++
                if (digits().isEmpty()) return null
                exponent = source.substring(start, position).toIntOrNull()
            }
            val digits = (whole + fraction).trimStart('0')
            if (digits.isEmpty()) return 0
            if (negative || exponent == null) return null
            val significant = digits.trimEnd('0')
            val zeros = exponent.toLong() - fraction.length + (digits.length - significant.length)
            if (zeros !in 0..2 || significant.length + zeros > 3) return null
            return (significant + "0".repeat(zeros.toInt())).toInt().takeIf { it <= 100 }
        }
    }
}
