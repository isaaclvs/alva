package net.ts.taild80ca0.atlas.twa.data.matching

/**
 * Kotlin twin of Rails' `TextNormalizer`: the one key used on the device for
 * categorization and duplicate detection (screens and widget alike). Its results
 * are checked against the Ruby implementation by `matching_corpus.json`.
 *
 * It follows Ruby on purpose, quirks included (see the corpus notes). Characters
 * without an approximation, such as emojis, stay in the key, so lengths are counted
 * in code points, as Ruby does, and not in UTF-16 units.
 */
object TextNormalizer {
    private const val MIN_STEM_LENGTH = 4

    /**
     * Someone typing on a phone reaches a digit for a letter inside a word:
     * "far0fa", "b4n4na", "l3ite". A digit is read that way only when it has a letter
     * right before it and another letter right after it. A digit at either edge of the
     * word, or next to punctuation, keeps its meaning: "leite 0%", "coca 2l", "500g",
     * "7up", "vitamina b12", "vitamina d3", "omega3" and "v8" are untouched. 2, 6, 8
     * and 9 have no look-alike letter and always stay.
     */
    private val DIGIT_LOOKALIKES = mapOf('0' to 'o', '1' to 'i', '3' to 'e', '4' to 'a', '5' to 's', '7' to 't')

    /** Key for matching: no accents, lowercase, single spaces, each word reduced to a singular-ish stem. */
    fun key(text: String?): String =
        plain(text).split(' ').filter { it.isNotEmpty() }.joinToString(" ") { stem(it) }

    /** The same text without accents, case or extra spaces, but not stemmed (`TextNormalizer.plain`). */
    fun plain(text: String?): String =
        foldLookalikeDigits(RubyText.squish(lowercase(Transliteration.transliterate(text.orEmpty()))))

    /** Reads look-alike digits as letters inside each word, leaving any other digit alone. */
    private fun foldLookalikeDigits(text: String): String {
        val out = StringBuilder(text.length)
        for (word in text.split(' ')) {
            if (word.isEmpty()) continue
            if (out.isNotEmpty()) out.append(' ')
            out.append(foldWord(word))
        }
        return out.toString()
    }

    private fun foldWord(word: String): String {
        val chars = word.toCharArray()
        for (index in 1 until chars.size) {
            val lookalike = DIGIT_LOOKALIKES[chars[index]] ?: continue
            if (!chars[index - 1].isAsciiLetter()) continue
            if (chars.getOrNull(index + 1)?.isAsciiLetter() != true) continue
            chars[index] = lookalike
        }
        return String(chars)
    }

    private fun Char.isAsciiLetter(): Boolean = this in 'a'..'z'

    /** Ruby's `downcase`, one code point at a time: no locale and no context (final sigma) involved. */
    private fun lowercase(text: String): String {
        val out = StringBuilder(text.length)
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            index += Character.charCount(codePoint)
            out.appendCodePoint(Character.toLowerCase(codePoint))
        }
        return out.toString()
    }

    /**
     * Applied in order, the first matching rule wins. Words shorter than
     * [MIN_STEM_LENGTH] are left alone ("gas", "sal"). The stem only needs to be
     * the same for the singular and the plural, not a real word.
     */
    private fun stem(word: String): String {
        if (word.codePointCount(0, word.length) < MIN_STEM_LENGTH) return word

        val reduced = when {
            word.endsWith("oes") || word.endsWith("aes") || word.endsWith("aos") -> word.dropLast(3) + "ao" // limões, pães
            word.endsWith("ais") -> word.dropLast(3) + "al" // cereais → cereal
            word.endsWith("eis") -> word.dropLast(3) + "el" // papéis → papel
            word.endsWith("ns") -> word.dropLast(2) + "m" // bombons → bombom
            word.endsWith("s") -> word.dropLast(1) // bananas → banana
            else -> word
        }
        // "flores" → "flore" must meet "flor", and "vinagre" must meet "vinagres".
        return if (reduced.length >= 2 && reduced.last() == 'e' && reduced[reduced.length - 2].let { it == 'r' || it == 'z' }) {
            reduced.dropLast(1)
        } else {
            reduced
        }
    }
}
