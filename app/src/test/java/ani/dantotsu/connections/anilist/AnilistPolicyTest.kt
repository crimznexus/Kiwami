package ani.dantotsu.connections.anilist

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnilistPolicyTest {
    private fun response(body: String) = Json.parseToJsonElement(body).jsonObject

    @Test fun permissionAloneNeverForcesAdultResults() {
        assertNull(adultFilter(allowed = true, exclusive = false))
        assertEquals(true, adultFilter(allowed = true, exclusive = true))
        assertEquals(false, adultFilter(allowed = false, exclusive = true))
        assertEquals(false, adultFilter(allowed = false, exclusive = false))
    }

    @Test fun discoveryNeverSendsAnAdultOnlyFilter() {
        for (type in listOf("ANIME", "MANGA")) {
            for (page in listOf(1, 2)) {
                fun variables(allowed: Boolean) = response(searchVariables(mapOf(
                    "type" to type, "page" to page, "isAdult" to adultFilter(allowed)
                )))
                assertFalse(variables(true).containsKey("isAdult"))
                assertEquals("false", variables(false)["isAdult"].toString())
            }
        }
    }

    @Test fun missingResponsesNeverConfirmListWrites() {
        assertFalse(null.confirmedDeletion())
        assertFalse(null.confirmedLists(listOf("A"), null))
        assertFalse(response("""{"data":null}""").confirmedDeletion())
        assertFalse(response("""{"data":{}}""").confirmedLists(emptyList(), null))
    }

    @Test fun deletionRequiresAffirmativeResponseWithoutErrors() {
        val data = """"data":{"DeleteCustomList":{"deleted":true}}"""
        assertTrue(response("{$data}").confirmedDeletion())
        assertFalse(response("""{$data,"errors":[{"message":"failed"}]}""").confirmedDeletion())
        assertFalse(response("""{"data":{"DeleteCustomList":{"deleted":false}}}""").confirmedDeletion())
    }

    @Test fun updateChecksOnlyRequestedListsIncludingEmptyCollections() {
        val result = response("""{"data":{"UpdateUser":{"mediaListOptions":{
            "animeList":{"customLists":["A","B"]},"mangaList":{"customLists":[]}
        }}}}""")
        assertTrue(result.confirmedLists(listOf("A","B"), null))
        assertTrue(result.confirmedLists(null, emptyList()))
        assertFalse(result.confirmedLists(listOf("A"), emptyList()))
        assertFalse(result.confirmedLists(listOf("A","B"), listOf("C")))
    }

    @Test fun mixedSearchPreservesQuotedUnicodeInputAndOmitsAdultFilter() {
        val title = "A  \"title\" \\ 漫画"
        val variables = response(searchVariables(mapOf(
            "search" to title, "page" to 2, "isAdult" to adultFilter(true, false)
        )))
        assertEquals(kotlinx.serialization.json.JsonPrimitive(title), variables["search"])
        assertEquals(kotlinx.serialization.json.JsonPrimitive(2), variables["page"])
        assertFalse("isAdult" in variables)
        assertFalse(aniMangaSearch(50).contains("isAdult: Boolean = false"))
    }

    @Test fun changingSearchResetsPaginationWhilePreservingNewText() {
        val current = object : SearchResults<Int> {
            override var page = 3
            override var results = mutableListOf(2, 4)
            override var search: String? = "new"
            override var hasNextPage = true
        }
        current.resetPage(false)
        assertEquals(1, current.page)
        assertFalse(current.hasNextPage)
        assertTrue(current.results.isEmpty())
        assertEquals("new", current.search)
        current.resetPage(true)
        assertNull(current.search)
    }
}
