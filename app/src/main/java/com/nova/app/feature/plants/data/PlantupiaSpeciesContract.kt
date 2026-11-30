package com.nova.app.feature.plants.data

import com.nova.app.BuildConfig
import com.nova.app.core.network.ApiResult
import java.net.URI
import org.json.JSONArray
import org.json.JSONObject

data class PlantupiaBotanicalPhoto(
    val url: String,
    val thumbnail: String,
    val attribution: String,
    val licenseUrl: String,
    val sourceUrl: String,
    val identifier: String = "",
    val modifications: String = "",
)

internal data class PlantupiaSpeciesPage(
    val species: List<PlantupiaLibrarySpecies>,
    val nextOffset: Int?,
    val photoIdentificationEnabled: Boolean,
    val nextCursor: String? = null,
    val globalTaxonomyAvailable: Boolean = false,
    val collectionCovers: Map<String, PlantupiaBotanicalPhoto> = emptyMap(),
)

internal data class PlantupiaSpeciesProfile(
    val species: PlantupiaLibrarySpecies,
    val taxonomy: JSONObject?,
    val guide: JSONObject?,
    val scientificSynonyms: List<String>,
    val knowledge: List<JSONObject>,
    val gallery: List<PlantupiaBotanicalPhoto> = emptyList(),
)

/** Species use stable reference slugs, independent of personal plant UUIDs. */
internal fun parsePlantupiaSpeciesList(body: JSONObject): ApiResult<List<PlantupiaLibrarySpecies>> =
    parsePlantupiaResponse(body) { speciesRows(it) }

internal fun parsePlantupiaSpeciesPage(body: JSONObject, offset: Int): ApiResult<PlantupiaSpeciesPage> =
    parsePlantupiaResponse(body) { envelope ->
        val next = envelope.optInt("next_offset", -1).takeIf { !envelope.isNull("next_offset") }
        require(next == null || next > offset)
        val covers = envelope.optJSONObject("collection_covers") ?: JSONObject()
        PlantupiaSpeciesPage(
            speciesRows(envelope), next, envelope.optBoolean("photo_identification_enabled"),
            envelope.optString("next_cursor").takeIf { !envelope.isNull("next_cursor") && it.isNotBlank() },
            envelope.optBoolean("global_taxonomy_available"),
            covers.keys().asSequence().take(11).mapNotNull { name ->
                covers.optJSONObject(name)?.let(::parsePhoto)?.let { name to it }
            }.toMap(),
        )
    }

internal fun parsePlantupiaSpeciesProfile(body: JSONObject, key: String): ApiResult<PlantupiaSpeciesProfile> =
    parsePlantupiaResponse(body) { item ->
        val species = parseSpecies(item)
        require(species.key == key)
        val synonyms = item.optJSONArray("scientific_synonyms") ?: JSONArray()
        val knowledge = item.optJSONArray("knowledge") ?: JSONArray()
        val gallery = item.optJSONArray("gallery") ?: JSONArray()
        PlantupiaSpeciesProfile(
            species, item.optJSONObject("taxonomy"), item.optJSONObject("guide"),
            (0 until synonyms.length()).mapNotNull { synonyms.optString(it).takeIf(String::isNotBlank) },
            (0 until knowledge.length()).mapNotNull { knowledge.optJSONObject(it) },
            (0 until minOf(gallery.length(), 6)).mapNotNull { gallery.optJSONObject(it)?.let(::parsePhoto) },
        )
    }

private fun speciesRows(envelope: JSONObject): List<PlantupiaLibrarySpecies> {
    val rows = envelope.optJSONArray("results") ?: throw IllegalArgumentException("Missing species list")
    require(rows.length() <= 25)
    return List(rows.length()) { index -> parseSpecies(rows.getJSONObject(index)) }
}

private fun parseSpecies(raw: JSONObject): PlantupiaLibrarySpecies {
    val aliases = raw.optJSONArray("aliases") ?: JSONArray()
    return PlantupiaLibrarySpecies(
        key = requiredPlantupiaString(raw, "key"),
        scientificName = requiredPlantupiaString(raw, "scientific_name"),
        aliases = (0 until aliases.length()).mapNotNull { i ->
            aliases.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }
        },
        reviewedGuideAvailable = raw.optBoolean("has_published_guide"),
        commonName = raw.optString("common_name"),
        photo = raw.optJSONObject("photo")?.let(::parsePhoto),
    )
}

private fun parsePhoto(image: JSONObject): PlantupiaBotanicalPhoto? {
    val url = image.optString("url")
    val thumbnail = image.optString("thumbnail_url")
    val author = image.optString("attribution")
    val license = image.optString("license_url")
    val source = image.optString("source_url")
    if (!allowedPhotoUrl(url) || !allowedPhotoUrl(thumbnail) || !license.startsWith("https://") ||
        !source.startsWith("https://") || author.isBlank()) return null
    return PlantupiaBotanicalPhoto(url, thumbnail, author, license, source, image.optString("identifier"),
        image.optString("modifications"))
}

private fun allowedPhotoUrl(url: String): Boolean {
    if (url.startsWith("https://")) return true
    if (BuildConfig.BUILD_TYPE != "qa" || BuildConfig.PLANTUPIA_QA_API_URL.isEmpty()) return false
    return runCatching {
        val candidate = URI(url)
        val api = URI(BuildConfig.PLANTUPIA_QA_API_URL)
        candidate.scheme == "http" && api.scheme == "http" && candidate.host != null &&
            candidate.host == api.host && candidate.port == api.port && candidate.userInfo == null &&
            candidate.path.startsWith("/api/v1/plantupia/library/media/")
    }.getOrDefault(false)
}
