package ani.dantotsu.settings

import ani.dantotsu.media.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionReposTest {

    private val keiyoushiPb = "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.pb"
    private val keiyoushiJson = "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.min.json"

    @Test
    fun sameRepoWrittenDifferentlyIsOneRepo() {
        val variants = listOf(
            keiyoushiPb,
            keiyoushiJson,
            "http://raw.githubusercontent.com/Keiyoushi/Extensions/repo/index.min.json/",
            "https://github.com/keiyoushi/extensions/blob/repo/index.min.json",
            "$keiyoushiPb?raw=true",
        )
        assertEquals(1, variants.map { ExtensionRepos.key(it) }.toSet().size)
    }

    @Test
    fun mergeSkipsDuplicatesAndCollapsesExistingOnes() {
        val merged = ExtensionRepos.merge(listOf(keiyoushiJson, keiyoushiPb), keiyoushiPb)
        assertEquals(setOf(keiyoushiJson), merged)
    }

    @Test
    fun mergeAddsNewRepo() {
        val other = "https://raw.githubusercontent.com/yuzono/anime-repo/repo/index.min.json"
        assertEquals(setOf(keiyoushiPb, other), ExtensionRepos.merge(listOf(keiyoushiPb), other))
    }

    @Test
    fun addedSuggestionIsNoLongerOffered() {
        assertTrue(ExtensionRepos.missingSuggestions(MediaType.MANGA, listOf(keiyoushiJson)).isEmpty())
        assertEquals(1, ExtensionRepos.missingSuggestions(MediaType.MANGA, emptyList()).size)
    }
}
