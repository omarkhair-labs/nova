package com.nova.app.feature.plants

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nova.app.R
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nova.app.core.auth.NovaSessionStore
import com.nova.app.core.network.ApiResult
import com.nova.app.feature.plants.data.PlantupiaRepository
import com.nova.app.feature.plants.data.PlantupiaSpace
import com.nova.app.feature.plants.data.addPlantAccessExplanation
import com.nova.app.feature.plants.data.chooseWritableSpaceId
import com.nova.app.ui.icons.NovaIcon
import com.nova.app.ui.icons.NovaIconAsset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private val ink = Color(0xFF123B2E)
private val textMuted = Color(0xFF4A5A50)
private val paper = Color(0xFFFFFDF7)

/** A signed-in person can start a living space without admin provisioning. */
@Composable
fun PlantupiaSelfServiceForms(
    spaces: List<PlantupiaSpace>,
    repository: PlantupiaRepository,
    onCreated: () -> Unit,
    onRefreshSpaces: () -> Unit,
    onPlantCreated: (plantId: String, spaceId: String) -> Unit,
    preferredSpaceId: String? = null,
    accountId: Long = 0,
    enabled: Boolean = true,
    creationRequest: PlantupiaCreateMode? = null,
    showEmptyStartCard: Boolean = true,
    showInlineActions: Boolean = true,
    onSpaceCreated: (String) -> Unit = {},
    onRequestConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val loginGeneration = remember(context, repository) {
        NovaSessionStore(context).identity().generation
    }
    key(loginGeneration) {
        PlantupiaAccountSelfServiceForms(
            spaces, repository, onCreated, onRefreshSpaces, onPlantCreated,
            preferredSpaceId, accountId, enabled, creationRequest, showEmptyStartCard,
            showInlineActions, onSpaceCreated, onRequestConsumed,
        )
    }
}

@Composable
private fun PlantupiaAccountSelfServiceForms(
    spaces: List<PlantupiaSpace>,
    repository: PlantupiaRepository,
    onCreated: () -> Unit,
    onRefreshSpaces: () -> Unit,
    onPlantCreated: (plantId: String, spaceId: String) -> Unit,
    preferredSpaceId: String?,
    accountId: Long,
    enabled: Boolean,
    creationRequest: PlantupiaCreateMode?,
    showEmptyStartCard: Boolean,
    showInlineActions: Boolean,
    onSpaceCreated: (String) -> Unit,
    onRequestConsumed: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // Create → Home opens a real editor below the photo-led space hero.
    // Bring only its heading into view; avoid trying to scroll a long form in full.
    val creationEditorHeading = remember { BringIntoViewRequester() }
    val writableSpaces = spaces.filter { it.canAddPlant }
    // Only unfinished form text/selection survives Activity recreation. This
    // never restores a save, a URI permission or authority to write a space.
    var spaceChapter by rememberSaveable { mutableStateOf(0) }
    var plantChapter by rememberSaveable { mutableStateOf(0) }
    var spaceOpen by rememberSaveable { mutableStateOf(false) }
    var plantOpen by rememberSaveable { mutableStateOf(false) }
    var accessNotice by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var continueToPlant by rememberSaveable { mutableStateOf(false) }
    var returningToPlant by rememberSaveable { mutableStateOf(false) }
    var showIdentify by rememberSaveable { mutableStateOf(false) }
    var identifyAvailable by remember(repository) { mutableStateOf<Boolean?>(null) }
    var spaceEnvironment by rememberSaveable { mutableStateOf("") }
    var spaceTemplate by rememberSaveable { mutableStateOf("") }
    var spaceName by rememberSaveable { mutableStateOf("") }
    var spaceLocation by rememberSaveable { mutableStateOf("") }
    var spaceDescription by rememberSaveable { mutableStateOf("") }
    var plantName by rememberSaveable { mutableStateOf("") }
    var species by rememberSaveable { mutableStateOf("") }
    var selectedSpeciesKey by rememberSaveable { mutableStateOf<String?>(null) }
    var unknownPlantType by rememberSaveable { mutableStateOf(false) }
    var placement by rememberSaveable { mutableStateOf("") }
    var selectedSpaceId by rememberSaveable { mutableStateOf<String?>(null) }
    // The newly returned UUID is authorized, but may precede the refreshing list.
    var justCreatedSpace by remember { mutableStateOf<Pair<String, String>?>(null) }
    var spaceMenuOpen by remember { mutableStateOf(false) }
    var plantPhoto by remember { mutableStateOf<Uri?>(null) }
    var cameraOpen by remember { mutableStateOf(false) }
    val latestPhoto = rememberUpdatedState(plantPhoto)
    fun replacePhoto(photo: Uri?) {
        if (plantPhoto != photo) plantPhoto?.let { ownedCaptureFile(context.cacheDir, it)?.delete() }
        plantPhoto = photo
    }
    DisposableEffect(repository) {
        onDispose { latestPhoto.value?.let { ownedCaptureFile(context.cacheDir, it)?.delete() } }
    }
    LaunchedEffect(repository, enabled, plantOpen, showIdentify) {
        if (!enabled || !plantOpen || !showIdentify) return@LaunchedEffect
        val page = repository.speciesPage("", "")
        if (repository.isCurrentSession()) identifyAvailable =
            page is ApiResult.Success && page.value.photoIdentificationEnabled
    }
    LaunchedEffect(spaces, enabled) {
        // Restored selections must wait for the current authorized list. An
        // initial loading/failed response is not proof that a space was revoked.
        if (!enabled) return@LaunchedEffect
        if (writableSpaces.isNotEmpty()) accessNotice = false
        if (justCreatedSpace != null &&
            writableSpaces.any { it.id == justCreatedSpace?.first }
        ) {
            justCreatedSpace = null
        }
        // Do not keep a revoked/stale space selection. The only temporary
        // exception is the UUID from a just-successful createSpace response.
        if (selectedSpaceId != justCreatedSpace?.first &&
            writableSpaces.none { it.id == selectedSpaceId }
        ) {
            selectedSpaceId = writableSpaces.firstOrNull()?.id
        }
    }

    // On a Create → Home handoff open the real server-backed form, not a
    // separate mock composer. A first plant requires creating a space first.
    LaunchedEffect(creationRequest, enabled) {
        if (enabled) {
            val reference = PlantupiaCreateIntent.species.takeIf { creationRequest == PlantupiaCreateMode.ADD_PLANT }
            if (reference != null) {
                selectedSpeciesKey = reference.key
                species = reference.scientificName
                unknownPlantType = false
                plantChapter = 1
            }
            val form = if (creationRequest == PlantupiaCreateMode.ADD_PLANT && reference == null && spaces.isEmpty()) {
                PlantupiaCreationForm.PLANT
            } else creationRequest.creationForm(
                hasSpaces = writableSpaces.isNotEmpty(),
                hasVisibleSpaces = spaces.isNotEmpty(),
            )
            when (form) {
                PlantupiaCreationForm.SPACE -> {
                    continueToPlant = creationRequest == PlantupiaCreateMode.ADD_PLANT
                    spaceOpen = true
                    plantOpen = false
                    if (spaces.isEmpty() && spaceLocation.isBlank()) {
                        spaceLocation = PlantupiaOnboardingStore(context, accountId).locality
                    }
                    accessNotice = false
                    error = null
                    onRequestConsumed()
                }
                PlantupiaCreationForm.PLANT -> {
                    selectedSpaceId = chooseWritableSpaceId(
                        writableSpaces, preferredSpaceId, selectedSpaceId,
                        justCreatedSpace?.first,
                    )
                    plantOpen = true
                    spaceOpen = false
                    accessNotice = false
                    error = null
                    onRequestConsumed()
                }
                PlantupiaCreationForm.ACCESS -> {
                    // A space the person can see is not necessarily editable.
                    // Don't open a new-space form or bypass the API role gate.
                    accessNotice = true
                    spaceOpen = false
                    plantOpen = false
                    error = null
                    onRequestConsumed()
                }
                PlantupiaCreationForm.NONE -> Unit
            }
        }
    }

    LaunchedEffect(spaceOpen, plantOpen, accessNotice, enabled) {
        if (enabled && accessNotice && !spaceOpen && !plantOpen) {
            // Wait for the newly visible heading to enter composition/layout.
            withFrameNanos { }
            creationEditorHeading.bringIntoView()
        }
    }

    // A failed or loading API is not an empty account. Keep composable state
    // across reloads so a newly-created space can lead into its plant editor.
    if (!enabled) return

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (spaces.isEmpty() && !spaceOpen && !plantOpen) {
            if (showEmptyStartCard) Surface(color = paper, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("Start with your space", color = ink, fontSize = 22.sp)
                    Text(
                        "Home, balcony, office, or anywhere your plants live. Create a space, then add your plants.",
                        color = textMuted, fontSize = 13.sp,
                    )
                    Button(
                        onClick = { error = null; continueToPlant = false; spaceOpen = true },
                        colors = ButtonDefaults.buttonColors(containerColor = ink),
                    ) { Text("+ Create my space") }
                }
            }
        } else if (!spaceOpen && !plantOpen) {
            // Stack creation actions for 320dp screens and 2x system fonts.
            if (showInlineActions) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        error = null
                        accessNotice = false
                        selectedSpaceId = chooseWritableSpaceId(
                            writableSpaces, preferredSpaceId, selectedSpaceId, justCreatedSpace?.first,
                        )
                        plantOpen = true
                    },
                    enabled = writableSpaces.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ink),
                ) { Text("+ Add plant") }
                OutlinedButton(
                    onClick = { error = null; accessNotice = false; continueToPlant = false; spaceOpen = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("Add space", color = ink) }
            }
            if (writableSpaces.isEmpty() && (accessNotice || showInlineActions)) {
                Surface(
                    color = paper,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            if (spaces.any { !it.canAddPlantPermissionReported }) "Access not confirmed"
                            else "These spaces are read-only",
                            modifier = Modifier.bringIntoViewRequester(creationEditorHeading),
                            color = ink,
                            fontSize = 18.sp,
                        )
                        Text(addPlantAccessExplanation(spaces), color = textMuted, fontSize = 13.sp)
                        OutlinedButton(
                            onClick = {
                                error = null
                                onRefreshSpaces()
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text("Refresh access", color = ink) }
                        TextButton(onClick = {
                            accessNotice = false
                            continueToPlant = true
                            spaceOpen = true
                        }) { Text("Create my own space", color = ink) }
                    }
                }
            }
        }

        if (spaceOpen) {
            CreationChapter(
                section = "A place for life",
                step = spaceChapter,
                totalSteps = 2,
                title = if (spaceChapter == 0) "Add space" else "Space details",
                description = if (spaceChapter == 0) "Where will your plants grow?" else "Location and notes are optional.",
                artwork = null,
                busy = saving,
                onClose = {
                    spaceOpen = false
                    plantOpen = returningToPlant
                    returningToPlant = false
                    continueToPlant = false
                    error = null
                    spaceChapter = 0
                },
                onBack = if (spaceChapter > 0) ({ spaceChapter--; error = null }) else null,
            ) {
                if (spaceChapter == 0) {
                    PlantupiaPlaceOptionGrid(PlantupiaEnvironment.entries) { environment, modifier, stacked ->
                        SpaceOption(environment.label, spaceEnvironment == environment.key, modifier,
                            artwork = environment.artwork, horizontalArtwork = stacked) {
                            if (spaceEnvironment != environment.key) {
                                if (spaceName == spaceTemplate) spaceName = ""
                                spaceEnvironment = environment.key
                                spaceTemplate = ""
                            }
                        }
                    }
                    val templates = PlantupiaEnvironment.entries.firstOrNull { it.key == spaceEnvironment }?.templates
                    if (templates != null) {
                        Text("Choose a template", style = PlantupiaText.itemTitle)
                        PlantupiaPlaceOptionGrid(templates + customPlaceTemplate) { template, modifier, _ ->
                            SpaceOption(template.label, spaceTemplate == template.label, modifier, icon = template.icon) {
                                if (spaceTemplate != template.label) {
                                    spaceTemplate = template.label
                                    spaceName = if (template == customPlaceTemplate) "" else template.label
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = spaceName, onValueChange = { spaceName = it.take(140) },
                        label = { Text("Space name *") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), enabled = !saving,
                    )
                    Button(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        enabled = spaceName.isNotBlank() && !saving,
                        onClick = { spaceChapter = 1; error = null },
                        colors = ButtonDefaults.buttonColors(containerColor = ink),
                    ) { Text("Continue") }
                } else {
                    val environment = PlantupiaEnvironment.entries.firstOrNull { it.key == spaceEnvironment }
                    Surface(shape = PlantupiaShapes.card, color = PlantupiaColors.softSage,
                        modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            environment?.let {
                                Image(painterResource(it.artwork), null, Modifier.size(58.dp, 42.dp)
                                    .clip(PlantupiaShapes.badge), contentScale = ContentScale.Crop)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(spaceName, style = PlantupiaText.itemTitle)
                                environment?.let { Text(it.label, style = PlantupiaText.supporting) }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = spaceLocation, onValueChange = { spaceLocation = it.take(200) },
                        label = { Text("Location (optional)") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), enabled = !saving,
                    )
                    OutlinedTextField(
                        value = spaceDescription, onValueChange = { spaceDescription = it.take(1000) },
                        label = { Text("Light or care notes (optional)") },
                        modifier = Modifier.fillMaxWidth(), enabled = !saving,
                    )
                    val saveSpace: (Boolean) -> Unit = { addPlant ->
                        val submittedName = spaceName
                        val submittedDescription = spaceDescription
                        val submittedLocation = spaceLocation
                        val submittedEnvironment = spaceEnvironment
                        saving = true
                        error = null
                        // This transition closes the space window and may open the saved plant draft.
                        scope.launch(Dispatchers.Main.immediate) {
                            val result = repository.createSpace(submittedName, submittedDescription, submittedLocation, submittedEnvironment)
                            if (!repository.isCurrentSession()) return@launch
                            when (result) {
                                is ApiResult.Failure -> error = result.message
                                is ApiResult.Success -> {
                                    selectedSpaceId = result.value
                                    justCreatedSpace = result.value to submittedName.trim()
                                    spaceOpen = false
                                    plantOpen = addPlant
                                    spaceChapter = 0
                                    if (addPlant) plantChapter = if (signatureTypeChosen(selectedSpeciesKey, unknownPlantType)) 1 else 0
                                    returningToPlant = false
                                    continueToPlant = false
                                    spaceEnvironment = ""
                                    spaceTemplate = ""
                                    spaceName = ""
                                    spaceLocation = ""
                                    spaceDescription = ""
                                    onSpaceCreated(result.value)
                                    onCreated()
                                }
                            }
                            saving = false
                        }
                    }
                    Button(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        enabled = !saving && spaceName.isNotBlank(),
                        onClick = { saveSpace(continueToPlant) },
                        colors = ButtonDefaults.buttonColors(containerColor = ink),
                    ) { Text(when {
                        saving -> "Saving…"
                        continueToPlant -> "Create space & continue"
                        else -> "Create space"
                    }) }
                    if (!continueToPlant) TextButton(
                        enabled = !saving && spaceName.isNotBlank(),
                        onClick = { saveSpace(true) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text("Create space and add a plant", color = ink) }
                }
                error?.let { Text(it, color = Color(0xFF9A4A31), fontSize = 13.sp) }
            }
        }

        if (plantOpen) {
            val typeChosen = signatureTypeChosen(selectedSpeciesKey, unknownPlantType)
            val currentChapter = if (!typeChosen) 0 else plantChapter
            val spaceLabel = writableSpaces.firstOrNull { it.id == selectedSpaceId }?.name
                ?: justCreatedSpace?.takeIf { it.first == selectedSpaceId }?.second
            CreationChapter(
                section = "A living specimen",
                step = currentChapter,
                totalSteps = 3,
                title = when (currentChapter) {
                    0 -> "Add plant"
                    1 -> "A name and a place"
                    else -> "Its first record"
                },
                description = when (currentChapter) {
                    0 -> "Find a species by name or start with a photo."
                    1 -> "Give it a name and choose its place."
                    else -> "Review the private plant you are about to add."
                },
                artwork = null,
                busy = saving,
                onClose = { cameraOpen = false; plantOpen = false; error = null; plantChapter = 0 },
                onBack = if (currentChapter > 0) ({ plantChapter = currentChapter - 1; error = null }) else null,
            ) {
                if (currentChapter == 0) {
                    PlantupiaActionRow(icon = NovaIconAsset.Photo,
                        title = if (showIdentify) "Hide photo options" else "Identify from a photo",
                        enabled = !saving, onClick = { showIdentify = !showIdentify })
                    if (showIdentify) PlantupiaCreationPhotograph(plantPhoto, saving, { cameraOpen = true }) {
                        replacePhoto(null)
                    }
                    if (showIdentify && identifyAvailable == false && writableSpaces.none { it.photoIdentificationEnabled }) {
                        Text("Photo identification is unavailable. You can keep the photo and choose a species by name.",
                            style = PlantupiaText.supporting)
                    }
                    val whole = plantPhoto
                    if (showIdentify && whole != null && (identifyAvailable == true || writableSpaces.any { it.photoIdentificationEnabled })) {
                        key(whole) {
                            PlantupiaPhotoIdentification(repository, whole) { key, name ->
                                selectedSpeciesKey = key
                                species = name
                                unknownPlantType = false
                                plantChapter = 1
                            }
                        }
                    }
                    HorizontalDivider(color = PlantupiaColors.border)
                    PlantupiaSpeciesPicker(
                        repository = repository,
                        selectedKey = selectedSpeciesKey,
                        selectedName = species,
                        unknownMode = unknownPlantType,
                        enabled = !saving,
                        onSelected = { key, scientificName ->
                            selectedSpeciesKey = key
                            species = scientificName
                            unknownPlantType = false
                            plantChapter = 1
                        },
                        onUnknown = {
                            selectedSpeciesKey = null
                            species = ""
                            unknownPlantType = true
                            plantChapter = 1
                        },
                        onBrowse = {
                            selectedSpeciesKey = null
                            unknownPlantType = false
                            species = ""
                            plantChapter = 0
                        },
                    )
                    if (typeChosen) Button(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        enabled = !saving, onClick = { plantChapter = 1 },
                        colors = ButtonDefaults.buttonColors(containerColor = ink),
                    ) { Text("Continue") }
                } else if (currentChapter == 1) {
                    Text(if (unknownPlantType) "Type not confirmed" else species, style = PlantupiaText.supporting)
                    Text("Place", style = PlantupiaText.sectionLabel)
                    PlantupiaActionRow(
                        icon = com.nova.app.ui.icons.NovaIconAsset.Home,
                        title = spaceLabel ?: "Choose a space",
                        enabled = !saving,
                        onClick = { spaceMenuOpen = !spaceMenuOpen },
                    )
                    if (spaceMenuOpen) {
                        Column(
                            Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
                        ) {
                            writableSpaces.forEach { space ->
                                HorizontalDivider(color = PlantupiaColors.border)
                                TextButton(
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    enabled = !saving,
                                    onClick = {
                                        selectedSpaceId = space.id
                                        justCreatedSpace = null
                                        spaceMenuOpen = false
                                    },
                                ) { Text(space.name, style = PlantupiaText.itemTitle) }
                            }
                        }
                    }
                    TextButton(enabled = !saving, onClick = {
                        continueToPlant = true
                        returningToPlant = true
                        if (spaceLocation.isBlank()) spaceLocation = PlantupiaOnboardingStore(context, accountId).locality
                        spaceChapter = 0
                        error = null
                        plantOpen = false
                        spaceOpen = true
                    }) { Text("Create a new space", color = ink) }
                    OutlinedTextField(
                        value = plantName, onValueChange = { plantName = it.take(120) },
                        label = { Text("Plant name *") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), enabled = !saving,
                    )
                    if (unknownPlantType) {
                        OutlinedTextField(
                            value = species, onValueChange = { species = it.take(180) },
                            label = { Text("Type you suspect (optional, not verified)") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(), enabled = !saving,
                        )
                    }
                    OutlinedTextField(
                        value = placement, onValueChange = { placement = it.take(180) },
                        label = { Text("Placement within the space") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), enabled = !saving,
                    )
                    Button(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        enabled = !saving && plantName.isNotBlank() && spaceLabel != null,
                        onClick = { plantChapter = 2; error = null },
                        colors = ButtonDefaults.buttonColors(containerColor = ink),
                    ) { Text("Continue") }
                } else {
                    Text(plantName, style = PlantupiaText.pageHeading)
                    Text(spaceLabel ?: "Space access needs to be refreshed", style = PlantupiaText.supporting)
                    Text(if (unknownPlantType) "Type not confirmed" else species, style = PlantupiaText.supporting)
                    PlantupiaCreationPhotograph(plantPhoto, saving, { cameraOpen = true }) {
                        replacePhoto(null)
                    }
                    Button(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        enabled = !saving && plantName.isNotBlank() && spaceLabel != null && typeChosen,
                        onClick = {
                            val targetSpace = selectedSpaceId ?: return@Button
                            val submittedName = plantName
                            val submittedSpecies = species
                            val submittedSpeciesKey = selectedSpeciesKey
                            val submittedPlacement = placement
                            val submittedPhoto = plantPhoto
                            saving = true
                            error = null
                            scope.launch(Dispatchers.Main.immediate) {
                                val result = repository.createPlant(
                                    targetSpace, submittedName, submittedSpecies, submittedPlacement, submittedPhoto,
                                    selectedSpeciesKey = submittedSpeciesKey,
                                )
                                if (!repository.isCurrentSession()) return@launch
                                when (result) {
                                    is ApiResult.Failure -> error = result.message
                                    is ApiResult.Success -> {
                                        plantName = ""
                                        species = ""
                                        selectedSpeciesKey = null
                                        unknownPlantType = false
                                        placement = ""
                                        replacePhoto(null)
                                        cameraOpen = false
                                        plantOpen = false
                                        plantChapter = 0
                                        onPlantCreated(result.value, targetSpace)
                                    }
                                }
                                saving = false
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ink),
                    ) { Text(if (saving) "Saving…" else "Add plant") }
                }
                error?.let { Text(it, color = Color(0xFF9A4A31), fontSize = 13.sp) }
            }
        }

        if (plantOpen && cameraOpen) {
            PlantupiaCaptureStudio(
                plantName = plantName.ifBlank { "New plant" }, basicOnly = true,
                onClose = { cameraOpen = false },
                onCapture = { photo ->
                    val accepted = repository.isCurrentSession() && plantOpen && cameraOpen && !saving
                    if (accepted) {
                        replacePhoto(photo)
                        cameraOpen = false
                    }
                    accepted
                },
            )
        }
        if (!spaceOpen && !plantOpen) error?.let { Text(it, color = Color(0xFF9A4A31), fontSize = 12.sp) }
    }
}


@Composable
internal fun <T> PlantupiaPlaceOptionGrid(
    options: List<T>,
    option: @Composable (T, Modifier, Boolean) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 258.dp && LocalDensity.current.fontScale < 1.5f) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            options.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { entry -> option(entry, Modifier.weight(1f), columns == 1) }
                    if (row.size < columns) Box(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
internal fun SpaceOption(
    label: String,
    selected: Boolean,
    modifier: Modifier,
    artwork: Int? = null,
    icon: Int = NovaIconAsset.Home.drawableRes,
    multiple: Boolean = false,
    horizontalArtwork: Boolean = false,
    choose: () -> Unit,
) {
    val selection = if (multiple) modifier.toggleable(value = selected, role = Role.Checkbox) { choose() }
                    else modifier.selectable(selected = selected, role = Role.RadioButton, onClick = choose)
    Surface(
        modifier = selection,
        shape = PlantupiaShapes.inset,
        color = if (selected) PlantupiaColors.softSage else PlantupiaColors.cream,
        border = BorderStroke(1.dp, if (selected) ink else PlantupiaColors.border),
    ) {
        if (artwork != null && horizontalArtwork) {
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Image(painterResource(artwork), null, Modifier.size(78.dp, 51.dp).clip(PlantupiaShapes.badge),
                    contentScale = ContentScale.Crop)
                Text(label, style = PlantupiaText.itemTitle, modifier = Modifier.weight(1f))
                if (selected) NovaIcon(NovaIconAsset.Check, null, Modifier.size(18.dp), tint = ink)
            }
        } else if (artwork != null) {
            Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Image(painterResource(artwork), null,
                    Modifier.fillMaxWidth().height(70.dp).clip(PlantupiaShapes.badge), contentScale = ContentScale.Crop)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (selected) NovaIcon(NovaIconAsset.Check, null, Modifier.size(15.dp), tint = ink)
                    Text(label, style = PlantupiaText.itemTitle)
                }
            }
        } else {
            Row(Modifier.heightIn(min = 54.dp).padding(horizontal = 8.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                androidx.compose.material3.Icon(painterResource(icon), null, Modifier.size(22.dp), tint = ink)
                Text(label, style = PlantupiaText.supporting, color = ink)
            }
        }
    }
}

/** A real photo starts the specimen's identity; it never pretends to identify a species. */
@Composable
private fun PlantupiaCreationPhotograph(
    photo: Uri?,
    busy: Boolean,
    openCamera: () -> Unit,
    remove: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (photo != null) {
            AsyncImage(model = photo, contentDescription = "Selected plant photo",
                modifier = Modifier.fillMaxWidth().height(218.dp).clip(PlantupiaShapes.card)
                    .background(PlantupiaColors.softSage),
                contentScale = ContentScale.Fit)
            Text("Private photograph", style = PlantupiaText.supporting)
        } else {
            Surface(color = PlantupiaColors.softSage, shape = PlantupiaShapes.card,
                modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Canvas(Modifier.size(54.dp)) {
                        val stroke = 1.8.dp.toPx()
                        val inset = size.width * .18f
                        val leg = size.width * .2f
                        val right = size.width - inset
                        val bottom = size.height - inset
                        val corners = listOf(
                            Offset(inset, inset) to Offset(1f, 1f),
                            Offset(right, inset) to Offset(-1f, 1f),
                            Offset(inset, bottom) to Offset(1f, -1f),
                            Offset(right, bottom) to Offset(-1f, -1f),
                        )
                        for ((point, direction) in corners) {
                            drawLine(ink, point, point + Offset(direction.x * leg, 0f), stroke)
                            drawLine(ink, point, point + Offset(0f, direction.y * leg), stroke)
                        }
                        drawCircle(ink, size.width * .14f, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                    }
                    Text("Meet your plant", style = PlantupiaText.editorialHeading)
                    Text("Capture its actual appearance, or continue without a photo.", style = PlantupiaText.supporting)
                }
            }
        }
        Button(enabled = !busy, onClick = openCamera,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ink)) {
            Text(if (photo == null) "Add plant photo" else "Change plant photo")
        }
        if (photo != null) TextButton(onClick = remove, enabled = !busy) {
            Text("Remove photo", color = textMuted)
        }
    }
}

/** An authored, full-screen creation chapter, not a new route or separate data owner. */
@Composable
private fun CreationChapter(
    section: String,
    step: Int,
    totalSteps: Int,
    title: String,
    description: String,
    artwork: Int?,
    busy: Boolean,
    onClose: () -> Unit,
    onBack: (() -> Unit)?,
    content: @Composable () -> Unit,
) {
    Dialog(
        onDismissRequest = { if (!busy) (onBack ?: onClose)() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
            dismissOnBackPress = !busy,
        ),
    ) {
        Surface(color = paper, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    if (onBack != null) TextButton(enabled = !busy, onClick = onBack) { Text("Back", color = ink) }
                    TextButton(enabled = !busy, onClick = onClose) { Text("Cancel", color = ink) }
                }
                key(section, step) {
                    Column(
                        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        CreationFrontispiece(section, step, totalSteps, title, description, artwork)
                        content()
                    }
                }
            }
        }
    }
}

@Composable
private fun CreationFrontispiece(
    section: String,
    step: Int,
    totalSteps: Int,
    title: String,
    description: String,
    artwork: Int?,
) {
    val tint = PlantupiaColors.forest
    Text(section, style = PlantupiaText.sectionLabel)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(totalSteps) { position ->
            Canvas(Modifier.weight(1f).height(3.dp)) {
                val shade = when {
                    position == step -> tint
                    position < step -> PlantupiaColors.mutedSage
                    else -> PlantupiaColors.border
                }
                drawLine(shade, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), size.height)
            }
        }
    }
    Text("Step ${step + 1} of $totalSteps", style = PlantupiaText.supporting)
    val typeset: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, style = PlantupiaText.display)
            Text(description, style = PlantupiaText.body)
        }
    }
    if (artwork != null) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val painter = painterResource(artwork)
            if (maxWidth / LocalDensity.current.fontScale >= 305.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(15.dp)) {
                    typeset(Modifier.weight(1f))
                    Box(Modifier.size(112.dp, 132.dp).background(PlantupiaColors.softSage), contentAlignment = Alignment.Center) {
                        Image(painter, contentDescription = null, modifier = Modifier.padding(8.dp).fillMaxSize(),
                            contentScale = ContentScale.Fit)
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    typeset(Modifier.fillMaxWidth())
                    Image(painter, contentDescription = null,
                        modifier = Modifier.fillMaxWidth().height(92.dp).background(PlantupiaColors.softSage),
                        contentScale = ContentScale.Fit)
                }
            }
        }
    } else typeset(Modifier.fillMaxWidth())
    HorizontalDivider(color = PlantupiaColors.border)
}
