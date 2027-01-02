package net.ts.taild80ca0.atlas.twa.data.matching

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Runs the examples of matching_corpus.json against the Kotlin port. The Rails suite
 * (test/services/matching_corpus_test.rb) runs the same file against the originals,
 * so any difference in behavior between the runtimes fails one of the two.
 * The sections about categories and adding are the server's alone.
 */
class MatchingCorpusTest {
    @Test
    fun theTransliterationTableIsExactlyTheOneRailsApplies() {
        val expected = MatchingCorpus.json.getJSONObject("transliteration")
        val actual = Transliteration.APPROXIMATIONS.mapKeys { String(Character.toChars(it.key)) }

        assertEquals(expected.length(), actual.size)
        expected.keys().forEach { char -> assertEquals("approximation of $char", expected.getString(char), actual[char]) }
    }

    @Test
    fun normalizerProducesThePlainFormAndTheKeyOfEveryExample() {
        val cases = MatchingCorpus.section("normalize")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val input = case.getString("input")
            assertEquals("plain(${case.getString("input")})", case.getString("plain"), TextNormalizer.plain(input))
            assertEquals("key($input)", case.getString("key"), TextNormalizer.key(input))
        }
    }

    @Test
    fun splitterSplitsEveryExampleTheSameWay() {
        val cases = MatchingCorpus.section("split")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val input = case.getString("input")
            assertEquals("split($input)", MatchingCorpus.strings(case.getJSONArray("names")), ItemNameSplitter.split(input))
            assertEquals("rest($input)", case.optString("rest", ""), ItemNameSplitter.rest(input))
        }
    }
}
