package com.nova.app.feature.plants.data

import android.content.Context
import android.net.Uri
import com.nova.app.feature.plants.ownedCaptureFile
import com.nova.app.core.auth.NovaSessionStore
import com.nova.app.core.auth.authenticatedRequest
import com.nova.app.core.network.ApiResult
import com.nova.app.core.network.NovaApiClient
import com.nova.app.core.network.UploadFile
import com.nova.app.core.messaging.NovaMessagingRepository
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

data class PlantupiaSpace(
    val id: String,
    val name: String,
    val description: String,
    val location: String,
    val canAddPlant: Boolean = false,
    // A missing flag on an older deployed preview is NOT proof of denied access.
    // Creation stays disabled until authority is confirmed by the server.
    val canAddPlantPermissionReported: Boolean = true,
    val livingSystemsEnabled: Boolean = false,
    val photoIdentificationEnabled: Boolean = false,
    val environment: String = "",
    val canRelocatePlants: Boolean = false,
)

/** A curated reference type; not evidence verifying a customer's physical plant. */
data class PlantupiaLibrarySpecies(
    val key: String,
    val scientificName: String,
    val aliases: List<String>,
    val reviewedGuideAvailable: Boolean,
    val commonName: String = "",
    val photo: PlantupiaBotanicalPhoto? = null,
)

data class PlantupiaPlant(
    val id: String,
    val spaceId: String,
    val label: String,
    val name: String,
    val species: String,
    val placement: String,
    val coverPhoto: String,
    val active: Boolean,
    val canRecord: Boolean,
    val lastEventKind: String,
    val lastEventAt: String,
    val nextFollowUpOn: String = "",
    val identityState: String = "unknown",
    val selectedSpeciesKey: String? = null,
)

/** An actual server-generated answer. No scripted/mock reply is used in the UI. */
data class PlantupiaAssistantReply(
    val answer: String,
    val scope: String,
    val uncertainty: String,
    val sourceLinks: List<String>,
)

data class PlantupiaAssistantTurn(val role: String, val content: String)

data class PlantupiaHistoryPage(val events: List<PlantupiaCareEvent>, val nextOffset: Int?)

data class PlantupiaCareEvent(
    val id: String,
    val kind: String,
    val note: String,
    val evidence: String,
    val observedAt: String,
    val photoUrl: String,
    val followUpOn: String,
    val followUpCompletedAt: String,
    // UUID of the original private care/observation event closed by an outcome.
    val followUpFor: String = "",
    val captureFlags: List<String> = emptyList(),
)


data class PlantupiaCirclePage(
    val questions: List<PlantupiaQuestion>,
    val nextCursor: String?,
)

data class PlantupiaQuestion(
    val id: String,
    val postId: Long,
    val topic: String,
    val caption: String,
    val imageUrl: String,
    val authorName: String,
    val comments: Int,
    val resolved: Boolean,
    val isMine: Boolean,
    // Explicit public post-author identity. These are never private plant
    // records; deleted accounts receive a generic, non-identifying placeholder.
    val authorId: Long = 0L,
    val authorAvatarUrl: String = "",
    val authorAvatarVariant: Int = -1,
    val authorDeleted: Boolean = false,
    val authorUsername: String = "",
)

/**
 * Uses the existing Nova Oracle-hosted API and login session.
 * Nova's existing sessions/media/social architecture are not rebuilt.
 * The Plantupia domain remains a separate backend app with object-level permissions.
 */
class PlantupiaRepository(
    context: Context,
    private val api: NovaApiClient = NovaApiClient(NovaMessagingRepository.PRODUCTION_API_URL),
) {
    private val appContext = context.applicationContext
    private val sessionStore = NovaSessionStore(appContext)
    // A repository belongs to the login that created it, never a later account.
    private val initialSession = sessionStore.load()
    fun isCurrentSession(): Boolean = initialSession?.let { sessionStore.current(it.identity) != null } == true

    private val submissions by lazy {
        PlantupiaSubmissionJournal(java.io.File(appContext.noBackupFilesDir, "plantupia-submissions"), NovaMessagingRepository.PRODUCTION_API_URL)
    }
    private val submissionAccount get() = initialSession?.cachedUser?.id?.takeIf { it > 0L } ?: error("Please log in again.")

    suspend fun delivery(token: String, confirm: Boolean = false): ApiResult<PlantupiaDelivery> = authorized { bearer ->
        val payload = JSONObject().put("invitation", token)
        if (confirm) payload.put("confirm", true)
        when (val response = api.requestJson(
            path = if (confirm) "plantupia/handovers/claim/" else "plantupia/handovers/preview/",
            method = "POST", body = payload, bearerToken = bearer,
        )) {
            is ApiResult.Failure -> response.copy(message = handoverFailure(response.statusCode))
            is ApiResult.Success -> parsePlantupiaResponse(response.value) { parseDelivery(it, confirm) }
        }
    }

    suspend fun careGuide(plantId: String): ApiResult<PlantupiaCareGuide> = authorized { bearer ->
        when (val response = api.requestJson("plantupia/plants/$plantId/care-guide/", bearerToken = bearer)) {
            is ApiResult.Failure -> response
            is ApiResult.Success -> parsePlantupiaResponse(response.value) { parseCareGuide(it, plantId) }
        }
    }

    /** The AI key lives server-side; private plant context is opt-in per request. */
    suspend fun askAssistant(
        message: String,
        plantId: String? = null,
        includeContext: Boolean = false,
        conversation: List<PlantupiaAssistantTurn> = emptyList(),
        historyDay: String? = null,
    ): ApiResult<PlantupiaAssistantReply> = authorized { token ->
        val payload = JSONObject()
            .put("message", message.trim())
            .put("include_my_plant_context", includeContext)
            .put("include_recorded_evidence", includeContext)
            .put("include_guide_and_layout", includeContext)
        if (!plantId.isNullOrBlank()) payload.put("plant_id", plantId)
        if (includeContext) payload.put("calendar_zone", java.time.ZoneId.systemDefault().id)
        if (includeContext && historyDay != null) payload.put("observed_on", historyDay)
        if (conversation.isNotEmpty()) {
            payload.put("conversation", JSONArray().apply {
                conversation.takeLast(8).forEach { turn ->
                    put(JSONObject()
                        .put("role", turn.role)
                        .put("content", turn.content.take(1200)))
                }
            })
        }
        when (val response = api.requestJson(
            path = if (includeContext && historyDay != null) "plantupia/assistant/ask-history/" else "plantupia/assistant/ask/",
            method = "POST",
            body = payload,
            bearerToken = token,
            readTimeoutMillis = 26_000,
        )) {
            is ApiResult.Failure -> response
            is ApiResult.Success -> {
                val json = response.value
                val answer = json.optString("answer").trim()
                if (answer.isEmpty()) {
                    ApiResult.Failure("The assistant returned an incomplete response. Please try again.")
                } else {
                    val sources = json.optJSONArray("source_links")
                    ApiResult.Success(
                        PlantupiaAssistantReply(
                            answer = answer,
                            scope = json.optString("scope", "general"),
                            uncertainty = json.optString("uncertainty"),
                            sourceLinks = buildList {
                                if (sources != null) for (i in 0 until sources.length()) {
                                    val url = sources.optString(i)
                                    if (url.startsWith("https://")) add(url)
                                }
                            },
                        )
                    )
                }
            }
        }
    }

    /** A new user's first space is owned by that user, not a company admin. */
    suspend fun createSpace(name: String, description: String, location: String, environment: String = ""): ApiResult<String> =
        authorized { token ->
            when (val response = api.requestJson(
                path = "plantupia/spaces/",
                method = "POST",
                body = JSONObject()
                    .put("name", name.trim())
                    .put("description", description.trim())
                    .put("location_note", location.trim())
                    .apply { if (environment.isNotBlank()) put("environment", environment) },
                bearerToken = token,
            )) {
                is ApiResult.Failure -> response
                is ApiResult.Success -> parsePlantupiaResponse(response.value) { requiredPlantupiaId(it) }
            }
        }

    /** Authorized private space metadata only, never its ownership or memberships. */
    suspend fun updateSpaceDetails(
        spaceId: String,
        name: String,
        description: String,
        location: String,
        environment: String? = null,
    ): ApiResult<Unit> = authorized { token ->
        when (val response = api.requestJson(
            path = "plantupia/spaces/$spaceId/",
            method = "PATCH",
            body = JSONObject()
                .put("name", name.trim())
                .put("description", description.trim())
                .put("location_note", location.trim())
                .apply { if (environment != null) put("environment", environment) },
            bearerToken = token,
        )) {
            is ApiResult.Success -> parsePlantupiaResponse(response.value) { requiredPlantupiaId(it, spaceId); Unit }
            is ApiResult.Failure -> response
        }
    }

    /** Uploading a cover photo is private; it never creates a public post. */
    suspend fun createPlant(
        spaceId: String,
        name: String,
        species: String,
        placement: String,
        photoUri: Uri?,
        selectedSpeciesKey: String? = null,
    ): ApiResult<String> = authorized { token ->
        val fields = mutableMapOf(
            "space" to spaceId,
            "label" to name.trim(),
            "species_label" to species.trim(),
            "placement_note" to placement.trim(),
            "unit_type" to "individual",
        )
        selectedSpeciesKey?.takeIf { it.isNotBlank() }?.let { fields["selected_species_key"] = it }
        val response = if (photoUri == null) {
            api.requestJson(
                path = "plantupia/plants/",
                method = "POST",
                body = JSONObject().apply { fields.forEach { (key, value) -> put(key, value) } },
                bearerToken = token,
            )
        } else {
            val photo = when (val result = loadPrivatePhoto(photoUri)) {
                is ApiResult.Failure -> return@authorized result
                is ApiResult.Success -> result.value
            }
            api.requestMultipart(
                path = "plantupia/plants/",
                method = "POST",
                fields = fields,
                fileField = "cover_photo",
                file = photo,
                bearerToken = token,
            )
        }
        when (response) {
            is ApiResult.Failure -> response
            is ApiResult.Success -> parsePlantupiaResponse(response.value) { requiredPlantupiaId(it) }
        }
    }

    /** Changes shared plant context only for owners/managers on the server. */
    suspend fun updatePlantDetails(
        plantId: String,
        sharedName: String,
        species: String,
        placement: String,
    ): ApiResult<Unit> = authorized { token ->
        when (val response = api.requestJson(
            path = "plantupia/plants/$plantId/",
            method = "PATCH",
            body = JSONObject()
                .put("label", sharedName.trim())
                .put("species_label", species.trim())
                .put("placement_note", placement.trim()),
            bearerToken = token,
        )) {
            is ApiResult.Failure -> response
            is ApiResult.Success -> parsePlantupiaResponse(response.value) { requiredPlantupiaId(it, plantId); Unit }
        }
    }

    internal suspend fun relocatePlant(plantId: String, spaceId: String): ApiResult<Unit> =
        authorized { token ->
            when (val response = api.requestJson(
                path = "plantupia/plants/$plantId/relocate/",
                method = "POST",
                body = JSONObject().put("space", spaceId),
                bearerToken = token,
            )) {
                is ApiResult.Failure -> response
                is ApiResult.Success -> parsePlantupiaResponse(response.value) {
                    requiredPlantupiaId(it, plantId)
                    require(requiredPlantupiaString(it, "space") == spaceId)
                }
            }
        }

    /** Upload a real private photo for an already connected or delivered plant.

     * The server applies per-plant care permissions, image normalization and
     * auditing. Nothing is made public, and the botanical identity is unchanged.
     */
    suspend fun updatePlantCoverPhoto(
        plantId: String,
        photoUri: Uri,
    ): ApiResult<Unit> = authorized { token ->
        val photo = when (val result = loadPrivatePhoto(photoUri)) {
            is ApiResult.Failure -> return@authorized result
            is ApiResult.Success -> result.value
        }
        when (val response = api.requestMultipart(
            path = "plantupia/plants/$plantId/cover/",
            method = "POST",
            fields = emptyMap(),
            fileField = "cover_photo",
            file = photo,
            bearerToken = token,
        )) {
            is ApiResult.Failure -> response
            is ApiResult.Success -> parsePlantupiaResponse(response.value) {
                requiredPlantupiaId(it, plantId)
                Unit
            }
        }
    }

    /** Reversible server-authorized archive; private photos and events remain intact. */
    suspend fun setPlantArchived(plantId: String, archived: Boolean): ApiResult<Unit> =
        authorized { token ->
            when (val response = api.requestJson(
                path = "plantupia/plants/$plantId/",
                method = "PATCH",
                body = JSONObject().put("is_active", !archived),
                bearerToken = token,
            )) {
                is ApiResult.Failure -> response
                is ApiResult.Success -> parsePlantupiaResponse(response.value) { requiredPlantupiaId(it, plantId); Unit }
            }
        }

    private suspend fun loadPrivatePhoto(uri: Uri): ApiResult<UploadFile> {
        val cameraFile = ownedCaptureFile(appContext.cacheDir, uri)
        val mimeType = when {
            uri.scheme == "file" -> if (cameraFile?.isFile == true) "image/jpeg" else null
            uri.scheme == "content" -> appContext.contentResolver.getType(uri)
            else -> null
        }?.takeIf { it == "image/jpeg" || it == "image/png" || it == "image/webp" }
            ?: return ApiResult.Failure("Choose a JPEG, PNG or WebP photo.")
        val bytes = withContext(Dispatchers.IO) {
            runCatching {
                (cameraFile?.inputStream() ?: appContext.contentResolver.openInputStream(uri))?.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val size = input.read(buffer)
                        if (size < 0) break
                        output.write(buffer, 0, size)
                        if (output.size() > 10 * 1024 * 1024) error("Too big")
                    }
                    output.toByteArray()
                }
            }.getOrNull()
        } ?: return ApiResult.Failure("Couldn't read photo. Choose an image smaller than 10 MB.")
        if (bytes.isEmpty()) return ApiResult.Failure("Choose a non-empty photo.")
        val ext = when (mimeType) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        return ApiResult.Success(UploadFile(bytes = bytes, fileName = "plant-cover.$ext", mimeType = mimeType))
    }

    /** Only published, source-reviewed species are returned; selecting one is NOT verification. */
    suspend fun librarySpecies(query: String = ""): ApiResult<List<PlantupiaLibrarySpecies>> =
        authorized { token ->
            val term = query.trim().take(80)
            val path = "plantupia/library/species/" + if (term.isBlank()) "" else
                "?q=" + java.net.URLEncoder.encode(term, "UTF-8")
            when (val response = api.requestJson(path = path, bearerToken = token)) {
                is ApiResult.Failure -> response
                is ApiResult.Success -> parsePlantupiaSpeciesList(response.value)
            }
        }

    internal suspend fun speciesPage(
        query: String,
        category: String,
        offset: Int = 0,
        cursor: String? = null,
        global: Boolean = false,
    ): ApiResult<PlantupiaSpeciesPage> =
        authorized { token ->
            val term = java.net.URLEncoder.encode(query.trim().take(80), "UTF-8")
            val filter = java.net.URLEncoder.encode(category, "UTF-8")
            val pagination = if (cursor == null) "offset=$offset" else "cursor=" + java.net.URLEncoder.encode(cursor, "UTF-8")
            val path = if (global) "plantupia/library/taxonomy/?q=$term&$pagination"
                else "plantupia/library/species/?q=$term&category=$filter&$pagination"
            when (val response = api.requestJson(path = path, bearerToken = token)) {
                is ApiResult.Failure -> response
                is ApiResult.Success -> parsePlantupiaSpeciesPage(response.value, offset)
            }
        }

    internal suspend fun speciesProfile(key: String): ApiResult<PlantupiaSpeciesProfile> =
        authorized { token ->
            require(key.matches(Regex("[a-zA-Z0-9_-]{1,100}")))
            when (val response = api.requestJson(path = "plantupia/library/species/$key/", bearerToken = token)) {
                is ApiResult.Failure -> response
                is ApiResult.Success -> parsePlantupiaSpeciesProfile(response.value, key)
            }
        }

    suspend fun spaces(): ApiResult<List<PlantupiaSpace>> =
        authorized { token ->
            parseList("plantupia/spaces/", token) { raw ->
                PlantupiaSpace(
                    id = raw.optString("id"),
                    name = requiredPlantupiaString(raw, "name"),
                    description = raw.optString("description"),
                    location = raw.optString("location_note"),
                    canAddPlant = raw.optBoolean("can_add_plant", false),
                    canAddPlantPermissionReported = raw.has("can_add_plant"),
                    livingSystemsEnabled = raw.optBoolean("living_systems_enabled"),
                    photoIdentificationEnabled = raw.optBoolean("photo_identification_enabled"),
                    environment = raw.optString("environment"),
                    canRelocatePlants = raw.optBoolean("can_relocate_plants"),
                )
            }
        }

    suspend fun plants(): ApiResult<List<PlantupiaPlant>> =
        authorized { token ->
            parseList("plantupia/plants/", token) { raw ->
                PlantupiaPlant(
                    id = raw.optString("id"),
                    spaceId = requiredPlantupiaString(raw, "space"),
                    label = requiredPlantupiaString(raw, "label"),
                    name = raw.optString("my_name").ifBlank { raw.optString("label") },
                    species = raw.optString("species_label"),
                    placement = raw.optString("placement_note"),
                    coverPhoto = api.resolveMediaUrl(raw.optString("cover_photo")),
                    active = raw.optBoolean("is_active", true),
                    canRecord = raw.optBoolean("can_record", false),
                    lastEventKind = raw.optString("last_event_kind").takeUnless { it == "null" }.orEmpty(),
                    lastEventAt = raw.optString("last_event_at").takeUnless { it == "null" }.orEmpty(),
                    nextFollowUpOn = raw.optString("next_follow_up_on").takeUnless { it == "null" }.orEmpty(),
                    selectedSpeciesKey = raw.optString("selected_species_key").takeIf {
                        !raw.isNull("selected_species_key") && it.matches(Regex("[a-zA-Z0-9_-]{1,100}"))
                    },
                    identityState = raw.optString("identity_state").takeIf {
                        it in setOf("unknown", "user_selected", "staff_verified")
                    } ?: "unknown",
                )
            }
        }

    internal suspend fun fieldEvidence(plant: String, event: String, action: String = "", data: JSONObject? = null): ApiResult<JSONObject> =
        authorized { token ->
            require(action in setOf("", "regions/", "reviews/", "suggest-region/"))
            api.requestJson(path = "plantupia/plants/$plant/events/$event/evidence/$action",
                method = if (data == null) "GET" else "POST", body = data, bearerToken = token)
        }

    internal suspend fun alignVisits(plantId: String, earlier: String, later: String, marks: JSONObject): ApiResult<JSONObject> =
        authorized { token ->
            val body = JSONObject(marks.toString()).put("earlier_event_id", earlier).put("later_event_id", later)
            api.requestJson(path = "plantupia/plants/$plantId/align-visits/", method = "POST",
                body = body, bearerToken = token)
        }

    internal suspend fun compareProjectedAreas(plantId: String, earlier: Long, later: Long): ApiResult<JSONObject> =
        authorized { token ->
            api.requestJson(path = "plantupia/plants/$plantId/compare-regions/", method = "POST",
                body = JSONObject().put("earlier_trace_id", earlier).put("later_trace_id", later)
                    .put("same_part", true).put("comparable_capture", true), bearerToken = token)
        }

    internal suspend fun room(spaceId: String, revision: Int? = null): ApiResult<PlantupiaRoom> = authorized { token ->
        val revisionQuery = revision?.let { "?revision=$it" }.orEmpty()
        when (val response = api.requestJson(path = "plantupia/spaces/$spaceId/room/$revisionQuery", bearerToken = token)) {
            is ApiResult.Failure -> response
            is ApiResult.Success -> parsePlantupiaResponse(response.value) { parseRoom(it, spaceId) }
        }
    }

    internal suspend fun saveRoom(spaceId: String, body: JSONObject): ApiResult<Int> = authorized { token ->
        when (val response = api.requestJson(path = "plantupia/spaces/$spaceId/room/", method = "POST", body = body, bearerToken = token)) {
            is ApiResult.Failure -> response
            is ApiResult.Success -> parsePlantupiaResponse(response.value) { it.getInt("revision") }
        }
    }

    internal suspend fun roomDaylight(
        spaceId: String,
        scenario: RoomDaylightScenario,
    ): ApiResult<List<RoomDaylightSample>> = authorized { token ->
        when (val response = api.requestJson(
            path = "plantupia/spaces/$spaceId/room/daylight/",
            method = "POST",
            body = scenario.body(),
            bearerToken = token,
        )) {
            is ApiResult.Failure -> response
            is ApiResult.Success -> parsePlantupiaResponse(response.value) { parseDaylight(it, scenario) }
        }
    }

    private fun calendarZoneQuery(): String =
        "&calendar_zone=" + java.net.URLEncoder.encode(java.time.ZoneId.systemDefault().id, "UTF-8")

    /** One bounded, read-only projection of private history and pending care in the visible grid. */
    internal suspend fun calendarPeriod(from: String, through: String): ApiResult<PlantupiaCalendarPeriod> =
        authorized { token ->
            when (val response = api.requestJson(
                path = "plantupia/care-calendar/history/?from=$from&to=$through" + calendarZoneQuery(),
                bearerToken = token,
            )) {
                is ApiResult.Failure -> response
                is ApiResult.Success -> parsePlantupiaResponse(response.value) { body ->
                    plantupiaCalendarPeriod(body)
                }
            }
        }

    suspend fun historyPage(plantId: String, offset: Int = 0, pendingOnly: Boolean = false,
                            observedOn: java.time.LocalDate? = null, previousPhotoFor: java.util.UUID? = null): ApiResult<PlantupiaHistoryPage> =
        authorized { token ->
            val pageOffset = offset.coerceAtLeast(0)
            when (val response = api.requestJson(
                path = "plantupia/plants/$plantId/events/?offset=$pageOffset" + calendarZoneQuery() +
                    (if (pendingOnly) "&pending_followups=1" else "") +
                    (observedOn?.let { "&observed_on=$it" } ?: "") +
                    (previousPhotoFor?.let { "&previous_photo_for=$it" } ?: ""),
                bearerToken = token,
            )) {
                is ApiResult.Failure -> response
                is ApiResult.Success -> parsePlantupiaResponse(response.value) { body ->
                    if (observedOn != null) require(body.optString("observed_on") == observedOn.toString())
                    if (previousPhotoFor != null) require(body.optString("previous_photo_for") == previousPhotoFor.toString())
                    val events = plantupiaRows(body).map { raw ->
                        PlantupiaCareEvent(
                            id = requiredPlantupiaId(raw),
                            kind = requiredPlantupiaString(raw, "kind"),
                            note = raw.optString("note"),
                            evidence = raw.optString("evidence_type"),
                            observedAt = requiredPlantupiaString(raw, "observed_at"),
                            photoUrl = api.resolveMediaUrl(raw.optString("photo")),
                            followUpOn = raw.optString("follow_up_on").takeUnless { it == "null" }.orEmpty(),
                            followUpCompletedAt = raw.optString("follow_up_completed_at").takeUnless { it == "null" }.orEmpty(),
                            captureFlags = raw.optJSONObject("capture_quality")?.optJSONArray("capture_flags")?.let { flags ->
                                List(flags.length()) { flags.optString(it) }
                            }.orEmpty(),
                            followUpFor = raw.optString("follow_up_for").takeUnless { it == "null" }.orEmpty(),
                        )
                    }
                    val next = plantupiaNextOffset(body, pageOffset)
                    require(events.isNotEmpty() || next == null)
                    PlantupiaHistoryPage(events, next)
                }
            }
        }


    /** Postpone a human-chosen review; the server records the change in private history. */
    suspend fun moveCheckIn(plantId: String, eventId: String, newDate: String): ApiResult<Unit> =
        authorized { token ->
            when (val response = api.requestJson(
                path = "plantupia/plants/$plantId/events/$eventId/follow-up/",
                method = "PATCH",
                body = JSONObject().put("follow_up_on", newDate),
                bearerToken = token,
            )) {
                is ApiResult.Success -> parsePlantupiaResponse(response.value) {
                    requiredPlantupiaId(it, eventId)
                    require(it.opt("follow_up_on") == newDate && it.opt("pending") == true)
                    Unit
                }
                is ApiResult.Failure -> response
            }
        }

    suspend fun recordWithPhoto(
        plantId: String, kind: String, note: String, photoUri: Uri,
        followUpOn: String? = null, followUpFor: String? = null, reminder: Boolean = false,
    ): ApiResult<String> = prepareSave(plantId, "event", eventFields(kind, note, followUpOn, followUpFor), photoUri, reminder)

    suspend fun nickname(plantId: String, value: String): ApiResult<Unit> =
        authorized { token ->
            when (val result = api.requestJson(
                path = "plantupia/plants/$plantId/nickname/",
                method = "PUT",
                body = JSONObject().put("nickname", value.trim()),
                bearerToken = token,
            )) {
                is ApiResult.Success -> parsePlantupiaResponse(result.value) {
                    requiredPlantupiaId(it, plantId)
                    requiredPlantupiaString(it, "my_name")
                    Unit
                }
                is ApiResult.Failure -> result
            }
        }

    suspend fun record(
        plantId: String, kind: String, note: String, followUpOn: String? = null,
        followUpFor: String? = null, reminder: Boolean = false,
    ): ApiResult<String> = prepareSave(plantId, "event", eventFields(kind, note, followUpOn, followUpFor), null, reminder)

    private fun eventFields(kind: String, note: String, followUpOn: String?, followUpFor: String?) =
        mapOf("kind" to kind, "note" to note.trim(), "evidence_type" to "observed") +
            listOfNotNull(followUpOn?.let { "follow_up_on" to it }, followUpFor?.let { "follow_up_for" to it }).toMap()

    private suspend fun prepareSave(
        plantId: String, operation: String, fields: Map<String, String>, photoUri: Uri?, reminder: Boolean = false,
    ): ApiResult<String> {
        if (!isCurrentSession()) return changedSession()
        val prepared = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = photoUri?.let { uri ->
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                            check(out.size() <= 10 * 1024 * 1024) { "Choose a photo smaller than 10 MB." }
                        }
                        out.toByteArray().also { check(it.isNotEmpty()) { "Choose a non-empty photo." } }
                    } ?: error("Couldn't read the selected photo.")
                }
                val mime = photoUri?.let { uri ->
                    appContext.contentResolver.getType(uri) ?: if (uri.scheme == "file") {
                        when (java.io.File(uri.path.orEmpty()).extension) { "png" -> "image/png"; "jpg" -> "image/jpeg"; "webp" -> "image/webp"; else -> null }
                    } else null
                }
                if (photoUri != null) check(mime in setOf("image/jpeg", "image/png", "image/webp")) { "Use a JPEG, PNG or WebP photo." }
                val slot = if (operation == "question") "question" else fields["follow_up_for"]?.let { "outcome-$it" } ?: "event"
                submissions.prepare(submissionAccount, plantId, slot, fields, bytes, mime, reminder)
            }
        }
        if (!isCurrentSession()) return changedSession()
        val submission = prepared.getOrElse { return ApiResult.Failure(it.message ?: "Couldn't preserve this save. Please retry.") }
        return retrySubmission(submission, publicConsentConfirmed = operation == "question")
    }

    internal suspend fun pendingSubmissions(plantId: String): ApiResult<List<PlantupiaSubmission>> {
        if (!isCurrentSession()) return changedSession()
        val result = withContext(Dispatchers.IO) {
            runCatching { submissions.pending(submissionAccount, plantId) }
        }
        if (!isCurrentSession()) return changedSession()
        return result.fold({ ApiResult.Success(it) }, { ApiResult.Failure("An unconfirmed save couldn't be read. Its identity was preserved; please retry.") })
    }

    internal suspend fun confirmSubmission(plantId: String, slot: String, resultId: String) = withContext(Dispatchers.IO) {
        if (isCurrentSession()) runCatching { submissions.confirm(submissionAccount, plantId, slot, resultId) }.getOrDefault(false)
    }

    internal suspend fun retrySubmission(submission: PlantupiaSubmission, publicConsentConfirmed: Boolean = false): ApiResult<String> {
        if (submission.operation == "question" && !publicConsentConfirmed) return ApiResult.Failure("Review the saved question and confirm public sharing again.")
        if (!isCurrentSession() || submission.account != submissionAccount) return changedSession()
        val stored = withContext(Dispatchers.IO) { runCatching { submissions.load(submissionAccount, submission.plant, submission.slot) } }
            .getOrElse { return ApiResult.Failure("The original saved submission couldn't be read. Its identity was preserved.") }
        if (!isCurrentSession() || stored?.copy(acknowledgedResult = null) != submission.copy(acknowledgedResult = null)) return changedSession()
        val fields = submission.fields + ("client_submission_id" to submission.id)
        val result = authorized { token ->
            val path = "plantupia/plants/${submission.plant}/${submission.operation}-submissions/"
            val response = if (submission.photo == null) api.requestJson(path, "POST", JSONObject(fields), token)
                else api.requestMultipart(path, "POST", fields,
                    if (submission.operation == "event") "photo" else "image",
                    UploadFile(fileName = submission.photo.name, mimeType = requireNotNull(submission.mime), sourceFile = submission.photo), token)
            when (response) {
                is ApiResult.Failure -> response
                is ApiResult.Success -> parsePlantupiaResponse(response.value) {
                    require(requiredPlantupiaString(it, "client_submission_id") == submission.id)
                    val id = requiredPlantupiaId(it)
                    if (submission.operation == "question") requiredPlantupiaLong(it, "post_id").toString() else id
                }
            }
        }
        val retained = withContext(Dispatchers.IO) { runCatching {
            when (result) {
                is ApiResult.Success -> submissions.acknowledge(submission, result.value)
                is ApiResult.Failure -> if (result.statusCode == 400 && result.errorCode == "submission_rejected" && result.requestId == submission.id) submissions.reject(submission)
            }
        } }
        if (retained.isFailure) return ApiResult.Failure("The save couldn't be confirmed locally. Retry the original saved submission.")
        return if (isCurrentSession()) result else changedSession()
    }

    suspend fun circle(cursor: String? = null, openOnly: Boolean = false): ApiResult<PlantupiaCirclePage> =
        authorized { token ->
            val safeCursor = cursor?.toLongOrNull()?.takeIf { it > 0L }?.toString()
            val params = listOfNotNull(safeCursor?.let { "cursor=$it" }, "open=1".takeIf { openOnly })
            val suffix = if (params.isEmpty()) "" else params.joinToString("&", prefix = "?")
            when (val response = api.requestJson(
                path = "plantupia/circle/$suffix", bearerToken = token,
            )) {
                is ApiResult.Failure -> response
                is ApiResult.Success -> parsePlantupiaResponse(response.value) { body ->
                    val questions = plantupiaRows(body).map(::parseQuestion)
                    val next = plantupiaNextCursor(body)
                    require(questions.isNotEmpty() || next == null)
                    PlantupiaCirclePage(questions, next)
                }
            }
        }

    suspend fun plantQuestions(plantId: String): ApiResult<List<PlantupiaQuestion>> =
        authorized { token -> parseQuestionList("plantupia/plants/$plantId/questions/", token) }

    private suspend fun parseQuestionList(path: String, token: String): ApiResult<List<PlantupiaQuestion>> =
        parseList(path, token, ::parseQuestion)

    private fun parseQuestion(raw: JSONObject): PlantupiaQuestion {
        val post = raw.getJSONObject("post")
        val author = post.getJSONObject("author")
        val authorId = requiredPlantupiaLong(author, "id")
        return PlantupiaQuestion(
            id = raw.optString("id"),
            postId = requiredPlantupiaLong(post, "id"),
            topic = requiredPlantupiaString(raw, "topic"),
            caption = post.optString("caption"),
            imageUrl = api.resolveMediaUrl(
                post.optString("thumbnail_url").ifBlank { post.optString("image_url") }
            ),
            authorName = author.optString("name").ifBlank { author.optString("username") },
            authorId = authorId,
            authorAvatarUrl = api.resolveMediaUrl(author.optString("avatar_url")),
            authorAvatarVariant = author.optInt("plantupia_avatar_variant", -1).takeIf { it in -1..7 } ?: -1,
            authorDeleted = author.optString("username") == "deleted",
            authorUsername = author.optString("username"),
            comments = post.optInt("comments_count"),
            resolved = raw.optBoolean("resolved"),
            isMine = post.optBoolean("is_mine"),
        )
    }

    suspend fun askWithPhoto(plantId: String, publicTopic: String, question: String, imageUri: Uri): ApiResult<Long> =
        when (val result = prepareSave(plantId, "question", mapOf(
            "public_topic" to publicTopic.trim(), "caption" to question.trim(),
            "public_share_consent" to "true", "media_type" to "image",
        ), imageUri)) {
            is ApiResult.Success -> ApiResult.Success(result.value.toLong())
            is ApiResult.Failure -> result
        }

    suspend fun resolveQuestion(plantId: String, discussionId: String, outcome: String): ApiResult<Unit> =
        authorized { token ->
            when (val result = api.requestJson(
                path = "plantupia/plants/$plantId/questions/$discussionId/resolve/",
                method = "POST",
                body = JSONObject().put("note", outcome.trim()),
                bearerToken = token,
            )) {
                is ApiResult.Success -> parsePlantupiaResponse(result.value) {
                    requiredPlantupiaId(it, discussionId)
                    requiredPlantupiaString(it, "event_id")
                    require(it.opt("resolved") == true)
                    Unit
                }
                is ApiResult.Failure -> result
            }
        }

    private suspend fun <T> parseList(
        path: String,
        bearer: String,
        parseItem: (JSONObject) -> T,
    ): ApiResult<List<T>> =
        when (val result = api.requestJson(path = path, bearerToken = bearer)) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> parsePlantupiaList(result.value, parseItem)
        }

    private fun changedSession() = ApiResult.Failure("Your account changed. Reopen your Plantupia space.", 409)

    /** Additive native QA contracts use the same authenticated API and account guards. */
    internal suspend fun buildPhotoScene(path: String, views: List<Uri>): ApiResult<JSONObject> = authorized { token ->
        if (views.size !in 5..8) return@authorized ApiResult.Failure("Choose 5 to 8 overlapping views.")
        val files = mutableMapOf<String, UploadFile>()
        var total = 0
        for ((index, uri) in views.withIndex()) {
            when (val result = loadPrivatePhoto(uri)) {
                is ApiResult.Failure -> return@authorized result
                is ApiResult.Success -> {
                    total += result.value.bytes?.size ?: 0
                    if (total > 24 * 1024 * 1024) return@authorized ApiResult.Failure("Choose smaller photos, up to 24 MB together.")
                    files["view_$index"] = result.value
                }
            }
        }
        api.requestMultipart(path = "plantupia/$path", method = "POST", fields = emptyMap(), files = files, bearerToken = token)
    }

    internal suspend fun removePhotoScene(path: String): ApiResult<JSONObject> = authorized { token ->
        api.requestJson(path = "plantupia/$path", method = "DELETE", bearerToken = token)
    }

    internal suspend fun demoGet(path: String): ApiResult<JSONObject> = authorized { token ->
        api.requestJson(path = "plantupia/$path", bearerToken = token)
    }

    internal suspend fun demoPost(path: String, body: JSONObject): ApiResult<JSONObject> = authorized { token ->
        api.requestJson(path = "plantupia/$path", method = "POST", body = body, bearerToken = token)
    }

    /**
     * Add an optional photograph to an already-saved, authorized observation.
     * The event ID is produced by completing a real source-approved check;
     * retrying this upload never repeats the check itself.
     */
    internal suspend fun attachInspectionPhoto(
        plantId: String,
        eventId: String,
        clientId: String,
        photoUri: Uri,
    ): ApiResult<JSONObject> = authorized { token ->
        val photo = when (val loaded = loadPrivatePhoto(photoUri)) {
            is ApiResult.Failure -> return@authorized loaded
            is ApiResult.Success -> loaded.value
        }
        val response = api.requestMultipart(
            path = "plantupia/plants/$plantId/events/$eventId/inspection-photo/",
            method = "POST",
            fields = mapOf("client_id" to clientId),
            fileField = "photo",
            file = photo,
            bearerToken = token,
        )
        when (response) {
            is ApiResult.Failure -> response
            is ApiResult.Success -> parsePlantupiaResponse(response.value) { body ->
                require(body.optString("event_id") == eventId && body.optBoolean("photo_attached")) {
                    "Inspection evidence was not acknowledged by the server."
                }
                body
            }
        }
    }

    internal suspend fun identifyPlantPhotos(whole: Uri, detail: Uri): ApiResult<JSONObject> = authorized { token ->
        val photos = mutableMapOf<String, UploadFile>()
        for ((field, uri) in mapOf("whole" to whole, "detail" to detail)) {
            when (val loaded = loadPrivatePhoto(uri)) {
                is ApiResult.Success -> photos[field] = loaded.value
                is ApiResult.Failure -> return@authorized loaded
            }
        }
        api.requestMultipart(path = "plantupia/library/identify/", method = "POST",
            fields = emptyMap(), files = photos, bearerToken = token)
    }

    internal suspend fun visitPhoto(plantId: String, eventId: String, photoId: Long): ApiResult<ByteArray> = authorized { token ->
        require(photoId > 0)
        when (val result = api.requestJson(path = "plantupia/plants/$plantId/events/$eventId/evidence/photos/$photoId/",
            bearerToken = token)) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> parsePlantupiaResponse(result.value) { body ->
                require(body.getLong("id") == photoId)
                val data = body.getString("jpeg")
                require(data.length in 1..1_400_000)
                android.util.Base64.decode(data, android.util.Base64.DEFAULT)
            }
        }
    }

    internal suspend fun addVisitPhoto(plantId: String, eventId: String, submission: String, part: String,
                                       uri: Uri): ApiResult<JSONObject> = authorized { token ->
        val file = when (val loaded = loadPrivatePhoto(uri)) {
            is ApiResult.Failure -> return@authorized loaded
            is ApiResult.Success -> loaded.value
        }
        when (val result = api.requestMultipart(
            path = "plantupia/plants/$plantId/events/$eventId/evidence/photos/", method = "POST",
            fields = mapOf("submission_id" to submission, "part" to part), fileField = "photo", file = file,
            bearerToken = token,
        )) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> parsePlantupiaResponse(result.value) { body ->
                require(body.getString("event_id") == eventId && body.getLong("id") > 0)
                body
            }
        }
    }

    internal suspend fun demoMutation(slot: String, path: String, body: JSONObject): ApiResult<JSONObject> {
        if (!isCurrentSession()) return changedSession()
        val intent = try { withContext(Dispatchers.IO) {
            PlantupiaDemoJournal.prepare(appContext, submissionAccount, NovaMessagingRepository.PRODUCTION_API_URL, slot, path, body)
        } } catch (error: Exception) { return ApiResult.Failure(error.message ?: "The QA action could not be prepared.") }
        return retryDemoMutation(intent)
    }

    internal suspend fun pendingDemoMutations(): List<JSONObject> = withContext(Dispatchers.IO) {
        if (isCurrentSession()) PlantupiaDemoJournal.pending(appContext, submissionAccount, NovaMessagingRepository.PRODUCTION_API_URL) else emptyList()
    }

    internal suspend fun retryDemoMutation(intent: JSONObject): ApiResult<JSONObject> {
        if (!isCurrentSession()) return changedSession()
        val payload = JSONObject(intent.getString("body")).put("client_id", intent.getString("client_id"))
        val result = demoPost(intent.getString("path"), payload)
        if (isCurrentSession() && (result is ApiResult.Success ||
                result is ApiResult.Failure && result.statusCode in listOf(400, 402, 403, 404, 409))) {
            withContext(Dispatchers.IO) { PlantupiaDemoJournal.clear(appContext, submissionAccount, NovaMessagingRepository.PRODUCTION_API_URL, intent) }
        }
        return result
    }

    private suspend fun <T> authorized(block: suspend (String) -> ApiResult<T>): ApiResult<T> {
        if (!isCurrentSession()) return changedSession()
        val session = sessionStore.load() ?: return changedSession()
        return sessionStore.authenticatedRequest(
            stored = session,
            refresh = { api.refresh(session.refreshToken) },
            request = block,
        )
    }
}
