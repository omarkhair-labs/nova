package com.nova.app.feature.plants

import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.fillMaxSize
import coil3.compose.AsyncImage
import com.nova.app.BuildConfig
import com.nova.app.core.network.ApiResult
import com.nova.app.feature.plants.data.PlantupiaCareAction
import com.nova.app.feature.plants.data.buildPlantupiaCareNote
import com.nova.app.feature.plants.data.PlantupiaCareEvent
import com.nova.app.feature.plants.data.PlantupiaPlant
import com.nova.app.feature.plants.data.PlantupiaRepository
import com.nova.app.feature.plants.data.PlantupiaSpace
import com.nova.app.feature.plants.data.findSpacePlants
import com.nova.app.feature.plants.data.findArchivedPlants
import com.nova.app.feature.plants.data.resolveFocusedSpace
import com.nova.app.navigation.NovaRootNavigationSignal
import com.nova.app.navigation.NovaRootTab
import com.nova.app.feature.plants.data.isCurrentPlantDetailRequest
import com.nova.app.feature.plants.data.spacePlantCountSummary
import com.nova.app.feature.plants.data.spaceHeroMediaEyebrow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

private val deepGreen = Color(0xFF123B2E)
private val sage = Color(0xFF9FB79A)
private val forestText = Color(0xFF16302A)
private val muted = Color(0xFF4A5A50)
private val white = Color(0xFFFFFDF7)

enum class PlantupiaPrimarySection { TODAY, PLANTS }

/**
 * Actual Plantupia client-space experience inside the existing Nova Home.
 * Pulls signed-in customer data from the Oracle-hosted API. NO demo plants.
 * The social engine remains available beneath this content on the same screen.
 */
@Composable
fun PlantupiaClientSection(
    accountId: Long,
    onCommunityCreateClick: () -> Unit,
    onOpenLinkedPost: (Long, () -> Boolean) -> Unit,
    onOpenPlant: () -> Unit = {},
    section: PlantupiaPrimarySection = PlantupiaPrimarySection.TODAY,
    onClosePlant: () -> Unit = {},
    refreshVersion: Int = 0,
    returnToCalendar: Boolean = false,
) {
    key(accountId, section) {
        PlantupiaAccountClientSection(accountId, onCommunityCreateClick, onOpenLinkedPost, onOpenPlant, section, onClosePlant, refreshVersion, returnToCalendar)
    }
}

@Composable
private fun PlantupiaAccountClientSection(
    accountId: Long,
    onCommunityCreateClick: () -> Unit,
    onOpenLinkedPost: (Long, () -> Boolean) -> Unit,
    onOpenPlant: () -> Unit = {},
    section: PlantupiaPrimarySection,
    onClosePlant: () -> Unit,
    refreshVersion: Int,
    returnToCalendar: Boolean,
) {
    val context = LocalContext.current
    val repository = remember(context) { PlantupiaRepository(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val lifetime = remember(repository) { PlantupiaCallbackLifetime(repository::isCurrentSession) }
    DisposableEffect(lifetime) { onDispose { lifetime.dispose() } }
    var spaces by remember { mutableStateOf<List<PlantupiaSpace>>(emptyList()) }
    var plants by remember { mutableStateOf<List<PlantupiaPlant>>(emptyList()) }
    var currentPlantId by rememberSaveable { mutableStateOf<String?>(null) }
    var newlyAddedPlantId by remember { mutableStateOf<String?>(null) }
    // Invalidate slower in-flight history calls when a user opens another plant or goes Back.
    var detailRequestGeneration by remember { mutableIntStateOf(0) }
    var openDetailMode by remember { mutableStateOf<PlantupiaCreateMode?>(null) }
    var showNameEditor by remember { mutableStateOf(false) }
    var showSharedDetailsEditor by remember { mutableStateOf(false) }
    var sharedPlantLabel by remember { mutableStateOf("") }
    var sharedSpecies by remember { mutableStateOf("") }
    var sharedPlacement by remember { mutableStateOf("") }
    var showTaskEditor by rememberSaveable { mutableStateOf(false) }
    var taskError by remember { mutableStateOf<String?>(null) }
    var showCareEditor by rememberSaveable { mutableStateOf(false) }
    var creationAccessNotice by remember { mutableStateOf<String?>(null) }
    var showMovePlant by remember(currentPlantId) { mutableStateOf(false) }
    var moveError by remember(currentPlantId) { mutableStateOf<String?>(null) }
    var showPlantManagement by remember(currentPlantId) { mutableStateOf(false) }
    var showPlantSharing by remember(currentPlantId) { mutableStateOf(false) }
    var selectedHistoryDay by rememberSaveable(accountId) { mutableStateOf<String?>(null) }
    var showFullHistory by rememberSaveable(accountId) { mutableStateOf(false) }
    // One shared plant context; the chapter selects visible intent, not a new screen/database.
    var selectedDetailChapter by rememberSaveable { mutableStateOf(PlantupiaDetailChapter.OVERVIEW.name) }
    var showAssistant by remember { mutableStateOf(false) }
    var showTeam by remember { mutableStateOf(false) }
    var supportTicketId by remember { mutableStateOf<String?>(null) }
    var photoToView by remember { mutableStateOf<Pair<String, String>?>(null) }
    var focusedSpaceId by rememberSaveable { mutableStateOf<String?>(null) }
    var plantSearch by rememberSaveable { mutableStateOf("") }
    var collectionView by rememberSaveable(accountId) { mutableStateOf("Plants") }
    var showSpaceTools by rememberSaveable(focusedSpaceId) { mutableStateOf(false) }
    var photoLimit by rememberSaveable(accountId) { mutableIntStateOf(8) }
    var collectionFilter by rememberSaveable(accountId, focusedSpaceId) { mutableStateOf("all") }
    var preferGallery by rememberSaveable(accountId) { mutableStateOf(true) }
    var collectionSearchOpen by rememberSaveable(accountId, focusedSpaceId) { mutableStateOf(false) }
    var archiveSearch by rememberSaveable { mutableStateOf("") }
    var showArchived by rememberSaveable { mutableStateOf(false) }
    var visibleArchivedCount by remember { mutableStateOf(8) }
    var pendingArchiveAction by remember { mutableStateOf<Boolean?>(null) }
    var visiblePlantCount by remember { mutableStateOf(8) }
    var events by remember { mutableStateOf<List<PlantupiaCareEvent>>(emptyList()) }
    var historyFilter by remember(currentPlantId) { mutableStateOf(PlantupiaHistoryFilter.ALL) }
    var historyQuery by remember(currentPlantId, repository) { mutableStateOf("") }
    var pendingState by remember { mutableStateOf<PlantupiaPendingCheckInsState>(PlantupiaPendingCheckInsState.Loading) }
    val pendingFollowUps = (pendingState as? PlantupiaPendingCheckInsState.Loaded)?.events.orEmpty()
    val nextPendingOffset = (pendingState as? PlantupiaPendingCheckInsState.Loaded)?.nextOffset
    var pendingPageError by remember { mutableStateOf<String?>(null) }
    var pendingPageLoading by remember { mutableStateOf(false) }
    var followUpTarget by remember { mutableStateOf<PlantupiaCareEvent?>(null) }
    var followUpResult by remember { mutableStateOf("") }
    var movingCheckIn by remember { mutableStateOf<PlantupiaCareEvent?>(null) }
    var movedCheckInDate by remember { mutableStateOf<LocalDate?>(null) }
    var checkAgainInDays by remember { mutableStateOf<Int?>(null) }
    var customFollowUpDate by remember { mutableStateOf<LocalDate?>(null) }
    var reminderOptIn by remember { mutableStateOf(false) }
    var reminderRevision by remember { mutableStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var requestedExistingReminder by remember { mutableStateOf<PlantupiaCareEvent?>(null) }
    var reminderPermissionGeneration by remember { mutableStateOf<Int?>(null) }
    val selectedPlant = plants.firstOrNull { it.id == currentPlantId }
    val reminderPermissionPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val permissionGeneration = reminderPermissionGeneration
        reminderPermissionGeneration = null
        if (!lifetime.isCurrent() || permissionGeneration != detailRequestGeneration) return@rememberLauncherForActivityResult
        val existing = requestedExistingReminder
        requestedExistingReminder = null
        if (existing == null) {
            reminderOptIn = granted
        } else {
            val scheduled = granted && PlantupiaCareReminderScheduler.schedule(
                context, existing.id, existing.followUpOn, selectedPlant?.id.orEmpty(),
            )
            reminderRevision += 1
            error = if (scheduled) null else "The check-in reminder couldn't be enabled. Check notification permission and the review date."
        }
    }
    var nextHistoryOffset by remember { mutableStateOf<Int?>(null) }
    var olderEventsLoading by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var detailLoading by remember { mutableStateOf(false) }
    var historyRetryLoading by remember { mutableStateOf(false) }
    var historyLoadFailed by remember(currentPlantId) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var pendingPlantAfterDiscard by remember { mutableStateOf<PlantupiaPlantDestination?>(null) }
    var pendingTicketAfterDiscard by remember { mutableStateOf<String?>(null) }
    var plantName by remember { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var selectedCareAction by rememberSaveable { mutableStateOf<PlantupiaCareAction?>(null) }
    var selectedEntryMode by rememberSaveable { mutableStateOf(PlantupiaCareEntryMode.CARE.name) }
    var careDetailsExpanded by rememberSaveable { mutableStateOf(false) }
    var pendingPrivateSaves by remember { mutableStateOf<List<com.nova.app.feature.plants.data.PlantupiaSubmission>>(emptyList()) }
    var carePhotoUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var carePhotoRequestGeneration by remember { mutableStateOf<Int?>(null) }
    var captureRequestGeneration by remember { mutableStateOf<Int?>(null) }
    val carePhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && lifetime.isCurrent() && carePhotoRequestGeneration == detailRequestGeneration) carePhotoUri = uri
        carePhotoRequestGeneration = null
    }

    fun isCurrentRequest(plantId: String, generation: Int): Boolean =
        lifetime.isCurrent() && isCurrentPlantDetailRequest(
            plantId, generation, currentPlantId, detailRequestGeneration,
        )

    suspend fun refresh(acceptResult: () -> Boolean = { true }) {
        if (!lifetime.isCurrent() || !acceptResult()) return
        loading = true
        error = null
        val spaceResult = repository.spaces()
        if (!lifetime.isCurrent() || !acceptResult()) return
        val plantResult = repository.plants()
        if (!lifetime.isCurrent() || !acceptResult()) return
        if (spaceResult is ApiResult.Failure && spaceResult.statusCode == 404 ||
            plantResult is ApiResult.Failure && plantResult.statusCode == 404
        ) {
            spaces = emptyList()
            plants = emptyList()
            error = "The Plantupia service isn't available on this server. Your plant records will appear when the Plantupia backend is ready."
        } else {
            when (spaceResult) {
                is ApiResult.Failure -> { error = spaceResult.message }
                is ApiResult.Success -> spaces = spaceResult.value
            }
            when (plantResult) {
                is ApiResult.Failure -> { error = plantResult.message }
                is ApiResult.Success -> plants = plantResult.value
            }
        }
        loading = false
    }

    suspend fun loadPending(plantId: String, generation: Int) {
        if (!isCurrentRequest(plantId, generation)) return
        pendingPageError = null
        loadPlantupiaPendingCheckIns(
            isCurrent = { isCurrentRequest(plantId, generation) },
            request = { repository.historyPage(plantId, pendingOnly = true) },
            onState = { pendingState = it },
        )
    }

    suspend fun openPlant(plant: PlantupiaPlant, destination: PlantupiaPlantDestination? = null) {
        if (!lifetime.isCurrent()) return
        if (section == PlantupiaPrimarySection.TODAY) {
            PlantupiaPlantOpenSignal.open(accountId, plant.id)
            return
        }
        if (currentPlantId == plant.id && destination?.chapter != null && PlantupiaCreateIntent.pending == null) {
            openDetailMode = null
            selectedDetailChapter = destination.chapter.name
            selectedHistoryDay = destination.recordedDay?.toString()
            showFullHistory = destination.chapter == PlantupiaDetailChapter.HISTORY
            return
        }
        if (currentPlantId != null && (note.isNotBlank() || carePhotoUri != null || selectedCareAction != null)) {
            if (currentPlantId == plant.id && PlantupiaCreateIntent.pending == null) return
            pendingPlantAfterDiscard = destination ?: PlantupiaPlantDestination(accountId, plant.id)
            confirmDiscard = true
            return
        }
        if (PlantupiaCreateIntent.pending.needsPlantSelection() &&
            plant !in actionablePlantChoices(plants)
        ) {
            creationAccessNotice = "This plant is read-only. Choose a plant you can care for, or create your own."
            return
        }
        creationAccessNotice = null
        detailRequestGeneration += 1
        val requestGeneration = detailRequestGeneration
        openDetailMode = PlantupiaCreateIntent.pending.takeIf { plant.active }
        showNameEditor = false
        showSharedDetailsEditor = false
        sharedPlantLabel = plant.label
        sharedSpecies = plant.species
        sharedPlacement = plant.placement
        showCareEditor = openDetailMode == PlantupiaCreateMode.OBSERVATION
        showTaskEditor = openDetailMode == PlantupiaCreateMode.CARE_TASK
        taskError = null
        selectedHistoryDay = destination?.recordedDay?.toString()
        showFullHistory = destination?.chapter == PlantupiaDetailChapter.HISTORY
        selectedDetailChapter = (destination?.chapter ?: plantupiaOpeningChapter(
            observationIntent = openDetailMode == PlantupiaCreateMode.OBSERVATION || showTaskEditor,
        )).name
        PlantupiaCreateIntent.clear()
        currentPlantId = plant.id
        saving = false
        pendingArchiveAction = null
        // Never let another plant's private history flash while the new detail loads.
        events = emptyList()
        photoToView = null
        onOpenPlant()
        plantName = plant.name
        note = ""
        selectedCareAction = null
        selectedEntryMode = PlantupiaCareEntryMode.CARE.name
        careDetailsExpanded = false
        carePhotoUri = null
        carePhotoRequestGeneration = null
        captureRequestGeneration = null
        checkAgainInDays = null
        customFollowUpDate = null
        reminderOptIn = false
        requestedExistingReminder = null
        reminderPermissionGeneration = null
        followUpTarget = null
        followUpResult = ""
        movingCheckIn = null
        movedCheckInDate = null
        pendingState = PlantupiaPendingCheckInsState.Loading
        pendingPageError = null
        pendingPageLoading = false
        olderEventsLoading = false
        historyRetryLoading = false
        historyLoadFailed = false
        detailLoading = true
        error = null
        nextHistoryOffset = null
        val historyResponse = repository.historyPage(plant.id)
        if (!isCurrentRequest(plant.id, requestGeneration)) return
        when (val response = historyResponse) {
            is ApiResult.Success -> {
                events = response.value.events
                nextHistoryOffset = response.value.nextOffset
                historyLoadFailed = false
            }
            is ApiResult.Failure -> {
                events = emptyList()
                historyLoadFailed = true
                error = response.message
            }
        }
        detailLoading = false
        loadPending(plant.id, requestGeneration)
    }

    suspend fun reloadPlantRecords(plantId: String) {
        // Invalidate older history/pending/pagination, preserving note/photo/action/date.
        detailRequestGeneration += 1
        val generation = detailRequestGeneration
        val current = { isCurrentRequest(plantId, generation) }
        detailLoading = true
        pendingState = PlantupiaPendingCheckInsState.Loading
        pendingPageError = null
        pendingPageLoading = false
        olderEventsLoading = false
        historyRetryLoading = false
        reloadPlantupiaMutationRecords(
            isCurrent = current,
            refreshInventory = { refresh(current) },
            loadHistory = { repository.historyPage(plantId) },
            applyHistory = { history ->
                when (history) {
                    is ApiResult.Success -> {
                        events = history.value.events
                        nextHistoryOffset = history.value.nextOffset
                        historyLoadFailed = false
                    }
                    is ApiResult.Failure -> { historyLoadFailed = true; error = history.message }
                }
                detailLoading = false
            },
            loadPending = { loadPending(plantId, generation) },
            onFinished = { saving = false },
        )
    }

    fun saveMoment(plant: PlantupiaPlant, kind: String, details: String) {
        val generation = detailRequestGeneration
        val photo = carePhotoUri
        val followUpDate = selectedFollowUpDate(customFollowUpDate, checkAgainInDays, LocalDate.now())
        val optedInToReminder = reminderOptIn
        val current = { isCurrentRequest(plant.id, generation) }
        scope.launch {
            var reminderScheduled = true
            runPlantupiaMutation(
                isAccountCurrent = lifetime::isCurrent,
                isDetailCurrent = current,
                request = {
                    photo?.let { repository.recordWithPhoto(plant.id, kind, details, it, followUpOn = followUpDate, reminder = optedInToReminder) }
                        ?: repository.record(plant.id, kind, details, followUpOn = followUpDate, reminder = optedInToReminder)
                },
                onStarted = { saving = true },
                onCommitted = { eventId ->
                    if (optedInToReminder && followUpDate != null) {
                        reminderScheduled = PlantupiaCareReminderScheduler.scheduleOnce(context, eventId, followUpDate, plant.id)
                    }
                },
                onSuccess = { eventId ->
                    repository.confirmSubmission(plant.id, "event", eventId)
                    if (!current()) return@runPlantupiaMutation
                    note = ""; carePhotoUri = null; selectedCareAction = null; showCareEditor = false
                    selectedEntryMode = PlantupiaCareEntryMode.CARE.name
                    val reloadGeneration = detailRequestGeneration + 1
                    openPlant(plant)
                    if (isCurrentRequest(plant.id, reloadGeneration)) {
                        selectedDetailChapter = PlantupiaDetailChapter.HISTORY.name
                        showFullHistory = true
                    }
                    if (isCurrentRequest(plant.id, reloadGeneration) && !reminderScheduled) {
                        error = "Your entry was saved, but the reminder couldn't be scheduled. Check notification permissions."
                    }
                },
                onFailure = { error = it.message },
                onFinished = { saving = false },
            )
        }
    }

    fun closePlant() {
        detailRequestGeneration += 1
        newlyAddedPlantId = null
        showAssistant = false
        currentPlantId = null
        selectedDetailChapter = PlantupiaDetailChapter.OVERVIEW.name
        saving = false
        pendingArchiveAction = null
        requestedExistingReminder = null
        reminderPermissionGeneration = null
        carePhotoRequestGeneration = null
        openDetailMode = null
        showTaskEditor = false
        photoToView = null
        events = emptyList()
        pendingState = PlantupiaPendingCheckInsState.Loading
        pendingPageError = null
        nextHistoryOffset = null
        pendingPageLoading = false
        olderEventsLoading = false
        historyRetryLoading = false
        historyLoadFailed = false
        detailLoading = false
        error = null
        scope.launch { refresh() }
        onClosePlant()
    }

    fun requestClosePlant() {
        if (note.isNotBlank() || carePhotoUri != null || selectedCareAction != null) confirmDiscard = true
        else closePlant()
    }

    if (confirmDiscard) AlertDialog(onDismissRequest = { confirmDiscard = false; pendingPlantAfterDiscard = null; pendingTicketAfterDiscard = null; PlantupiaCreateIntent.clear() },
        title = { Text(if (pendingPlantAfterDiscard == null) "Leave this draft?" else "Open another plant?") },
        text = { Text("Your unsaved care text or photo will be discarded. Saved records and pending retries stay intact.") },
        confirmButton = { TextButton(onClick = {
            val next = pendingPlantAfterDiscard
            val ticket = pendingTicketAfterDiscard
            confirmDiscard = false; pendingPlantAfterDiscard = null; pendingTicketAfterDiscard = null; note = ""; carePhotoUri = null; selectedCareAction = null; showCareEditor = false
            if (next == null) closePlant() else scope.launch {
                plants.firstOrNull { it.id == next.plantId }?.let { openPlant(it, next) }
                if (ticket != null && lifetime.isCurrent() && currentPlantId == next.plantId) { supportTicketId = ticket; showTeam = true }
            }
        }) { Text("Discard draft") } },
        dismissButton = { TextButton(onClick = { confirmDiscard = false; pendingPlantAfterDiscard = null; pendingTicketAfterDiscard = null; PlantupiaCreateIntent.clear() }) { Text("Keep editing") } })

    BackHandler(enabled = selectedPlant != null) {
        if (!returnToCalendar && openDetailMode != PlantupiaCreateMode.QUESTION &&
            selectedDetailChapter != PlantupiaDetailChapter.OVERVIEW.name
        ) {
            // Chapter navigation is inside the same plant. A draft is preserved.
            selectedDetailChapter = PlantupiaDetailChapter.OVERVIEW.name
        } else {
            requestClosePlant()
        }
    }

    LaunchedEffect(currentPlantId, saving, detailRequestGeneration) {
        val plantId = currentPlantId
        pendingPrivateSaves = emptyList()
        if (plantId != null && !saving) {
            val generation = detailRequestGeneration
            when (val pending = repository.pendingSubmissions(plantId)) {
                is ApiResult.Success -> if (isCurrentRequest(plantId, generation)) pendingPrivateSaves = pending.value.filter { it.operation == "event" }
                is ApiResult.Failure -> if (isCurrentRequest(plantId, generation)) error = pending.message
            }
        }
    }
    val handoverTarget = PlantupiaHandoverNavigation.target
    LaunchedEffect(handoverTarget, refreshVersion) {
        refresh()
    }
    val supportPush = PlantupiaSupportPushSignal.target
    val plantOpen = PlantupiaPlantOpenSignal.target
    LaunchedEffect(plantOpen, loading) {
        val requested = plantOpen ?: return@LaunchedEffect
        if (section != PlantupiaPrimarySection.PLANTS || loading || error != null) return@LaunchedEffect
        PlantupiaPlantOpenSignal.consume()
        if (requested.accountId == accountId) {
            plants.firstOrNull { it.id == requested.plantId }?.let { plant ->
                scope.launch { openPlant(plant, requested) }
            }
        }
    }
    var restoredDetailId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(loading, currentPlantId) {
        val id = currentPlantId ?: return@LaunchedEffect
        if (!loading && !detailLoading && restoredDetailId != id && selectedPlant != null) {
            restoredDetailId = id
            scope.launch { reloadPlantRecords(id) }
        }
    }
    LaunchedEffect(supportPush, plants, loading) {
        val push = supportPush ?: return@LaunchedEffect
        if (section != PlantupiaPrimarySection.PLANTS || push.accountId != accountId || loading || error != null) return@LaunchedEffect
        val plant = plants.firstOrNull { it.id == push.plantId } ?: return@LaunchedEffect
        PlantupiaSupportPushSignal.consume()
        scope.launch {
            if (currentPlantId != plant.id) openPlant(plant)
            if (confirmDiscard) {
                pendingTicketAfterDiscard = push.ticketId
            } else if (lifetime.isCurrent() && currentPlantId == plant.id) {
                supportTicketId = push.ticketId
                showTeam = true
            }
        }
    }
    LaunchedEffect(PlantupiaCreateIntent.pending, currentPlantId, saving) {
        if (section != PlantupiaPrimarySection.PLANTS || currentPlantId == null || saving) return@LaunchedEffect
        when (PlantupiaCreateIntent.pending) {
            PlantupiaCreateMode.ADD_PLANT, PlantupiaCreateMode.ADD_SPACE -> requestClosePlant()
            PlantupiaCreateMode.OBSERVATION, PlantupiaCreateMode.CARE_TASK -> selectedPlant?.let { openPlant(it) }
            else -> Unit
        }
    }
    LaunchedEffect(PlantupiaCreateIntent.pending, plants, loading, currentPlantId) {
        if (section == PlantupiaPrimarySection.PLANTS && currentPlantId == null && !loading && error == null && PlantupiaCreateIntent.pending.needsPlantSelection()) {
            val available = actionablePlantChoices(plants)
            if (available.size == 1) scope.launch { openPlant(available.first()) }
        }
    }
    LaunchedEffect(spaces, loading, error, handoverTarget) {
        // Never reset a saved user choice during the initial empty/loading
        // frame or an unavailable API. Validate only against a successful,
        // authenticated server response.
        if (loading || error != null) return@LaunchedEffect
        if (handoverTarget?.first == accountId && spaces.any { it.id == handoverTarget.second }) {
            focusedSpaceId = handoverTarget.second
            plantSearch = ""
            PlantupiaHandoverNavigation.consume()
            return@LaunchedEffect
        }
        val allowed = resolveFocusedSpace(spaces, focusedSpaceId)
        if (focusedSpaceId != allowed?.id) {
            focusedSpaceId = allowed?.id
            plantSearch = ""
        }
    }
    LaunchedEffect(focusedSpaceId, plantSearch, collectionFilter) {
        // Reuse Nova's fast, progressive inventory; do not render 100+ units.
        visiblePlantCount = 8
        visibleArchivedCount = 8
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(PlantupiaColors.cream)
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        val firstArrival = !loading && error == null && spaces.isEmpty() && plants.isEmpty()
        if (selectedPlant == null) {
            if (section == PlantupiaPrimarySection.PLANTS) {
                // The schedule belongs to the My Plants heading, not a floating fourth
                // global-header action. A narrow/large-font device gets a labeled row.
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val horizontal = maxWidth >= 300.dp && LocalDensity.current.fontScale <= 1.15f
                    if (horizontal) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text("My plants", modifier = Modifier.weight(1f), style = PlantupiaText.pageHeading)
                            com.nova.app.ui.components.NovaIconButton(
                                asset = com.nova.app.ui.icons.NovaIconAsset.CareCalendar,
                                contentDescription = "Open care schedule",
                                onClick = { PlantupiaCareCalendarOpenSignal.open(accountId) },
                                size = 48.dp,
                                contentColor = PlantupiaColors.forest,
                            )

                        }
                    } else {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("My plants", style = PlantupiaText.pageHeading)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                com.nova.app.ui.components.NovaIconButton(
                                    asset = com.nova.app.ui.icons.NovaIconAsset.CareCalendar,
                                    contentDescription = "Open care schedule",
                                    onClick = { PlantupiaCareCalendarOpenSignal.open(accountId) },
                                    size = 48.dp,
                                    contentColor = PlantupiaColors.forest,
                                )
                                Text("Schedule", style = PlantupiaText.body, modifier = Modifier.weight(1f))
                            }

                        }
                    }
                }
            } else {
                // Never call unavailable/loading data an empty collection.
                if (!loading && error == null) {
                    val dueCount = scheduledPlantCheckIns(plants).count {
                        !LocalDate.parse(it.nextFollowUpOn).isAfter(LocalDate.now())
                    }
                    PlantupiaTodayMasthead(
                        activeCount = plants.count { it.active },
                        dueCount = dueCount,
                        onOpenCalendar = { PlantupiaCareCalendarOpenSignal.open(accountId, fromToday = true) },
                    )
                } else {
                    Text("Today", style = PlantupiaText.pageHeading)
                }
            }
            // The selected Space chip already carries its real count.
            // Avoid a second collection summary under Today's masthead.
            if (firstArrival) {
                PlantupiaFirstSpaceArrival(
                    onConnectDelivery = { PlantupiaHandoverNavigation.open() },
                    onAddPlant = {
                        PlantupiaCreateIntent.request(PlantupiaCreateMode.ADD_PLANT)
                        NovaRootNavigationSignal.request(NovaRootTab.Plants)
                    },
                )
            } else {
                // The selected Space chip already carries its real count.
                // Avoid a second collection summary under Today's masthead.
                if (!loading && (plants.none { it.active } || (section == PlantupiaPrimarySection.PLANTS && spaces.isEmpty()))) {
                    Text(
                        if (plants.any { it.active }) "${plants.count { it.active }} plants in your care"
                        else "Your plants start here.",
                        color = muted, fontSize = 13.sp,
                    )
                }
                if (section == PlantupiaPrimarySection.PLANTS || plants.none { it.active }) {
                    TextButton(onClick = { PlantupiaHandoverNavigation.open() }) {
                        Text(if (plants.any { it.active }) "Connect another delivery" else "Connect your plants", color = deepGreen)
                    }
                }
            }
            if (PlantupiaCreateIntent.pending.needsPlantSelection()) {
                PlantupiaPanel {
                    Text(
                        when (PlantupiaCreateIntent.pending) {
                            PlantupiaCreateMode.QUESTION -> "Choose a plant to ask the community about"
                            PlantupiaCreateMode.CARE_TASK -> "Choose a plant for this task"
                            else -> "Choose a plant to record care"
                        },
                        color = deepGreen, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                    )
                    Text(
                        "Private care records stay private. Public sharing requires your consent.",
                        color = muted, fontSize = 12.sp,
                    )
                    if (actionablePlantChoices(plants).isEmpty()) {
                        Text(
                            "None of your active plants allow care or questions yet. You can create your own private space and plant.",
                            color = muted, fontSize = 12.sp,
                        )
                        TextButton(onClick = {
                            creationAccessNotice = null
                            PlantupiaCreateIntent.request(PlantupiaCreateMode.ADD_PLANT)
                        }) {
                            Text("+ Add your own plant", color = deepGreen)
                        }
                    }
                    if (creationAccessNotice != null) {
                        Text(creationAccessNotice.orEmpty(), color = Color(0xFF9A4A31), fontSize = 12.sp)
                    }
                    // Show an immediate, bounded picker instead of making the
                    // user scroll past the space hero and old inventory to act.
                    PlantupiaIntentPlantPicker(
                        plants = plants,
                        onChoosePlant = { plant -> scope.launch { openPlant(plant) } },
                    )
                    TextButton(onClick = {
                        creationAccessNotice = null
                        PlantupiaCreateIntent.clear()
                    }) {
                        Text("Cancel", color = deepGreen)
                    }
                }
            }
            // Quiet Care: real persisted inspections and check-ins before optional help.
            if (!loading && error == null && section == PlantupiaPrimarySection.TODAY && !firstArrival) {
                // Actual company-approved inspections take priority over a
                // duplicated empty personal check-in message on the first fold.
                PlantupiaDemoHome(
                    repository, plants, refreshVersion = refreshVersion,
                    onOpenPlant = { plant -> scope.launch { openPlant(plant) } },
                )
                PlantupiaTodayPanel(
                    plants = plants,
                    onScheduleDay = { day -> PlantupiaCareCalendarOpenSignal.open(accountId, fromToday = true, day = day) },
                    onOpenPlant = { plant -> PlantupiaPlantOpenSignal.open(accountId, plant.id, PlantupiaDetailChapter.CARE) },
                )
                if (scheduledPlantCheckIns(plants).isEmpty()) {
                    todayCollectionFocus(plants)?.let { focusPlant ->
                        TodayCollectionPortrait(focusPlant) {
                            PlantupiaPlantOpenSignal.open(accountId, focusPlant.id, PlantupiaDetailChapter.OVERVIEW)
                        }
                    }
                }
                // Community is a contextual relationship, no longer a permanent bottom tab.
                // Nothing from My Plants is shared without the separate public composer.
                Surface(
                    onClick = { NovaRootNavigationSignal.request(NovaRootTab.Orbit) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    color = Color(0xFFE9EBDF),
                    shape = RoundedCornerShape(15.dp),
                    border = BorderStroke(1.dp, PlantupiaColors.border),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 15.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("THE CIRCLE", style = PlantupiaText.sectionLabel)
                            Text("Questions, people and shared experiences", style = PlantupiaText.supporting)
                        }
                        Text("Explore →", style = PlantupiaText.sectionLabel)
                    }
                }
            }
            if (section == PlantupiaPrimarySection.PLANTS) {
            if (!firstArrival && !loading && error == null) {
                PlantupiaCollectionNavigation(collectionView) { view ->
                    if (view == "Care") PlantupiaCareCalendarOpenSignal.open(accountId)
                    else collectionView = view
                }
            }
            if (collectionView == "Photos" && !loading && error == null) {
                val withPhoto = plants.filter { it.active && it.coverPhoto.isNotBlank() }
                if (withPhoto.isEmpty()) Text("Plant cover photos appear here after you add them.", style = PlantupiaText.body)
                withPhoto.take(photoLimit).forEach { plant ->
                    PlantupiaPlantInventoryCard(plant, "", { scope.launch { openPlant(plant) } }, portrait = true)
                }
                if (withPhoto.size > photoLimit) TextButton(onClick = { photoLimit += 8 }) { Text("Load more photos") }
            }
            // Pass 07: show the authentic place before AI and creation controls.
            // An empty or failed API must never display stock customer imagery.
            if (!loading && error == null && spaces.isNotEmpty() && collectionView != "Photos") {
                PlantupiaSpaceSwitcher(
                    spaces = spaces,
                    plants = plants,
                    focusedSpaceId = focusedSpaceId,
                    onSelectSpace = { id ->
                        focusedSpaceId = id
                        plantSearch = ""
                    },
                )
                if (collectionView == "Spaces") {
                val featured = resolveFocusedSpace(spaces, focusedSpaceId) ?: spaces.first()
                val focusedPlants = plants.filter { it.spaceId == featured.id && it.active }
                // Separate authentic plant media from the identity of its private place.
                val heroPlant = focusedPlants.firstOrNull { it.coverPhoto.isNotBlank() }
                val heroPhoto = heroPlant?.coverPhoto.orEmpty()
                var heroPhotoLoaded by remember(featured.id, heroPhoto) { mutableStateOf(false) }
                val photoHero = heroPhoto.isNotBlank() && heroPhotoLoaded
                Surface(color = PlantupiaColors.paper, shape = PlantupiaShapes.inset,
                    modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, PlantupiaColors.border)) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("YOUR PLACE",style = PlantupiaText.sectionLabel)
                        Text(featured.name, style = PlantupiaText.display.copy(fontSize = 30.sp,lineHeight = 36.sp),
                            modifier = Modifier.semantics { heading() })
                        if (featured.environment.isNotBlank()) {
                            Text(featured.environment.replaceFirstChar(Char::uppercase), style = PlantupiaText.supporting)
                        }
                        if (featured.location.isNotBlank()) Text(featured.location, style = PlantupiaText.body)
                        Text(if (focusedPlants.size == 1) "1 active plant" else "${focusedPlants.size} active plants",
                            style = PlantupiaText.supporting)
                        if (heroPhoto.isNotBlank()) {
                            PlantupiaEvidencePhoto(
                                photoUrl = heroPhoto, photoDescription = "Uploaded photo of " + heroPlant?.name.orEmpty(),
                                modifier = Modifier.fillMaxWidth().height(136.dp), cornerRadius = 6.dp,
                                onPhotoLoadChanged = { heroPhotoLoaded = it })
                            if (photoHero) Text(spaceHeroMediaEyebrow(true), style = PlantupiaText.supporting)
                        }
                    }
                }
                // Editing site context belongs with its actual chosen space,
                // not beneath unrelated AI/Create controls and the social feed.
                if (featured.livingSystemsEnabled) TextButton(onClick = { showSpaceTools = !showSpaceTools }) {
                    Text(if (showSpaceTools) "Hide room and light studies" else "Room and light studies")
                }
                if (featured.livingSystemsEnabled && showSpaceTools) {
                    PlantupiaRoomPlan(featured, plants.filter { it.spaceId == featured.id && it.active }, repository) { plant ->
                        scope.launch { openPlant(plant) }
                    }
                }
                PlantupiaSpaceDetailsEditor(
                    space = featured,
                    repository = repository,
                    onSaved = { scope.launch { refresh() } },
                )
                TextButton(onClick = { collectionView = "Plants" }) { Text("See plants in this space") }
                }
            }
            if (collectionView == "Plants") {
            if (loading) {
                Text("Loading your spaces…", color = muted, fontSize = 13.sp)
            } else {
                if (spaces.isNotEmpty()) {
                    // Collection controls below own the inventory heading.
                }
                val focused = resolveFocusedSpace(spaces, focusedSpaceId)
                if (focused != null) {
                    val sitePlants = plants.filter { it.spaceId == focused.id && it.active }
                    if (sitePlants.isEmpty()) {
                        PlantupiaPanel {
                            val hasArchived = plants.any { it.spaceId == focused.id && !it.active }
                            if (!hasArchived) {
                                // An archived plant is a real existing record, not
                                // the "first plant" state illustrated by this art.
                                PlantupiaEmptyPlantArt(modifier = Modifier.fillMaxWidth().height(92.dp))
                            }
                            Text(
                                if (hasArchived) "No active plants in this space" else "Your space is waiting for its first plant",
                                color = forestText, fontWeight = FontWeight.Medium,
                            )
                            Text(
                                if (hasArchived) "Archived records are available below. Restore a plant or add a new one." else "Add a plant with a photo and placement. Its history and check-ins will appear here.",
                                color = muted, fontSize = 13.sp, lineHeight = 19.sp,
                            )
                            if (focused.canAddPlant) {
                                TextButton(onClick = { PlantupiaCreateIntent.request(PlantupiaCreateMode.ADD_PLANT) }) {
                                    Text("Add your first plant →", color = deepGreen)
                                }
                            }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Plants · ${sitePlants.size}", style = PlantupiaText.editorialHeading,
                                modifier = Modifier.weight(1f).semantics { heading() })
                            TextButton(onClick = {
                                collectionSearchOpen = !collectionSearchOpen
                                if (!collectionSearchOpen) plantSearch = ""
                            }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(if (collectionSearchOpen) "Close search" else "Find plants", color = deepGreen)
                            }
                        }
                        if (collectionSearchOpen || plantSearch.isNotBlank() || sitePlants.size > 8) {
                            OutlinedTextField(
                                value = plantSearch,
                                onValueChange = { plantSearch = it.take(80) },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Search plants in " + focused.name) },
                                singleLine = true,
                            )
                        }
                        val today = LocalDate.now()
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            items(3) { index ->
                                val filter = listOf("all", "due", "no_photo")[index]
                                val label = listOf("All", "Check-ins due", "No portrait")[index]
                                val count = sitePlants.count { plantupiaCollectionIncludes(filter, it.nextFollowUpOn, it.coverPhoto, today) }
                                FilterChip(selected = collectionFilter == filter,
                                    onClick = { collectionFilter = filter; visiblePlantCount = 8 },
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = PlantupiaColors.paper,
                                        labelColor = PlantupiaColors.forest,
                                        selectedContainerColor = PlantupiaColors.forest,
                                        selectedLabelColor = PlantupiaColors.paper),
                                    label = { Text("$label · $count") })
                            }
                        }
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            if (maxWidth / LocalDensity.current.fontScale >= 280.dp) {
                                TextButton(onClick = { preferGallery = !preferGallery },
                                    modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text(if (preferGallery) "List view" else "Gallery view", color = deepGreen)
                                }
                            }
                        }
                        val matchingPlants = findSpacePlants(plants, focused.id, plantSearch).filter {
                            plantupiaCollectionIncludes(collectionFilter, it.nextFollowUpOn, it.coverPhoto, today)
                        }
                        if (matchingPlants.isEmpty()) {
                            Text("No plants match this view.", style = PlantupiaText.supporting)
                            TextButton(onClick = { collectionFilter = "all"; plantSearch = "" }) {
                                Text("Show all plants", color = deepGreen)
                            }
                        }
                        // A real collection gallery: two portraits at normal widths,
                        // a fully readable row sequence at narrow or large-text widths.
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val gallery = preferGallery && maxWidth / LocalDensity.current.fontScale >= 280.dp
                            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                if (gallery) {
                                    matchingPlants.take(visiblePlantCount).chunked(2).forEach { pair ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            pair.forEach { plant ->
                                                Box(Modifier.weight(1f)) {
                                                    PlantupiaPlantInventoryCard(
                                                        plant = plant,
                                                        eventLabel = eventLabel(plant.lastEventKind),
                                                        onClick = { scope.launch { openPlant(plant) } },
                                                        portrait = true,
                                                    )
                                                }
                                            }
                                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                                        }
                                    }
                                } else {
                                    matchingPlants.take(visiblePlantCount).forEach { plant ->
                                        PlantupiaPlantInventoryCard(
                                            plant = plant,
                                            eventLabel = eventLabel(plant.lastEventKind),
                                            onClick = { scope.launch { openPlant(plant) } },
                                        )
                                    }
                                }
                            }
                        }
                        if (matchingPlants.size > visiblePlantCount) {
                            TextButton(onClick = { visiblePlantCount += 8 }) {
                                Text("Load more plants · ${visiblePlantCount} of ${matchingPlants.size}", color = deepGreen)
                            }
                        }
                    }
                }
            }
            val archiveSpace = resolveFocusedSpace(spaces, focusedSpaceId)
            val archivedUnits = plants.filter { !it.active && it.spaceId == archiveSpace?.id }
            if (archivedUnits.isNotEmpty() && archiveSpace != null) {
                TextButton(onClick = {
                    showArchived = !showArchived
                    archiveSearch = ""
                    visibleArchivedCount = 8
                }) {
                    Text(
                        if (showArchived) "Hide archived plants ↑"
                        else "Archived plants · ${archivedUnits.size} ↓",
                        color = deepGreen,
                    )
                }
                if (showArchived) {
                    Text(
                        "Archived plants keep their private photos and history. They do not appear in active care.",
                        color = muted, fontSize = 12.sp,
                    )
                    if (archivedUnits.size > 8) {
                        OutlinedTextField(
                            value = archiveSearch,
                            onValueChange = { archiveSearch = it.take(80); visibleArchivedCount = 8 },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Search archived plants") },
                            singleLine = true,
                        )
                    }
                    val archivedMatches = findArchivedPlants(plants, archiveSpace.id, archiveSearch)
                    if (archivedMatches.isEmpty()) {
                        Text("No archived records match your search.", color = muted, fontSize = 12.sp)
                    }
                    archivedMatches.take(visibleArchivedCount).forEach { plant ->
                        PlantupiaPlantInventoryCard(
                            plant = plant,
                            eventLabel = "Archived record",
                            onClick = { scope.launch { openPlant(plant) } },
                        )
                    }
                    if (archivedMatches.size > visibleArchivedCount) {
                        TextButton(onClick = { visibleArchivedCount += 8 }) {
                            Text("Load more archived plants", color = deepGreen)
                        }
                    }
                }
            }
            }
            }
            // The real plant inventory should be the first thing an owner sees.
            // The existing creation editors stay mounted below the list, so
            // Create intents, drafts and their BringIntoViewRequester still work.
            if (section == PlantupiaPrimarySection.PLANTS) {
            PlantupiaSelfServiceForms(
                spaces = spaces,
                repository = repository,
                onCreated = { scope.launch { refresh() } },
                onRefreshSpaces = { scope.launch { refresh() } },
                onPlantCreated = { plantId, spaceId ->
                    // Completing onboarding opens the real new plant, rather
                    // than dropping a first-time owner back into a generic list.
                    if (!lifetime.isCurrent()) return@PlantupiaSelfServiceForms
                    val generation = detailRequestGeneration
                    val current = { lifetime.isCurrent() && generation == detailRequestGeneration && currentPlantId == null }
                    focusedSpaceId = spaceId
                    plantSearch = ""
                    scope.launch {
                        refresh(current)
                        if (current()) plants.firstOrNull { it.id == plantId }?.let {
                            newlyAddedPlantId = it.id
                            openPlant(it)
                        }
                    }
                },
                preferredSpaceId = focusedSpaceId,
                accountId = accountId,
                enabled = !loading && error == null,
                creationRequest = PlantupiaCreateIntent.pending,
                showEmptyStartCard = false,
                showInlineActions = false,
                onSpaceCreated = { spaceId ->
                    focusedSpaceId = spaceId
                    collectionView = "Spaces"
                },
                onRequestConsumed = { PlantupiaCreateIntent.clear() },
            )
            if (!firstArrival) OutlinedButton(
                onClick = { showAssistant = true },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(15.dp),
            ) {
                com.nova.app.ui.icons.NovaIcon(
                    asset = com.nova.app.ui.icons.NovaIconAsset.Info,
                    contentDescription = null,
                    modifier = Modifier.padding(end = 10.dp),
                    tint = deepGreen,
                )
                Text("Ask the Plantupia assistant", color = deepGreen)
            }
            }
            if (error != null) Text(error.orEmpty(), color = Color(0xFF9A4A31), fontSize = 12.sp)
            TextButton(onClick = { scope.launch { refresh() } }) {
                Text("↻ Refresh", color = muted, fontSize = 12.sp)
            }
        } else {
            val overviewAnchor = remember(selectedPlant.id) { BringIntoViewRequester() }
            val careComposerAnchor = remember(selectedPlant.id) { BringIntoViewRequester() }
            val checkInAnchor = remember(selectedPlant.id) { BringIntoViewRequester() }
            var detailJump by remember(selectedPlant.id) { mutableStateOf<String?>(null) }
            // Connected inventory from a handover often has no personal photo.
            // The user can add an actual specimen portrait right here, without
            // creating a duplicate plant or publishing a public Nova post.
            var portraitRequest by remember(selectedPlant.id, repository) { mutableStateOf<Int?>(null) }
            var portraitStudio by remember(selectedPlant.id, repository) { mutableStateOf(false) }
            fun savePortrait(uri: Uri, generation: Int): Boolean {
                val plantId = selectedPlant.id
                if (!selectedPlant.active || !selectedPlant.canRecord || saving || !isCurrentRequest(plantId, generation))
                    return false
                scope.launch {
                    try {
                        runPlantupiaMutation(
                            isAccountCurrent = lifetime::isCurrent,
                            isDetailCurrent = { isCurrentRequest(plantId, generation) },
                            request = { repository.updatePlantCoverPhoto(plantId, uri) },
                            onStarted = { saving = true },
                            onSuccess = { error = null; reloadPlantRecords(plantId) },
                            onFailure = { error = it.message },
                            onFinished = { saving = false },
                        )
                    } finally {
                        ownedCaptureFile(context.cacheDir, uri)?.delete()
                    }
                }
                return true
            }
            val coverPhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                val generation = portraitRequest
                portraitRequest = null
                if (uri != null && generation != null) savePortrait(uri, generation)
            }
            fun selectPortrait() {
                portraitRequest = detailRequestGeneration
                if (spaces.any { it.id == selectedPlant.spaceId && it.livingSystemsEnabled }) portraitStudio = true
                else coverPhotoPicker.launch("image/*")
            }
            if (portraitStudio && portraitRequest == detailRequestGeneration) {
                val generation = detailRequestGeneration
                PlantupiaCaptureStudio(plantName = selectedPlant.name, saveAsPortrait = true,
                    onClose = { portraitStudio = false; portraitRequest = null },
                    onCapture = { photo ->
                        savePortrait(photo, generation).also { accepted ->
                            if (accepted) { portraitStudio = false; portraitRequest = null }
                        }
                    })
            }
            val activeChapter = runCatching {
                PlantupiaDetailChapter.valueOf(selectedDetailChapter)
            }.getOrDefault(PlantupiaDetailChapter.OVERVIEW)
            fun openCareComposer() {
                selectedDetailChapter = PlantupiaDetailChapter.CARE.name
                showCareEditor = true
                detailJump = "care"
            }
            fun openWholeHistory() {
                selectedHistoryDay = null
                historyFilter = PlantupiaHistoryFilter.ALL
                historyQuery = ""
                showFullHistory = true
                selectedDetailChapter = PlantupiaDetailChapter.HISTORY.name
                detailJump = "history"
            }
            LaunchedEffect(activeChapter, detailJump) {
                val anchor = when {
                    detailJump == "care" && activeChapter == PlantupiaDetailChapter.CARE -> careComposerAnchor
                    detailJump == "check" && activeChapter == PlantupiaDetailChapter.CARE -> checkInAnchor
                    detailJump == "history" && activeChapter == PlantupiaDetailChapter.HISTORY -> overviewAnchor
                    else -> null
                }
                if (anchor != null) {
                    androidx.compose.runtime.withFrameNanos { }
                    anchor.bringIntoView()
                    detailJump = null
                }
            }
            TextButton(onClick = {
                detailJump = null
                if (!returnToCalendar && openDetailMode != PlantupiaCreateMode.QUESTION &&
                    activeChapter != PlantupiaDetailChapter.OVERVIEW
                ) {
                    selectedDetailChapter = PlantupiaDetailChapter.OVERVIEW.name
                    scope.launch {
                        androidx.compose.runtime.withFrameNanos { }
                        overviewAnchor.bringIntoView()
                    }
                } else {
                    requestClosePlant()
                }
            }) {
                Text(
                    if (returnToCalendar) "← Back to calendar"
                    else if (openDetailMode != PlantupiaCreateMode.QUESTION &&
                        activeChapter != PlantupiaDetailChapter.OVERVIEW
                    ) "← Back to plant" else "← Back to space",
                    color = deepGreen,
                )
            }
            Box(modifier = Modifier.bringIntoViewRequester(overviewAnchor)) {
                if (openDetailMode != PlantupiaCreateMode.QUESTION) {
                    PlantupiaDetailChapters(
                        selected = activeChapter,
                        onSelect = { target ->
                            detailJump = null
                            selectedDetailChapter = plantupiaNextChapter(activeChapter, target).name
                            if (target == PlantupiaDetailChapter.HISTORY) showFullHistory = true
                            scope.launch {
                                androidx.compose.runtime.withFrameNanos { }
                                overviewAnchor.bringIntoView()
                            }
                        },
                    )
                }
            }
            if (activeChapter == PlantupiaDetailChapter.OVERVIEW ||
                openDetailMode == PlantupiaCreateMode.QUESTION
            ) {
            if (openDetailMode == PlantupiaCreateMode.QUESTION) BrandEyebrow("ASK THE CIRCLE")
            if (openDetailMode == PlantupiaCreateMode.QUESTION) {
                Text(
                    "Choose what to share. Your care records and place stay private.",
                    color = muted, fontSize = 12.sp,
                )
            }
            // Genuine specimen identity and photo lead the care experience.
            val meta = listOf(selectedPlant.placement, selectedPlant.species).filter(String::isNotBlank).joinToString(" · ")
            PlantupiaSignatureIdentity(
                name = selectedPlant.name, context = meta, identity = selectedPlant.identityState,
                qa = BuildConfig.BUILD_TYPE == "qa",
            )
            if (openDetailMode != PlantupiaCreateMode.QUESTION) {
                if (selectedPlant.canRecord) {
                    Button(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = deepGreen),
                        onClick = { openCareComposer() },
                    ) { Text("Record care", color = white) }
                } else {
                    Text("View-only plant · you can read the guide and history.",
                        style = PlantupiaText.supporting)
                }
            }
            if (selectedPlant.coverPhoto.isNotBlank()) {
                PlantupiaEvidencePhoto(
                    photoUrl = selectedPlant.coverPhoto,
                    photoDescription = "Uploaded photograph of " + selectedPlant.name,
                    modifier = Modifier.fillMaxWidth().height(244.dp),
                    cornerRadius = 18.dp,
                    onOpenPhoto = { photoToView = selectedPlant.coverPhoto to selectedPlant.name },
                )
                if (selectedPlant.active && selectedPlant.canRecord) {
                    TextButton(
                        onClick = { selectPortrait() },
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text("Change this plant's photo", color = deepGreen)
                    }
                }
            } else {
                // Never turn a decorative blank photo state into a dead action.
                // Real connected plants can have their first photo added later.
                if (selectedPlant.active && selectedPlant.canRecord) {
                    OutlinedButton(
                        onClick = { selectPortrait() },
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 88.dp),
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = PlantupiaColors.softSage,
                        ),
                    ) {
                        PlantupiaMissingPhotoMark(modifier = Modifier.size(52.dp))
                        Column(
                            modifier = Modifier.weight(1f).padding(start = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("Add your first plant photo", color = deepGreen)
                            Text(
                                "Private photo",
                                style = PlantupiaText.supporting,
                            )
                        }
                        Text("↗", color = deepGreen)
                    }
                } else {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = PlantupiaColors.softSage,
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(15.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PlantupiaMissingPhotoMark(modifier = Modifier.size(52.dp))
                            Text(
                                if (!selectedPlant.active)
                                    "Archived plant · restore before adding a photograph"
                                else "No plant photo yet · view-only access",
                                style = PlantupiaText.supporting,
                            )
                        }
                    }
                }
            }
            if (saving) {
                Text(
                    "Saving your plant update…",
                    style = PlantupiaText.supporting,
                )
            }
            if (selectedPlant.id == newlyAddedPlantId) {
                PlantupiaArrivalCard(
                    plantName = selectedPlant.name,
                    onOpenCare = {
                        selectedDetailChapter = PlantupiaDetailChapter.CARE.name
                        showCareEditor = selectedPlant.canRecord
                        newlyAddedPlantId = null
                    },
                    onDismiss = { newlyAddedPlantId = null },
                )
            }
            if (!selectedPlant.active) {
                Text("Archived · history is read-only", color = muted, fontSize = 12.sp)
            }
            if (openDetailMode != PlantupiaCreateMode.QUESTION) {
                val latest = if (!detailLoading && !historyRetryLoading && !historyLoadFailed) {
                    groupPlantupiaHistory(events).firstOrNull()
                } else null
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Living record", style = PlantupiaText.itemTitle,
                        modifier = Modifier.semantics { heading() })
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = PlantupiaShapes.inset,
                        color = PlantupiaColors.softSage,
                    ) {
                        Column {
                            if (selectedPlant.nextFollowUpOn.isNotBlank()) {
                                PlantupiaLifeRecordRow(
                                    label = "Next check",
                                    title = selectedPlant.nextFollowUpOn,
                                    action = "Care →",
                                    onClick = {
                                        detailJump = "check"
                                        selectedDetailChapter = PlantupiaDetailChapter.CARE.name
                                    },
                                )
                                HorizontalDivider(color = sage.copy(alpha = .45f))
                            }
                            PlantupiaLifeRecordRow(
                                label = "LATEST RECORDED MOMENT",
                                title = when {
                                    detailLoading || historyRetryLoading -> "Loading history…"
                                    historyLoadFailed -> "History couldn't be loaded"
                                    latest != null -> eventLabel(latest.event.kind)
                                    else -> "No field notes yet"
                                },
                                detail = latest?.let {
                                    it.outcomes.lastOrNull()?.observedAt?.take(10)
                                        ?: it.event.observedAt.take(10)
                                },
                                action = "History →",
                                onClick = { openWholeHistory() },
                            )
                        }
                    }
                }
            }
            } else {
                // Only a compact identity strip when reading or inspecting.
                BrandEyebrow("MY PLANT / " + activeChapter.title.uppercase())
                Text(selectedPlant.name, fontFamily = FontFamily.Serif, fontSize = 23.sp, color = deepGreen)
                Text(
                    listOf(selectedPlant.placement, selectedPlant.species)
                        .filter(String::isNotBlank).joinToString(" · ")
                        .ifBlank { "Your individual plant" },
                    style = PlantupiaText.supporting,
                )
                Text(
                    signatureIdentityLabel(selectedPlant.identityState, qa = BuildConfig.BUILD_TYPE == "qa"),
                    style = PlantupiaText.supporting,
                )
            }

            pendingPrivateSaves.filter { it.plant == selectedPlant.id }.forEach { pending ->
                PlantupiaPanel {
                    Text("An earlier entry is awaiting confirmation. Retry its original text and photo; it won't create a second record.", color = forestText, fontSize = 13.sp)
                    Text(pending.fields["note"].orEmpty(), color = muted, fontSize = 12.sp)
                    Button(enabled = !saving && selectedPlant.canRecord, onClick = {
                        val generation = detailRequestGeneration
                        scope.launch {
                            runPlantupiaMutation(
                                isAccountCurrent = lifetime::isCurrent,
                                isDetailCurrent = { isCurrentRequest(selectedPlant.id, generation) },
                                request = { repository.retrySubmission(pending) },
                                onStarted = { saving = true },
                                onCommitted = { eventId ->
                                    pending.fields["follow_up_for"]?.let { PlantupiaCareReminderScheduler.cancel(context, it) }
                                    val date = pending.fields["follow_up_on"]
                                    if (pending.reminder && date != null) PlantupiaCareReminderScheduler.scheduleOnce(context, eventId, date, selectedPlant.id)
                                },
                                onSuccess = { eventId ->
                                    repository.confirmSubmission(selectedPlant.id, pending.slot, eventId)
                                    if (isCurrentRequest(selectedPlant.id, generation)) reloadPlantRecords(selectedPlant.id)
                                },
                                onFailure = { error = it.message },
                                onFinished = { saving = false },
                            )
                        }
                    }) { Text("Retry original entry") }
                }
            }

            // Care is the primary reason to open a plant. Keep the
            // record-action composer near the identity, not after
            // rename + pending results + lengthy timeline.
            if (openDetailMode != PlantupiaCreateMode.QUESTION &&
                activeChapter == PlantupiaDetailChapter.CARE
            ) {
                Box(modifier = Modifier.bringIntoViewRequester(careComposerAnchor)) {
                    BrandEyebrow("CARE & OBSERVATIONS")
                }
                if (selectedPlant.canRecord) {
                    Button(
                        onClick = { showCareEditor = !showCareEditor },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = deepGreen),
                    ) {
                        Text(if (showCareEditor) "Close care actions ↑" else "Record care", color = white)
                    }
                if (showCareEditor) PlantupiaPanel {
                    Text("What would you like to record?", color = forestText,
                        fontWeight = FontWeight.Medium, fontSize = 14.sp)
                    val entryMode = PlantupiaCareEntryMode.valueOf(selectedEntryMode)
                    PlantupiaCareEntryModePicker(
                        selectedMode = entryMode,
                        enabled = !saving,
                        onSelect = { type ->
                            selectedEntryMode = type.name
                            if (type != PlantupiaCareEntryMode.CARE) {
                                careDetailsExpanded = true
                            }
                        },
                    )
                    if (entryMode == PlantupiaCareEntryMode.CARE) {
                    Text("Select what you actually did", color = muted, fontSize = 12.sp)
                    // Preserve existing native pictograms, real action semantics and font-scale policy.
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val columns = plantupiaCareActionColumns(
                            availableWidthDp = maxWidth.value,
                            fontScale = LocalDensity.current.fontScale,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            PlantupiaCareAction.entries.chunked(columns).forEach { group ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                                ) {
                                    group.forEach { action ->
                                        PlantupiaCareActionTile(
                                            action = action,
                                            selected = selectedCareAction == action,
                                            enabled = !saving,
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                selectedCareAction =
                                                    if (selectedCareAction == action) null else action
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Text("These record real actions, never predicted watering or feeding.", color = muted, fontSize = 11.sp)
                    }
                    if (entryMode == PlantupiaCareEntryMode.CARE &&
                        selectedCareAction != null && !careDetailsExpanded
                    ) {
                        Button(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            enabled = !saving && isValidCheckInDate(customFollowUpDate, LocalDate.now()),
                            onClick = { saveMoment(selectedPlant, "care", buildPlantupiaCareNote(selectedCareAction, note)) },
                            colors = ButtonDefaults.buttonColors(containerColor = deepGreen),
                        ) {
                            Text("Save · ${selectedCareAction?.label.orEmpty()}", color = white)
                        }
                        Text("One action recorded to private Living History; no check-in date or photo required.",
                            color = muted, fontSize = 11.sp)
                    }
                    if (entryMode == PlantupiaCareEntryMode.CARE) {
                        TextButton(
                            onClick = { careDetailsExpanded = !careDetailsExpanded },
                            enabled = !saving,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(
                                if (careDetailsExpanded) "Hide extra details ↑"
                                else "Add a note, photo or optional next check ↓",
                                color = deepGreen,
                            )
                        }
                    }
                    if (careDetailsExpanded || entryMode != PlantupiaCareEntryMode.CARE) {
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it.take(1500) },
                        label = { Text("What did you observe or do?") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        enabled = !saving,
                    )
                    val guidedCapture = spaces.any { it.id == selectedPlant.spaceId && it.livingSystemsEnabled }
                    OutlinedButton(
                        onClick = {
                            if (guidedCapture) captureRequestGeneration = detailRequestGeneration
                            else {
                                carePhotoRequestGeneration = detailRequestGeneration
                                carePhotoPicker.launch("image/*")
                            }
                        },
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        com.nova.app.ui.icons.NovaIcon(
                            asset = com.nova.app.ui.icons.NovaIconAsset.Photo,
                            contentDescription = null,
                            modifier = Modifier.padding(end = 9.dp),
                            tint = deepGreen,
                        )
                        Text(
                            if (carePhotoUri == null) "Add a photo of your observation" else "Change selected photo",
                            color = deepGreen,
                        )
                    }
                    if (guidedCapture) {
                        if (captureRequestGeneration == detailRequestGeneration) {
                            val generation = detailRequestGeneration
                            PlantupiaCaptureStudio(
                                plantName = selectedPlant.name,
                                reference = recordedPlantPhotos(events).firstOrNull(),
                                onClose = { captureRequestGeneration = null },
                                onCapture = { photo ->
                                    val accepted = isCurrentRequest(selectedPlant.id, generation) &&
                                        captureRequestGeneration == generation
                                    if (accepted) {
                                        carePhotoUri = photo
                                        captureRequestGeneration = null
                                    }
                                    accepted
                                },
                            )
                        }
                    }
                    carePhotoUri?.let { selectedPhoto ->
                        AsyncImage(
                            model = selectedPhoto,
                            contentDescription = "Preview the photo before saving it to the plant's private history",
                            modifier = Modifier.fillMaxWidth().height(196.dp).clip(RoundedCornerShape(14.dp)),
                            contentScale = ContentScale.Crop,
                        )
                        TextButton(
                            onClick = { carePhotoUri = null },
                            enabled = !saving,
                        ) {
                            Text("Remove selected photo", color = muted)
                        }
                    }
                    Text("When would you like to check this plant again?", color = forestText, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        listOf(7, 14).forEach { days ->
                            OutlinedButton(
                                enabled = !saving,
                                onClick = {
                                    checkAgainInDays = if (checkAgainInDays == days && customFollowUpDate == null) null else days
                                    customFollowUpDate = null
                                    if (checkAgainInDays == null) reminderOptIn = false
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text(if (checkAgainInDays == days) "✓ In $days days" else "In $days days", color = deepGreen, fontSize = 12.sp) }
                        }
                    }
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !saving,
                        onClick = {
                            val generation = detailRequestGeneration
                            val today = LocalDate.now()
                            val current = customFollowUpDate
                                ?: checkAgainInDays?.let { today.plusDays(it.toLong()) }
                                ?: today.plusDays(7)
                            android.app.DatePickerDialog(
                                context,
                                { _, year, month, day ->
                                    val picked = LocalDate.of(year, month + 1, day)
                                    if (isCurrentRequest(selectedPlant.id, generation) && !picked.isBefore(LocalDate.now())) {
                                        customFollowUpDate = picked
                                        checkAgainInDays = null
                                    }
                                },
                                current.year, current.monthValue - 1, current.dayOfMonth,
                            ).apply {
                                datePicker.minDate = today.atStartOfDay(ZoneId.systemDefault())
                                    .toInstant().toEpochMilli()
                            }.show()
                        },
                    ) { Text("Choose a date", color = deepGreen) }
                    val actualFollowUpDate = selectedFollowUpDate(
                        customFollowUpDate, checkAgainInDays, LocalDate.now(),
                    )
                    if (actualFollowUpDate != null) {
                        Text("Check-in date: $actualFollowUpDate", color = deepGreen, fontSize = 12.sp)
                        TextButton(onClick = {
                            checkAgainInDays = null
                            customFollowUpDate = null
                            reminderOptIn = false
                        }, enabled = !saving) {
                            Text("No check-in date", color = muted, fontSize = 12.sp)
                        }
                    }
                    val validFollowUpDate = isValidCheckInDate(customFollowUpDate, LocalDate.now())
                    if (!validFollowUpDate) {
                        Text("That date has passed. Choose another check-in date.", color = Color(0xFF9A4A31), fontSize = 12.sp)
                    }
                    if (actualFollowUpDate != null && validFollowUpDate) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = reminderOptIn,
                                enabled = !saving,
                                onCheckedChange = { checked ->
                                    if (!checked) {
                                        reminderOptIn = false
                                    } else if (
                                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                        ContextCompat.checkSelfPermission(
                                            context, Manifest.permission.POST_NOTIFICATIONS,
                                        ) != PackageManager.PERMISSION_GRANTED
                                    ) {
                                        reminderPermissionGeneration = detailRequestGeneration
                                        reminderPermissionPicker.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        reminderOptIn = true
                                    }
                                },
                            )
                            Text(
                                "Remind me on the check-in morning (subject to device settings)",
                                color = muted, fontSize = 12.sp, lineHeight = 19.sp,
                            )
                        }
                        Text(
                            "Optional reminder to inspect your plant, not an instruction to water. Battery settings may delay it.",
                            color = muted, fontSize = 11.sp,
                        )
                    }
                    Button(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                        enabled = !saving && plantupiaCanSaveCareEntry(
                            mode = entryMode,
                            careActionSelected = selectedCareAction != null,
                            noteOrPhotoPresent = note.isNotBlank() || carePhotoUri != null,
                            validFollowUpDate = validFollowUpDate,
                        ),
                        onClick = {
                            saveMoment(
                                selectedPlant, entryMode.eventKind,
                                if (entryMode == PlantupiaCareEntryMode.CARE)
                                    buildPlantupiaCareNote(selectedCareAction, note)
                                else note,
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = deepGreen),
                    ) {
                        Text(if (saving) "Saving…" else entryMode.saveLabel, color = white)
                    }
                    Text(
                        "Save only what you actually noticed or did. A guide or check date is not care.",
                        color = muted, fontSize = 11.sp,
                    )
                    }
                }
                } else {
                    Text("You have read-only access to this plant's history. Ask a space manager for recording permission.", color = muted, fontSize = 12.sp)
                }
                if (error != null) Text(error.orEmpty(), color = Color(0xFF9A4A31), fontSize = 12.sp)
            }

            // In the new care journey, the reviewed field guide and the next
            // real inspection live immediately after Record care. Do not bury
            // them after settings, space administration and community sharing.
            if (openDetailMode != PlantupiaCreateMode.QUESTION &&
                activeChapter == PlantupiaDetailChapter.CARE
            ) {
                PlantupiaCareGuidePanel(
                    selectedPlant.id, repository,
                    canRecord = selectedPlant.canRecord,
                    onRecordObservation = {
                        if (selectedPlant.canRecord) {
                            selectedEntryMode = PlantupiaCareEntryMode.NOTE.name
                            careDetailsExpanded = true
                            showCareEditor = true
                            scope.launch {
                                androidx.compose.runtime.withFrameNanos { }
                                careComposerAnchor.bringIntoView()
                            }
                        }
                    },
                )
                PlantupiaInspectionPanel(
                    selectedPlant, repository,
                    onRecorded = { scope.launch { reloadPlantRecords(selectedPlant.id) } },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { showAssistant = true }) {
                        Text("Ask Plantupia AI", color = deepGreen)
                    }
                    TextButton(onClick = { supportTicketId = null; showTeam = true }) {
                        Text("Talk to our team", color = deepGreen)
                    }
                }
            }

            if (openDetailMode != PlantupiaCreateMode.QUESTION &&
                activeChapter == PlantupiaDetailChapter.OVERVIEW
            ) {
                // Human support and AI are secondary to recording real care.
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val compactHelp = maxWidth >= 280.dp && LocalDensity.current.fontScale <= 1.2f
                    if (compactHelp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = { showAssistant = true },
                                modifier = Modifier.weight(1f).heightIn(min = 58.dp),
                                shape = RoundedCornerShape(15.dp),
                            ) { Text("Plantupia AI", color = deepGreen) }
                            OutlinedButton(
                                onClick = { supportTicketId = null; showTeam = true },
                                modifier = Modifier.weight(1f).heightIn(min = 58.dp),
                                shape = RoundedCornerShape(15.dp),
                            ) { Text("Our team", color = deepGreen) }
                        }
                    } else {
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            onClick = { showAssistant = true },
                        ) { Text("Ask Plantupia AI", color = deepGreen) }
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            onClick = { supportTicketId = null; showTeam = true },
                        ) { Text("Talk to our team", color = deepGreen) }
                    }
                }
                // Administration and public sharing are contextual destinations.
                // Neither is a giant accordion stranded after the private history.
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { showPlantManagement = !showPlantManagement }) {
                        Text(if (showPlantManagement) "Close settings" else "Settings", color = deepGreen)
                    }
                    TextButton(onClick = { showPlantSharing = !showPlantSharing }) {
                        Text(if (showPlantSharing) "Close Circle" else "Ask Circle", color = deepGreen)
                    }
                }
            if (showPlantManagement) {
                PlantupiaPanel {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("YOUR PLANT NAME", color = muted, fontSize = 11.sp)
                            Text(selectedPlant.name, color = deepGreen, fontWeight = FontWeight.Medium, fontSize = 19.sp)
                        }
                        TextButton(onClick = { showNameEditor = !showNameEditor }) {
                            Text(if (showNameEditor) "Cancel" else "Rename", color = deepGreen)
                        }
                    }
                    val moveTargets = spaces.filter { it.id != selectedPlant.spaceId && it.canRelocatePlants }
                    if (selectedPlant.active && moveTargets.isNotEmpty() &&
                        spaces.any { it.id == selectedPlant.spaceId && it.canRelocatePlants }) {
                        TextButton(onClick = { showMovePlant = true; moveError = null }, enabled = !saving) {
                            Text("Move to another space")
                        }
                        if (showMovePlant) AlertDialog(
                            onDismissRequest = { if (!saving) showMovePlant = false },
                            title = { Text("Move ${selectedPlant.name}") },
                            text = {
                                Column {
                                    moveTargets.forEach { target ->
                                        TextButton(enabled = !saving, onClick = {
                                            val generation = detailRequestGeneration
                                            scope.launch {
                                                runPlantupiaMutation(
                                                    isAccountCurrent = lifetime::isCurrent,
                                                    isDetailCurrent = { isCurrentRequest(selectedPlant.id, generation) },
                                                    request = { repository.relocatePlant(selectedPlant.id, target.id) },
                                                    onStarted = { saving = true; moveError = null },
                                                    onSuccess = {
                                                        focusedSpaceId = target.id
                                                        showMovePlant = false
                                                        reloadPlantRecords(selectedPlant.id)
                                                    },
                                                    onFailure = { moveError = it.message },
                                                    onFinished = { saving = false },
                                                )
                                            }
                                        }) { Text(target.name) }
                                    }
                                    moveError?.let { Text(it, color = PlantupiaColors.errorText) }
                                }
                            },
                            confirmButton = {},
                            dismissButton = { TextButton(onClick = { showMovePlant = false }, enabled = !saving) { Text("Cancel") } },
                        )
                    }
                    if (showNameEditor) {
                    OutlinedTextField(
                        value = plantName,
                        onValueChange = { plantName = it.take(80) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Plant name") },
                        singleLine = true,
                        enabled = !saving,
                    )
                    Button(
                        enabled = !saving && plantName.trim().isNotBlank(),
                        onClick = {
                            val generation = detailRequestGeneration
                            val submittedName = plantName.trim()
                            scope.launch {
                                runPlantupiaMutation(
                                    isAccountCurrent = lifetime::isCurrent,
                                    isDetailCurrent = { isCurrentRequest(selectedPlant.id, generation) },
                                    request = { repository.nickname(selectedPlant.id, submittedName) },
                                    onStarted = { saving = true },
                                    onSuccess = {
                                        plants = plants.map { if (it.id == selectedPlant.id) it.copy(name = submittedName) else it }
                                        error = null
                                        showNameEditor = false
                                    },
                                    onFailure = { error = it.message },
                                    onFinished = { saving = false },
                                )
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = deepGreen),
                    ) { Text("Save name", color = white) }
                    }
                }

                if (spaces.any { it.id == selectedPlant.spaceId && it.canAddPlant }) {
                    PlantupiaPanel {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("SHARED PLANT CONTEXT", color = muted, fontSize = 11.sp)
                                Text(
                                    listOf(
                                        selectedPlant.species.ifBlank { "Species not specified" },
                                        selectedPlant.placement.ifBlank { "Placement not specified" },
                                    ).joinToString(" · "),
                                    color = forestText, fontSize = 13.sp,
                                )
                            }
                            TextButton(
                                onClick = {
                                    showSharedDetailsEditor = !showSharedDetailsEditor
                                    if (showSharedDetailsEditor) {
                                        sharedPlantLabel = selectedPlant.label
                                        sharedSpecies = selectedPlant.species
                                        sharedPlacement = selectedPlant.placement
                                    }
                                },
                            ) {
                                Text(if (showSharedDetailsEditor) "Cancel" else "Edit", color = deepGreen)
                            }
                        }
                        if (showSharedDetailsEditor) {
                            Text(
                                "Changes here are visible to authorized space members and recorded in the plant's private history. Your personal nickname remains separate.",
                                color = muted, fontSize = 12.sp, lineHeight = 18.sp,
                            )
                            OutlinedTextField(
                                value = sharedPlantLabel,
                                onValueChange = { sharedPlantLabel = it.take(120) },
                                label = { Text("Shared plant name") },
                                modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !saving,
                            )
                            OutlinedTextField(
                                value = sharedSpecies,
                                onValueChange = { sharedSpecies = it.take(180) },
                                label = { Text("Species (if known)") },
                                modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !saving,
                            )
                            OutlinedTextField(
                                value = sharedPlacement,
                                onValueChange = { sharedPlacement = it.take(180) },
                                label = { Text("Placement in this space") },
                                modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !saving,
                            )
                            Button(
                                enabled = !saving && sharedPlantLabel.isNotBlank() &&
                                    (sharedPlantLabel.trim() != selectedPlant.label ||
                                     sharedSpecies.trim() != selectedPlant.species ||
                                     sharedPlacement.trim() != selectedPlant.placement),
                                onClick = {
                                    val generation = detailRequestGeneration
                                    val submittedLabel = sharedPlantLabel
                                    val submittedSpecies = sharedSpecies
                                    val submittedPlacement = sharedPlacement
                                    val current = { isCurrentRequest(selectedPlant.id, generation) }
                                    scope.launch {
                                        runPlantupiaMutation(
                                            isAccountCurrent = lifetime::isCurrent,
                                            isDetailCurrent = current,
                                            request = { repository.updatePlantDetails(selectedPlant.id, submittedLabel, submittedSpecies, submittedPlacement) },
                                            onStarted = { saving = true },
                                            onSuccess = {
                                                showSharedDetailsEditor = false
                                                reloadPlantRecords(selectedPlant.id)
                                            },
                                            onFailure = { error = it.message },
                                            onFinished = { saving = false },
                                        )
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = deepGreen),
                            ) { Text(if (saving) "Saving…" else "Save shared details", color = white) }
                        }
                    }
                }

                if (spaces.any { it.id == selectedPlant.spaceId && it.canAddPlant }) {
                    PlantupiaPanel {
                        Text("RECORD STATUS", color = muted, fontSize = 11.sp)
                        Text(
                            if (selectedPlant.active) "Keep a plant's history if it leaves your active space."
                            else "Restore this plant to resume new care and optional check-ins.",
                            color = forestText, fontSize = 12.sp,
                        )
                        OutlinedButton(
                            onClick = { pendingArchiveAction = selectedPlant.active },
                            enabled = !saving,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                if (selectedPlant.active) "Archive plant" else "Restore plant",
                                color = deepGreen,
                            )
                        }
                    }
                }

            }
            if (showPlantSharing) {
                val questionGeneration = detailRequestGeneration
                PlantupiaQuestionsPanel(
                    isParentCurrent = { isCurrentRequest(selectedPlant.id, questionGeneration) },
                    requestGeneration = questionGeneration,
                    plantId = selectedPlant.id,
                    repository = repository,
                    compactHeader = true,
                    canPublish = selectedPlant.canRecord,
                    onOpenPost = { postId ->
                        onOpenLinkedPost(postId) { isCurrentRequest(selectedPlant.id, questionGeneration) }
                    },
                    onOutcomeSaved = {
                        val plantId = selectedPlant.id
                        val generation = questionGeneration
                        if (!isCurrentRequest(plantId, generation)) return@PlantupiaQuestionsPanel
                        val response = repository.historyPage(plantId)
                        if (!isCurrentRequest(plantId, generation)) return@PlantupiaQuestionsPanel
                        when (response) {
                            is ApiResult.Success -> {
                                events = response.value.events
                                nextHistoryOffset = response.value.nextOffset
                                historyLoadFailed = false
                                error = null
                            }
                            is ApiResult.Failure -> {
                                historyLoadFailed = true
                                error = response.message
                            }
                        }
                    },
                )
                TextButton(onClick = onCommunityCreateClick) {
                    Text("Create a separate shared moment →", color = deepGreen)
                }
                Text(
                    "Only the question, text and photo you approve are shared publicly. Private history stays in this plant.",
                    color = muted,
                    fontSize = 11.sp,
                )
            }

            }
            if (openDetailMode == PlantupiaCreateMode.QUESTION) {
                val questionGeneration = detailRequestGeneration
                PlantupiaQuestionsPanel(
                    isParentCurrent = { isCurrentRequest(selectedPlant.id, questionGeneration) },
                    requestGeneration = questionGeneration,
                    plantId = selectedPlant.id,
                    repository = repository,
                    compactHeader = true,
                    canPublish = selectedPlant.canRecord,
                    onOpenPost = { postId ->
                        onOpenLinkedPost(postId) { isCurrentRequest(selectedPlant.id, questionGeneration) }
                    },
                    onOutcomeSaved = {
                        val plantId = selectedPlant.id
                        val generation = questionGeneration
                        if (!isCurrentRequest(plantId, generation)) return@PlantupiaQuestionsPanel
                        val response = repository.historyPage(plantId)
                        if (!isCurrentRequest(plantId, generation)) return@PlantupiaQuestionsPanel
                        when (response) {
                            is ApiResult.Success -> {
                                events = response.value.events
                                nextHistoryOffset = response.value.nextOffset
                                historyLoadFailed = false
                                error = null
                            }
                            is ApiResult.Failure -> {
                                historyLoadFailed = true
                                error = response.message
                            }
                        }
                    },
                )
            }

            // Due/check actions belong to Care. History stays a factual record,
            // not an overwhelming action queue before the first dated event.
            if (openDetailMode != PlantupiaCreateMode.QUESTION &&
                activeChapter == PlantupiaDetailChapter.CARE
            ) {
            Box(modifier = Modifier.bringIntoViewRequester(checkInAnchor)) {
                BrandEyebrow("CHECK BACK")
            }
            Text("Review a real scheduled check and record only what you observed.",
                style = PlantupiaText.supporting)
            if (pendingState is PlantupiaPendingCheckInsState.Loading) {
                Text("Loading check-ins…", color = muted, fontSize = 12.sp)
            } else if (pendingState is PlantupiaPendingCheckInsState.Unavailable) {
                PlantupiaPanel {
                    Text("Check-ins couldn't be loaded", color = forestText, fontWeight = FontWeight.SemiBold)
                    Text((pendingState as PlantupiaPendingCheckInsState.Unavailable).message, color = muted, fontSize = 12.sp)
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        onClick = {
                            val plantId = selectedPlant.id
                            val generation = detailRequestGeneration
                            scope.launch { loadPending(plantId, generation) }
                        },
                    ) { Text("Retry loading check-ins", color = deepGreen) }
                }
            } else if (pendingState is PlantupiaPendingCheckInsState.Empty) {
                Text("When you record care or a change, you can choose when to check its outcome.", color = muted, fontSize = 12.sp)
            } else {
                pendingFollowUps.forEach { check ->
                    PlantupiaPanel {
                        Text(
                            if (check.kind == "task") "Care task · ${check.followUpOn}"
                            else "Check-in ${check.followUpOn} · ${eventLabel(check.kind)}",
                            color = deepGreen, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        )
                        if (check.note.isNotBlank()) Text(check.note, color = muted, fontSize = 12.sp)
                        if (check.kind != "task") {
                            Text("Observe your plant before recording a check-in outcome.", color = muted, fontSize = 11.sp)
                        }
                        if (selectedPlant.canRecord) {
                            OutlinedButton(onClick = {
                                followUpTarget = if (followUpTarget?.id == check.id) null else check
                                followUpResult = if (check.kind == "task") "Completed: ${check.note}" else ""
                                movingCheckIn = null
                                movedCheckInDate = null
                            }, enabled = !saving) {
                                Text(when {
                                    followUpTarget?.id == check.id -> "Cancel"
                                    check.kind == "task" -> "Complete task"
                                    else -> "Record check-in outcome"
                                }, color = deepGreen)
                            }
                            TextButton(
                                enabled = !saving,
                                onClick = {
                                    movingCheckIn = if (movingCheckIn?.id == check.id) null else check
                                    movedCheckInDate = null
                                    followUpTarget = null
                                },
                            ) {
                                Text(
                                    when {
                                        movingCheckIn?.id == check.id -> "Cancel date change"
                                        check.kind == "task" -> "Snooze or reschedule"
                                        else -> "Choose another check-in day"
                                    },
                                    color = deepGreen,
                                )
                            }
                            if (movingCheckIn?.id == check.id) {
                                Text(
                                    "Change this check-in date without recording a watering or plant-health result.",
                                    color = muted, fontSize = 11.sp,
                                )
                                OutlinedButton(
                                    enabled = !saving,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        val generation = detailRequestGeneration
                                        val tomorrow = LocalDate.now().plusDays(1)
                                        val selected = movedCheckInDate ?: runCatching {
                                            LocalDate.parse(check.followUpOn)
                                        }.getOrNull()?.takeIf { it.isAfter(LocalDate.now()) } ?: tomorrow
                                        android.app.DatePickerDialog(
                                            context,
                                            { _, year, month, day ->
                                                if (isCurrentRequest(selectedPlant.id, generation)) {
                                                    movedCheckInDate = LocalDate.of(year, month + 1, day)
                                                }
                                            },
                                            selected.year, selected.monthValue - 1, selected.dayOfMonth,
                                        ).apply {
                                            datePicker.minDate = tomorrow.atStartOfDay(ZoneId.systemDefault())
                                                .toInstant().toEpochMilli()
                                        }.show()
                                    },
                                ) {
                                    Text(
                                        movedCheckInDate?.let { "New date: $it" } ?: "Choose a future date",
                                        color = deepGreen,
                                    )
                                }
                                Button(
                                    enabled = !saving && movedCheckInDate?.isAfter(LocalDate.now()) == true &&
                                        movedCheckInDate.toString() != check.followUpOn,
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = deepGreen),
                                    onClick = {
                                        val target = movingCheckIn ?: return@Button
                                        val newDate = movedCheckInDate?.toString() ?: return@Button
                                        val generation = detailRequestGeneration
                                        val current = { isCurrentRequest(selectedPlant.id, generation) }
                                        val hadReminder = PlantupiaCareReminderScheduler.isScheduled(context, target.id)
                                        scope.launch {
                                            var reminderScheduled = true
                                            runPlantupiaMutation(
                                                isAccountCurrent = lifetime::isCurrent,
                                                isDetailCurrent = current,
                                                request = { repository.moveCheckIn(selectedPlant.id, target.id, newDate) },
                                                onStarted = { saving = true },
                                                onCommitted = {
                                                    PlantupiaCareReminderScheduler.cancel(context, target.id)
                                                    if (hadReminder) reminderScheduled = PlantupiaCareReminderScheduler.schedule(context, target.id, newDate, selectedPlant.id)
                                                },
                                                onSuccess = {
                                                    val reloadGeneration = detailRequestGeneration + 1
                                                    movingCheckIn = null
                                                    reloadPlantRecords(selectedPlant.id)
                                                    if (isCurrentRequest(selectedPlant.id, reloadGeneration) && !reminderScheduled) {
                                                        error = "Check-in date was saved, but the local reminder could not be moved."
                                                    }
                                                },
                                                onFailure = { error = it.message },
                                                onFinished = { saving = false },
                                            )
                                        }
                                    },
                                ) { Text(if (saving) "Saving…" else "Save new check-in date", color = white) }
                            }
                        }
                        val reminderIsActive = remember(check.id, reminderRevision) {
                            PlantupiaCareReminderScheduler.isScheduled(context, check.id)
                        }
                        if (reminderIsActive) {
                            TextButton(onClick = {
                                PlantupiaCareReminderScheduler.cancel(context, check.id)
                                reminderRevision += 1
                            }) {
                                Text("Cancel reminder (keep check-in)", color = muted)
                            }
                        } else if (checkInDelayMillis(check.followUpOn, ZonedDateTime.now()) != null) {
                            TextButton(onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(
                                        context, Manifest.permission.POST_NOTIFICATIONS,
                                    ) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    requestedExistingReminder = check
                                    reminderPermissionGeneration = detailRequestGeneration
                                    reminderPermissionPicker.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    val scheduled = PlantupiaCareReminderScheduler.schedule(
                                        context, check.id, check.followUpOn, selectedPlant.id,
                                    )
                                    reminderRevision += 1
                                    error = if (scheduled) null
                                        else "Couldn't enable a reminder for this date."
                                }
                            }) {
                                Text("Remind me on check-in day", color = deepGreen)
                            }
                        }
                    }
                }
                pendingPageError?.let { message ->
                    Text("Older check-ins couldn't be loaded: $message", color = PlantupiaColors.errorText, fontSize = 12.sp)
                }
                if (nextPendingOffset != null) {
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !pendingPageLoading,
                        onClick = {
                            val offset = nextPendingOffset ?: return@OutlinedButton
                            val plantId = selectedPlant.id
                            val generation = detailRequestGeneration
                            scope.launch {
                                pendingPageLoading = true
                                pendingPageError = null
                                val response = repository.historyPage(
                                    plantId, offset = offset, pendingOnly = true,
                                )
                                if (!isCurrentRequest(plantId, generation)) return@launch
                                when (response) {
                                    is ApiResult.Success -> {
                                        pendingState = pendingCheckInsFromPage(response.value.copy(
                                            events = (pendingFollowUps + response.value.events).distinctBy { it.id },
                                        ))
                                        pendingPageError = null
                                    }
                                    is ApiResult.Failure -> pendingPageError = response.message
                                }
                                pendingPageLoading = false
                            }
                        },
                    ) {
                        Text(
                            if (pendingPageLoading) "Loading older check-ins…"
                            else if (pendingPageError != null) "Retry older check-ins" else "Load older check-ins",
                            color = deepGreen,
                        )
                    }
                }
            }
            if (followUpTarget != null && selectedPlant.canRecord) {
                PlantupiaPanel {
                    val completingTask = followUpTarget?.kind == "task"
                    Text(if (completingTask) "Confirm completed task" else "What changed when you checked the plant again?",
                        color = deepGreen, fontSize = 15.sp)
                    OutlinedTextField(
                        value = followUpResult,
                        onValueChange = { followUpResult = it.take(1500) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        label = { Text(if (completingTask) "Completion note" else "What you actually observed *") },
                        enabled = !saving,
                    )
                    Button(
                        enabled = !saving && followUpResult.isNotBlank(),
                        onClick = {
                            val source = followUpTarget ?: return@Button
                            val generation = detailRequestGeneration
                            val submittedOutcome = followUpResult
                            scope.launch {
                                runPlantupiaMutation(
                                    isAccountCurrent = lifetime::isCurrent,
                                    isDetailCurrent = { isCurrentRequest(selectedPlant.id, generation) },
                                    request = { repository.record(selectedPlant.id, "outcome", submittedOutcome, followUpFor = source.id) },
                                    onStarted = { saving = true },
                                    onCommitted = { PlantupiaCareReminderScheduler.cancel(context, source.id) },
                                    onSuccess = { eventId ->
                                        repository.confirmSubmission(selectedPlant.id, "outcome-${source.id}", eventId)
                                        if (isCurrentRequest(selectedPlant.id, generation)) {
                                            followUpTarget = null
                                            followUpResult = ""
                                            reloadPlantRecords(selectedPlant.id)
                                            selectedDetailChapter = PlantupiaDetailChapter.HISTORY.name
                                            showFullHistory = true
                                        }
                                    },
                                    onFailure = { error = it.message },
                                    onFinished = { saving = false },
                                )
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = deepGreen),
                    ) { Text(if (saving) "Saving outcome…" else "Save outcome and close check-in", color = white) }
                }
            }
            } // actual next-check actions belong to the Care chapter
            if (openDetailMode != PlantupiaCreateMode.QUESTION &&
                activeChapter == PlantupiaDetailChapter.HISTORY
            ) {
            TextButton(onClick = { showAssistant = true }) {
                Text("Ask about this history", color = deepGreen)
            }
            val calendarDay = selectedHistoryDay
            if (calendarDay != null) {
                key(repository, selectedPlant.id, calendarDay) {
                    PlantupiaDayHistory(repository, selectedPlant.id, calendarDay,
                        onShowAll = { selectedHistoryDay = null; showFullHistory = true }) { event ->
                        PlantupiaHistoryEventCard(event, eventLabel(event.kind), evidenceLabel(event.evidence),
                            onPhotoClick = { photoToView = event.photoUrl to selectedPlant.name })
                        if (spaces.any { it.id == selectedPlant.spaceId && it.livingSystemsEnabled }) {
                            PlantupiaFieldInspection(repository, selectedPlant, event)
                        }
                    }
                }
            } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (showFullHistory) "All records" else "Recent activity", style = PlantupiaText.itemTitle,
                    modifier = Modifier.weight(1f))
                if (!detailLoading && !historyLoadFailed && events.isNotEmpty()) {
                    TextButton(onClick = { showFullHistory = !showFullHistory }) {
                        Text(if (showFullHistory) "Show recent only ↑" else "See all history →", color = deepGreen)
                    }
                }
            }
            when (plantupiaHistoryDisplayState(
                loading = detailLoading || historyRetryLoading,
                failed = historyLoadFailed,
                recordCount = events.size,
            )) {
            PlantupiaHistoryDisplayState.LOADING ->
                Text("Loading history…", color = muted, fontSize = 13.sp)
            PlantupiaHistoryDisplayState.UNAVAILABLE -> {
                PlantupiaPanel {
                    Text(
                        "History couldn't be loaded",
                        color = forestText,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "We couldn't verify the saved records. Please retry when your connection is available.",
                        color = muted,
                        fontSize = 12.sp,
                    )
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        enabled = !historyRetryLoading,
                        onClick = {
                            val plantId = selectedPlant.id
                            val generation = detailRequestGeneration
                            scope.launch {
                                historyRetryLoading = true
                                val response = repository.historyPage(plantId)
                                if (!isCurrentRequest(plantId, generation)) return@launch
                                when (response) {
                                    is ApiResult.Success -> {
                                        events = response.value.events
                                        nextHistoryOffset = response.value.nextOffset
                                        historyLoadFailed = false
                                        error = null
                                    }
                                    is ApiResult.Failure -> {
                                        historyLoadFailed = true
                                        error = response.message
                                    }
                                }
                                historyRetryLoading = false
                            }
                        },
                    ) { Text("Retry loading history", color = deepGreen) }
                }
            }
            PlantupiaHistoryDisplayState.EMPTY -> {
                // An original blank field-book motif is an empty-state cue,
                // never a fabricated note/photo/event. Real records appear only
                // after a successful API save and history refresh.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlantupiaEmptyFieldNotesArt(
                        modifier = Modifier.width(104.dp).height(86.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            "No field notes yet",
                            style = PlantupiaText.body,
                        )
                        Text(
                            "Your first saved care or observation will start this plant's history.",
                            style = PlantupiaText.supporting,
                        )
                    }
                }
                if (selectedPlant.active && selectedPlant.canRecord) {
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        onClick = { openCareComposer() },
                    ) { Text("Record care", color = deepGreen) }
                }
            }
            PlantupiaHistoryDisplayState.RECORDED -> {
                if (showFullHistory) key(selectedPlant.id, repository) {
                    PlantupiaPhotoIndex(
                        events = events,
                        hasOlderPages = nextHistoryOffset != null,
                        alignmentEnabled = spaces.any { it.id == selectedPlant.spaceId && it.livingSystemsEnabled },
                        measurementRepository = repository,
                        measurementPlantId = selectedPlant.id,
                        onOpenPhoto = { photo ->
                            photoToView = photo.photoUrl to selectedPlant.name
                        },
                    )
                }
            }
            }
            val historyReady = !detailLoading && !historyRetryLoading && !historyLoadFailed
            if (showFullHistory && historyReady && events.isNotEmpty()) {
                Text(
                    "EXPLORE HISTORY",
                    color = muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                )
                OutlinedTextField(
                    value = historyQuery,
                    onValueChange = { historyQuery = it.take(120) },
                    label = { Text("Find a saved note or date") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = if (historyQuery.isNotBlank()) {
                        { TextButton(onClick = { historyQuery = "" }) { Text("Clear") } }
                    } else null,
                )
                Text("Searches records loaded for this plant, including linked outcomes.",
                    style = PlantupiaText.supporting)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(PlantupiaHistoryFilter.entries.size) { index ->
                        val filter = PlantupiaHistoryFilter.entries[index]
                        OutlinedButton(
                            onClick = { historyFilter = filter },
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp, if (historyFilter == filter) deepGreen else sage,
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (historyFilter == filter) deepGreen else white,
                                contentColor = if (historyFilter == filter) white else deepGreen,
                            ),
                        ) {
                            Text(filter.label, fontSize = 12.sp)
                        }
                    }
                }
            }
            val visibleHistory = if (historyReady) {
                val matching = filteredPlantupiaHistory(
                    events,
                    if (showFullHistory) historyFilter else PlantupiaHistoryFilter.ALL,
                )
                if (showFullHistory) searchLoadedPlantupiaHistory(matching, historyQuery) else matching.take(2)
            } else {
                emptyList()
            }
            if (showFullHistory && historyReady && events.isNotEmpty() && visibleHistory.isEmpty()) {
                Text(
                    (if (historyQuery.isNotBlank()) "No matching notes or dates in the loaded history."
                    else "No ${historyFilter.label.lowercase()} in the loaded history.") +
                        if (nextHistoryOffset != null) " Load older moments to explore earlier records." else "",
                    color = muted, fontSize = 12.sp, lineHeight = 19.sp,
                )
            }
            visibleHistory.forEach { moment ->
                PlantupiaHistoryEventCard(
                    event = moment.event,
                    title = eventLabel(moment.event.kind),
                    evidenceLabel = evidenceLabel(moment.event.evidence),
                    linkedOutcomes = moment.outcomes,
                    onPhotoClick = {
                        if (moment.event.photoUrl.isNotBlank()) {
                            photoToView = moment.event.photoUrl to selectedPlant.name
                        }
                    },
                )
                if (spaces.any { it.id == selectedPlant.spaceId && it.livingSystemsEnabled }) {
                    PlantupiaFieldInspection(repository, selectedPlant, moment.event)
                }
            }
            if (showFullHistory && historyReady && nextHistoryOffset != null) {
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !olderEventsLoading,
                    onClick = {
                        val offset = nextHistoryOffset ?: return@OutlinedButton
                        val plantId = selectedPlant.id
                        val generation = detailRequestGeneration
                        scope.launch {
                            olderEventsLoading = true
                            val result = repository.historyPage(plantId, offset)
                            if (!isCurrentRequest(plantId, generation)) return@launch
                            when (result) {
                                is ApiResult.Success -> {
                                    events = (events + result.value.events).distinctBy { it.id }
                                    nextHistoryOffset = result.value.nextOffset
                                    error = null
                                }
                                is ApiResult.Failure -> error = result.message
                            }
                            olderEventsLoading = false
                        }
                    },
                ) {
                    Text(
                        if (olderEventsLoading) "Loading older moments…" else "Load older moments →",
                        color = deepGreen,
                    )
                }
            }
            } // Full history outside the selected calendar day.
            } // End of the normal private plant detail (not the Ask Circle flow).
        }
    }
    photoToView?.let { (url, plantName) ->
        PlantupiaPhotoViewer(
            photoUrl = url,
            plantName = plantName,
            onClose = { photoToView = null },
        )
    }
    pendingArchiveAction?.let { archived ->
        selectedPlant?.let { plant ->
            AlertDialog(
                onDismissRequest = { if (!saving) pendingArchiveAction = null },
                title = {
                    Text(if (archived) "Archive ${plant.name}?" else "Restore ${plant.name}?")
                },
                text = {
                    Text(
                        if (archived) "This removes the plant from active care and stops its local reminders on this device. Private history, photos and original check-in dates remain. Nothing is deleted or marked watered."
                        else "The plant returns to active care. Historical check-in dates remain as recorded; review them before scheduling reminders.",
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = !saving,
                        onClick = {
                            pendingArchiveAction = null
                            val generation = detailRequestGeneration
                            val current = { isCurrentRequest(plant.id, generation) }
                            scope.launch {
                                runPlantupiaMutation(
                                    isAccountCurrent = lifetime::isCurrent,
                                    isDetailCurrent = current,
                                    request = { repository.setPlantArchived(plant.id, archived) },
                                    onStarted = { saving = true },
                                    onCommitted = {
                                        if (archived) PlantupiaCareReminderScheduler.cancelForPlant(context, plant.id)
                                    },
                                    onSuccess = {
                                        if (archived) { showCareEditor = false; followUpTarget = null }
                                        reloadPlantRecords(plant.id)
                                    },
                                    onFailure = { error = it.message },
                                    onFinished = { saving = false },
                                )
                            }
                        },
                    ) { Text(if (archived) "Archive" else "Restore") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingArchiveAction = null }) { Text("Cancel") }
                },
            )
        }
    }
    if (showTaskEditor && selectedPlant?.canRecord == true) {
        val generation = detailRequestGeneration
        key(selectedPlant.id, generation) {
            PlantupiaCareTaskDialog(
                plantName = selectedPlant.name, saving = saving, error = taskError,
                onClose = { showTaskEditor = false; taskError = null },
                onSave = { title, date ->
                    scope.launch {
                        runPlantupiaMutation(
                            isAccountCurrent = lifetime::isCurrent,
                            isDetailCurrent = { isCurrentRequest(selectedPlant.id, generation) },
                            request = { repository.record(selectedPlant.id, "task", title, followUpOn = date) },
                            onStarted = { saving = true; taskError = null },
                            onSuccess = { eventId ->
                                repository.confirmSubmission(selectedPlant.id, "event", eventId)
                                showTaskEditor = false
                                reloadPlantRecords(selectedPlant.id)
                            },
                            onFailure = { taskError = it.message },
                            onFinished = { saving = false },
                        )
                    }
                },
            )
        }
    }
    if (showTeam && selectedPlant != null) {
        PlantupiaTeamSheet(selectedPlant, repository, onDismiss = { showTeam = false; supportTicketId = null }, initialTicketId = supportTicketId)
    }
    if (showAssistant) {
        PlantupiaAssistantSheet(
            plant = selectedPlant,
            repository = repository,
            onDismiss = { showAssistant = false },
            historyDay = selectedHistoryDay.takeIf { selectedDetailChapter == PlantupiaDetailChapter.HISTORY.name },
            onOpenHistory = {
                showAssistant = false
                selectedDetailChapter = PlantupiaDetailChapter.HISTORY.name
                showFullHistory = true
            },
        )
    }
}

/**
 * A dated entry links to the existing private Care or History chapter.
 * Stacked text avoids clipping dates/actions in compact and large-text layouts.
 */
@Composable
private fun PlantupiaLifeRecordRow(
    label: String,
    title: String,
    action: String,
    onClick: () -> Unit,
    detail: String? = null,
) {
    Surface(onClick = onClick, color = Color.Transparent, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(label, style = PlantupiaText.sectionLabel)
            Text(title, style = PlantupiaText.body.copy(fontWeight = FontWeight.SemiBold))
            if (!detail.isNullOrBlank()) Text(detail, style = PlantupiaText.supporting)
            Text(action, color = deepGreen, style = PlantupiaText.supporting.copy(fontWeight = FontWeight.Medium))
        }
    }
}

@Composable
private fun PlantupiaFirstSpaceArrival(onConnectDelivery: () -> Unit, onAddPlant: () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PlantupiaArrivalArtwork(light = true)
        Text("Your first plant", style = PlantupiaText.display)
        Text("Add a plant to begin its care history, or connect a Plantupia delivery.",
            style = PlantupiaText.body)
        PlantupiaActionRow(icon = com.nova.app.ui.icons.NovaIconAsset.Home,
            title = "Add your first plant", detail = null, onClick = onAddPlant, accent = true)
        PlantupiaActionRow(icon = com.nova.app.ui.icons.NovaIconAsset.Plants,
            title = "Connect a delivery", detail = "Review before connecting", onClick = onConnectDelivery)
    }
}

private fun eventLabel(kind: String): String = when (kind) {
    "care" -> "Care recorded"
    "task" -> "Care task scheduled"
    "issue" -> "Observation needs attention"
    "outcome" -> "Documented outcome"
    else -> "Observation recorded"
}

private fun evidenceLabel(kind: String): String = when (kind) {
    "measured" -> "Measurement"
    "reported" -> "Reported by someone else"
    "inferred" -> "Unverified inference"
    else -> "Direct observation"
}

@Composable
private fun BrandEyebrow(text: String) {
    Text(text, color = deepGreen, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
}

@Composable
private fun PlantupiaPanel(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = white,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
            content = content,
        )
    }
}
