package net.ts.taild80ca0.atlas.twa.data.matching

import org.json.JSONArray
import org.json.JSONObject

/**
 * The examples shared with the Rails suite (test/fixtures/files/matching_corpus.json,
 * exposed to the unit tests as a resource by app/build.gradle).
 */
object MatchingCorpus {
    val json: JSONObject by lazy {
        val stream = checkNotNull(MatchingCorpus::class.java.classLoader?.getResourceAsStream("matching_corpus.json")) {
            "matching_corpus.json is not on the test classpath"
        }
        JSONObject(stream.bufferedReader(Charsets.UTF_8).use { it.readText() })
    }

    fun section(name: String): JSONArray = json.getJSONArray(name)

    fun strings(array: JSONArray): List<String> = (0 until array.length()).map { array.getString(it) }
}
