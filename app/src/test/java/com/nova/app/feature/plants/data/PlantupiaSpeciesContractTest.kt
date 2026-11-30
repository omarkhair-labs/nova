package com.nova.app.feature.plants.data

import com.nova.app.core.network.ApiResult
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PlantupiaSpeciesContractTest {
    @Test fun publishedLibraryUsesCuratedSlugRatherThanPrivatePlantUuid() {
        val alias = JSONObject().put("name", "Rubber plant").put("language", "en")
        val item = JSONObject().put("key", "ficus-elastica")
            .put("scientific_name", "Ficus elastica")
            .put("aliases", JSONArray().put(alias))
            .put("has_published_guide", true)
        val result = parsePlantupiaSpeciesList(JSONObject().put("results", JSONArray().put(item)))
        assertTrue(result is ApiResult.Success)
        val species = (result as ApiResult.Success).value.single()
        assertEquals("ficus-elastica", species.key)
        assertEquals("Rubber plant", species.aliases.single())
        assertTrue(species.reviewedGuideAvailable)
    }

    @Test fun libraryFailsClosedOnMalformedEnvelopes() {
        val invalid = listOf(
            JSONObject(),
            JSONObject().put("results", JSONObject()),
            JSONObject().put("results", JSONArray().put(JSONObject().put("id", "private-plant"))),
            JSONObject().put("results", JSONArray().put("not a curated type")),
        )
        invalid.forEach { payload ->
            assertTrue(parsePlantupiaSpeciesList(payload) is ApiResult.Failure)
        }
    }

    @Test fun emptyPublishedLibraryIsValidAndDoesNotFakePlants() {
        val result = parsePlantupiaSpeciesList(JSONObject().put("results", JSONArray()))
        assertTrue(result is ApiResult.Success)
        assertTrue((result as ApiResult.Success).value.isEmpty())
    }

    @Test fun taxonomyCursorAndReferenceFieldsStaySeparateFromCare() {
        val reference = JSONObject().put("key", "wcvp-129588").put("scientific_name", "Monstera deliciosa")
            .put("scientific_synonyms", JSONArray().put("Philodendron pertusum"))
            .put("knowledge", JSONArray().put(JSONObject().put("field", "native_range").put("state", "sourced")))
        val page = parsePlantupiaSpeciesPage(JSONObject().put("results", JSONArray().put(reference))
            .put("global_taxonomy_available", true).put("next_cursor", "opaque-token"), 0) as ApiResult.Success
        assertEquals("opaque-token", page.value.nextCursor)
        assertTrue(page.value.globalTaxonomyAvailable)
        assertNull(page.value.nextOffset)
        val profile = parsePlantupiaSpeciesProfile(reference, "wcvp-129588") as ApiResult.Success
        assertEquals("Philodendron pertusum", profile.value.scientificSynonyms.single())
        assertEquals("native_range", profile.value.knowledge.single().getString("field"))
        assertNull(profile.value.guide)
    }
}
