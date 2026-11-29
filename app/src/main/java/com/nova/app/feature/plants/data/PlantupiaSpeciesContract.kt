package com.nova.app.feature.plants.data

import com.nova.app.core.network.ApiResult
import org.json.JSONArray
import org.json.JSONObject

data class PlantupiaBotanicalPhoto(
    val url: String,
    val thumbnail: String,
    val attribution: String,
    val licenseUrl: String,
    val sourceUrl: String,
    val identifier: String = "",
)

internal data class PlantupiaSpeciesPage(
    val species: List<PlantupiaLibrarySpecies>,
    val nextOffset: Int?,
    val photoIdentificationEnabled: Boolean,
)

internal data class PlantupiaSpeciesProfile(
    val species: PlantupiaLibrarySpecies,
    val taxonomy: JSONObject?,
    val guide: JSONObject?,
)

/** Species use stable reference slugs, independent of personal plant UUIDs. */
internal fun parsePlantupiaSpeciesList(body: JSONObject): ApiResult<List<PlantupiaLibrarySpecies>> =
    parsePlantupiaResponse(body) { speciesRows(it) }

internal fun parsePlantupiaSpeciesPage(body: JSONObject, offset: Int): ApiResult<PlantupiaSpeciesPage> =
    parsePlantupiaResponse(body) { envelope ->
        val next = envelope.optInt("next_offset", -1).takeIf { !envelope.isNull("next_offset") }
        require(next == null || next > offset)
        PlantupiaSpeciesPage(speciesRows(envelope), next, envelope.optBoolean("photo_identification_enabled"))
    }

internal fun parsePlantupiaSpeciesProfile(body: JSONObject, key: String): ApiResult<PlantupiaSpeciesProfile> =
    parsePlantupiaResponse(body) { item ->
        val species = parseSpecies(item)
        require(species.key == key)
        PlantupiaSpeciesProfile(species, item.optJSONObject("taxonomy"), item.optJSONObject("guide"))
    }

private fun speciesRows(envelope: JSONObject): List<PlantupiaLibrarySpecies> {
    val rows = envelope.optJSONArray("results") ?: throw IllegalArgumentException("Missing species list")
    require(rows.length() <= 25)
    return List(rows.length()) { index -> parseSpecies(rows.getJSONObject(index)) }
}

private fun parseSpecies(raw: JSONObject): PlantupiaLibrarySpecies {
    val aliases = raw.optJSONArray("aliases") ?: JSONArray()
    val photo = raw.optJSONObject("photo")?.let { image ->
        val url = image.optString("url")
        val thumbnail = image.optString("thumbnail_url")
        val author = image.optString("attribution")
        val license = image.optString("license_url")
        val source = image.optString("source_url")
        if (listOf(url, thumbnail, license, source).all { it.startsWith("https://") } && author.isNotBlank()) {
            PlantupiaBotanicalPhoto(url, thumbnail, author, license, source, image.optString("identifier"))
        } else null
    }
    return PlantupiaLibrarySpecies(
        key = requiredPlantupiaString(raw, "key"),
        scientificName = requiredPlantupiaString(raw, "scientific_name"),
        aliases = (0 until aliases.length()).mapNotNull { i ->
            aliases.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }
        },
        reviewedGuideAvailable = raw.optBoolean("has_published_guide"),
        commonName = raw.optString("common_name"),
        photo = photo,
    )
}
