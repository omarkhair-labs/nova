@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.nova.app.feature.plants

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nova.app.core.network.ApiResult
import com.nova.app.feature.plants.data.PlantupiaPlant
import com.nova.app.feature.plants.data.PlantupiaRepository
import com.nova.app.ui.components.NovaBottomBar
import com.nova.app.ui.components.NovaIconButton
import com.nova.app.ui.components.NovaTab
import com.nova.app.ui.icons.NovaIcon
import com.nova.app.ui.icons.NovaIconAsset

@Composable
internal fun PlantupiaHealthRoute(
    accountId: Long,
    identifyRequested: Boolean,
    onIdentifyRequestHandled: () -> Unit,
    onToday: () -> Unit,
    onCreate: () -> Unit,
    onProfile: () -> Unit,
    onAsk: () -> Unit,
    onBrowseLibrary: () -> Unit,
    onSpecies: (String) -> Unit,
) {
    val context = LocalContext.current
    val repository = remember(accountId, context) { PlantupiaRepository(context.applicationContext) }
    var identify by rememberSaveable(accountId) { mutableStateOf(false) }
    var showPlants by rememberSaveable(accountId) { mutableStateOf(false) }
    var part by rememberSaveable(accountId) { mutableStateOf("") }
    var selectedIssue by rememberSaveable(accountId) { mutableStateOf("") }
    var capture by remember { mutableStateOf(false) }
    var whole by remember { mutableStateOf<Uri?>(null) }
    var identificationAvailable by remember { mutableStateOf<Boolean?>(null) }
    var availabilityError by remember { mutableStateOf<String?>(null) }
    var retryAvailability by remember { mutableIntStateOf(0) }

    LaunchedEffect(identifyRequested) {
        if (identifyRequested) {
            identify = true
            onIdentifyRequestHandled()
        }
    }
    LaunchedEffect(identify, retryAvailability) {
        if (!identify) return@LaunchedEffect
        availabilityError = null
        identificationAvailable = null
        when (val result = repository.speciesPage("", "", 0)) {
            is ApiResult.Success -> if (repository.isCurrentSession()) {
                identificationAvailable = result.value.photoIdentificationEnabled
            }
            is ApiResult.Failure -> if (repository.isCurrentSession()) availabilityError = result.message
        }
    }
    DisposableEffect(whole) {
        val file = whole?.let { ownedCaptureFile(context.cacheDir, it) }
        onDispose { file?.delete() }
    }
    if (capture) PlantupiaCaptureStudio(
        plantName = "Whole plant",
        onClose = { capture = false },
        onCapture = { uri ->
            if (!repository.isCurrentSession()) false else {
                whole = uri
                capture = false
                true
            }
        },
    )

    Scaffold(
        containerColor = PlantupiaColors.cream,
        bottomBar = { NovaBottomBar(NovaTab.Health, onToday, {}, onCreate, onProfile) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).statusBarsPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Plant health", style = PlantupiaText.pageHeading, modifier = Modifier.weight(1f).semantics { heading() })
                NovaIconButton(NovaIconAsset.Profile, "Open your profile", onProfile, size = 48.dp, contentColor = PlantupiaColors.forest)
            }
            PlantupiaActionRow(
                icon = NovaIconAsset.Search,
                title = if (identify) "Close photo identification" else "Identify plant",
                detail = if (identify) null else "Photograph the whole plant and a closer detail",
                onClick = { identify = !identify; if (!identify) whole = null },
            )
            if (identify) {
                val failure = availabilityError
                when {
                    failure != null -> {
                        Text(failure, style = PlantupiaText.supporting)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton(onClick = { retryAvailability++ }) { Text("Try again") }
                            TextButton(onClick = onBrowseLibrary) { Text("Browse the botanical library") }
                        }
                    }
                    identificationAvailable == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    identificationAvailable == false -> {
                        Text("Photo identification is currently unavailable.", style = PlantupiaText.body)
                        TextButton(onClick = onBrowseLibrary) { Text("Browse the botanical library") }
                    }
                    else -> {
                        Text("Start with the whole plant, then photograph a leaf or flower. You choose when to submit both photos for comparison.", style = PlantupiaText.body)
                        val photo = whole
                        if (photo != null) AsyncImage(
                            model = photo, contentDescription = "Whole plant photograph",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(165.dp).clip(PlantupiaShapes.inset),
                        )
                        OutlinedButton(onClick = { capture = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(if (photo == null) "Photograph the whole plant" else "Replace whole plant photo")
                        }
                        if (photo != null) key(photo) {
                            PlantupiaPhotoIdentification(repository, photo, selectionLabel = "View species profile") { species, _ -> onSpecies(species) }
                        }
                    }
                }
            }
            PlantupiaActionRow(
                icon = NovaIconAsset.Plants,
                title = if (showPlants) "Close plant list" else "Investigate one of my plants",
                detail = if (showPlants) null else "Open its care, observations and photo history",
                onClick = { showPlants = !showPlants },
            )
            if (showPlants) HealthPlantList(accountId, repository)
            HorizontalDivider(color = PlantupiaColors.border)
            Text("Explore visible symptoms", style = PlantupiaText.editorialHeading, modifier = Modifier.semantics { heading() })
            Text("Choose where you see a change. The entries show possible causes and details you can compare.", style = PlantupiaText.body)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf("", "Leaves", "Stems", "Flowers", "Roots", "Soil").forEach { label ->
                    FilterChip(selected = part == label, onClick = { part = label; selectedIssue = "" },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = PlantupiaColors.softSage),
                        label = { Text(label.ifBlank { "All" }) })
                }
            }
            plantHealthReferences.filter { part.isBlank() || part in it.parts }.forEach { issue ->
                HealthIssueRow(issue, expanded = selectedIssue == issue.name) {
                    selectedIssue = if (selectedIssue == issue.name) "" else issue.name
                }
                if (selectedIssue == issue.name) {
                    issue.photo?.let { photo ->
                        PlantupiaBotanicalImage(photo, issue.photoCaption,
                            modifier = Modifier.fillMaxWidth().height(205.dp).clip(PlantupiaShapes.inset))
                        Text("${issue.photoCaption} · ${photo.attribution}", style = PlantupiaText.supporting)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BotanicalSourceLink("Photograph source", photo.sourceUrl)
                            BotanicalSourceLink("Image license", photo.licenseUrl)
                        }
                    }
                    Text(issue.lookFor, style = PlantupiaText.body)
                    BotanicalSourceLink(issue.sourceName, issue.source)
                }
            }
            HorizontalDivider(color = PlantupiaColors.border)
            TextButton(onClick = onAsk, modifier = Modifier.heightIn(min = 48.dp)) { Text("Open Plantupia assistant") }
        }
    }
}

@Composable
private fun HealthIssueRow(issue: PlantHealthReference, expanded: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
        color = if (expanded) PlantupiaColors.softSage else PlantupiaColors.cream,
        shape = PlantupiaShapes.inset,
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(64.dp).clip(PlantupiaShapes.inset),
                contentAlignment = Alignment.Center,
            ) {
                NovaIcon(NovaIconAsset.Info, null, Modifier.size(24.dp), tint = PlantupiaColors.forest)
                issue.photo?.let { photo ->
                    PlantupiaBotanicalImage(photo, null, Modifier.matchParentSize(), thumbnail = true)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(issue.name, style = PlantupiaText.itemTitle)
                Text(issue.sign, style = PlantupiaText.supporting)
            }
            Text(if (expanded) "−" else "+", style = PlantupiaText.itemTitle)
        }
    }
    HorizontalDivider(color = PlantupiaColors.border)
}

@Composable
private fun HealthPlantList(accountId: Long, repository: PlantupiaRepository) {
    var plants by remember { mutableStateOf<List<PlantupiaPlant>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var limit by remember { mutableIntStateOf(6) }
    LaunchedEffect(repository, retry) {
        error = null
        when (val result = repository.plants()) {
            is ApiResult.Failure -> if (repository.isCurrentSession()) error = result.message
            is ApiResult.Success -> if (repository.isCurrentSession()) plants = result.value.filter { it.active }
        }
    }
    val available = plants
    when {
        error != null -> {
            Text(error.orEmpty(), style = PlantupiaText.supporting)
            TextButton(onClick = { retry++ }) { Text("Try again") }
        }
        available == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        available.isEmpty() -> Text("Add your first plant to keep a personal record of its health.", style = PlantupiaText.supporting)
        else -> {
            available.take(limit).forEach { plant ->
                TextButton(onClick = { PlantupiaPlantOpenSignal.open(accountId, plant.id, PlantupiaDetailChapter.CARE) }) {
                    Text(plant.name)
                }
            }
            if (available.size > limit) TextButton(onClick = { limit += 6 }) { Text("More plants") }
        }
    }
}
