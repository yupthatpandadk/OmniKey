package com.omnikey.keyboard.keyboard

enum class KeyType { CHAR, SHIFT, DELETE, ENTER, SPACE, SYMBOLS, LETTERS, MORE_SYMBOLS, LANGUAGE, EMOJI, NUMPAD }

data class Key(
    val label: String,
    val type: KeyType = KeyType.CHAR,
    val width: Float = 1f,
    /** Characters shown when the key is long-pressed. */
    val popup: List<String> = emptyList(),
    /** Small hint drawn in the corner (usually the first popup char). */
    val hint: String? = null,
)

data class KeyboardLayout(val id: String, val rows: List<List<Key>>) {
    val isLetters get() = id.startsWith("letters")
}

object Layouts {
    private val accents = mapOf(
        "a" to listOf("à", "á", "â", "ä", "ã", "æ", "å", "ā"),
        "e" to listOf("é", "è", "ê", "ë", "ē", "€"),
        "i" to listOf("í", "ì", "î", "ï", "ī"),
        "o" to listOf("ó", "ò", "ô", "ö", "õ", "ø", "œ"),
        "u" to listOf("ú", "ù", "û", "ü", "ū"),
        "c" to listOf("ç", "ć", "č"),
        "n" to listOf("ñ", "ń"),
        "s" to listOf("ß", "ś", "š", "$"),
        "y" to listOf("ý", "ÿ", "¥"),
        "z" to listOf("ž", "ź", "ż"),
        "l" to listOf("ł"),
        "d" to listOf("ð"),
        "t" to listOf("þ"),
        "g" to listOf("ğ"),
        "æ" to listOf("ä"),
        "ø" to listOf("ö", "œ"),
        "å" to listOf("ä", "á"),
    )
    private val topRowNumbers = "1234567890".map { it.toString() }

    private fun letterRow(chars: String, numberHints: Boolean = false): List<Key> =
        chars.mapIndexed { i, ch ->
            val s = ch.toString()
            val pops = mutableListOf<String>()
            val hint = if (numberHints && i < 10) topRowNumbers[i] else null
            if (hint != null) pops += hint
            pops += accents[s].orEmpty()
            Key(s, popup = pops, hint = hint)
        }

    private fun bottomRow(showLanguage: Boolean, rowUnits: Float): List<Key> = buildList {
        add(Key("?123", KeyType.SYMBOLS, 1.5f))
        add(Key(",", popup = listOf(";", ":", "'", "\""), width = 1f))
        if (showLanguage) add(Key("🌐", KeyType.LANGUAGE, 1f))
        add(Key("😊", KeyType.EMOJI, 1f))
        // Space takes what is left, so the row lines up with the letters like Gboard
        add(Key("space", KeyType.SPACE, rowUnits - 6f - (if (showLanguage) 1f else 0f)))
        add(Key(".", popup = listOf("!", "?", "…", "-", "/", "@", "#", "&"), width = 1f))
        add(Key("⏎", KeyType.ENTER, 1.5f))
    }

    private fun numberRow(): List<Key> = topRowNumbers.mapIndexed { i, n ->
        val extra = listOf("¹", "²", "³", "¼", "½", "¾", "", "", "", "ⁿ")[i]
        Key(n, popup = listOfNotNull(extra.ifEmpty { null }))
    }

    fun letters(language: String, numberRow: Boolean, showLanguage: Boolean): KeyboardLayout {
        val rows = mutableListOf<List<Key>>()
        if (numberRow) rows += numberRow()
        val hints = !numberRow
        when (language) {
            "da" -> {
                rows += letterRow("qwertyuiopå", hints)
                rows += letterRow("asdfghjklæø")
                rows += listOf(Key("⇧", KeyType.SHIFT, 1.5f)) + letterRow("zxcvbnm") + Key("⌫", KeyType.DELETE, 1.5f)
            }
            else -> {
                rows += letterRow("qwertyuiop", hints)
                rows += listOf(Key("", KeyType.CHAR, 0.5f)) + letterRow("asdfghjkl") + Key("", KeyType.CHAR, 0.5f)
                rows += listOf(Key("⇧", KeyType.SHIFT, 1.5f)) + letterRow("zxcvbnm") + Key("⌫", KeyType.DELETE, 1.5f)
            }
        }
        rows += bottomRow(showLanguage, if (language == "da") 11f else 10f)
        return KeyboardLayout("letters_$language", rows)
    }

    // Same key order as Gboard
    fun symbols(): KeyboardLayout = KeyboardLayout(
        "symbols",
        listOf(
            numberRow(),
            listOf("@", "#", "$", "_", "&", "-", "+", "(", ")", "/").map { s ->
                Key(s, popup = when (s) {
                    "$" -> listOf("€", "£", "¥", "¢", "kr")
                    "-" -> listOf("–", "—", "·")
                    "(" -> listOf("[", "{", "<")
                    ")" -> listOf("]", "}", ">")
                    "&" -> listOf("§")
                    else -> emptyList()
                })
            },
            listOf(Key("=\\<", KeyType.MORE_SYMBOLS, 1.5f)) +
                listOf("*", "\"", "'", ":", ";", "!", "?").map { s ->
                    Key(s, popup = when (s) {
                        "\"" -> listOf("“", "”", "„", "«", "»")
                        "'" -> listOf("‘", "’", "‚", "‹", "›")
                        "!" -> listOf("¡")
                        "?" -> listOf("¿")
                        "*" -> listOf("★", "†", "‡")
                        else -> emptyList()
                    })
                } + Key("⌫", KeyType.DELETE, 1.5f),
            listOf(
                Key("ABC", KeyType.LETTERS, 1.5f), Key(","), Key("1234", KeyType.NUMPAD),
                Key("space", KeyType.SPACE, 4.5f), Key("."), Key("⏎", KeyType.ENTER, 1.5f)
            )
        )
    )

    fun moreSymbols(): KeyboardLayout = KeyboardLayout(
        "more_symbols",
        listOf(
            listOf("~", "`", "|", "•", "√", "π", "÷", "×", "§", "∆").map { Key(it) },
            listOf("£", "¢", "€", "¥", "^", "°", "=", "{", "}", "\\").map { Key(it) },
            listOf(Key("?123", KeyType.SYMBOLS, 1.5f)) +
                listOf("%", "©", "®", "™", "✓", "[", "]").map { Key(it) } + Key("⌫", KeyType.DELETE, 1.5f),
            listOf(
                Key("ABC", KeyType.LETTERS, 1.5f), Key("<"), Key("1234", KeyType.NUMPAD),
                Key("space", KeyType.SPACE, 4.5f), Key(">"), Key("⏎", KeyType.ENTER, 1.5f)
            )
        )
    )

    /** Gboard-style number pad (1234 key, and number / phone fields). */
    fun numberPad(phone: Boolean): KeyboardLayout = KeyboardLayout(
        "numpad",
        listOf(
            listOf(Key("+", width = 1.5f), Key("1", width = 2.4f), Key("2", width = 2.4f), Key("3", width = 2.4f),
                Key(if (phone) "#" else "%", width = 1.5f)),
            listOf(Key("-", width = 1.5f), Key("4", width = 2.4f), Key("5", width = 2.4f), Key("6", width = 2.4f),
                Key("space", KeyType.SPACE, 1.5f)),
            listOf(Key("*", width = 1.5f), Key("7", width = 2.4f), Key("8", width = 2.4f), Key("9", width = 2.4f),
                Key("⌫", KeyType.DELETE, 1.5f)),
            listOf(
                Key("ABC", KeyType.LETTERS, 1.5f), Key(if (phone) "(" else ",", width = 0.95f), Key("!?#", KeyType.SYMBOLS, 1.3f),
                Key("0", width = 2.4f, popup = listOf("+")), Key(if (phone) ")" else "=", width = 1.3f), Key(".", width = 0.95f),
                Key("⏎", KeyType.ENTER, 1.5f)
            ),
        )
    )
}
