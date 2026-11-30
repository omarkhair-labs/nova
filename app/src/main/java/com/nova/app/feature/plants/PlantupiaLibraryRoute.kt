@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.nova.app.feature.plants

import android.content.SharedPreferences

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.nova.app.core.network.ApiResult
import com.nova.app.feature.plants.data.PlantupiaLibrarySpecies
import com.nova.app.feature.plants.data.PlantupiaBotanicalPhoto
import com.nova.app.feature.plants.data.PlantupiaRepository
import com.nova.app.feature.plants.data.PlantupiaSpeciesProfile
import com.nova.app.ui.components.NovaBackButton
import com.nova.app.ui.components.NovaIconButton
import com.nova.app.ui.components.NovaBottomBar
import com.nova.app.ui.components.NovaTab
import com.nova.app.ui.icons.NovaIcon
import com.nova.app.ui.icons.NovaIconAsset
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private val categories = linkedMapOf(
    "indoor" to "Indoor plants", "outdoor" to "Outdoor plants", "succulents" to "Succulents",
    "cacti" to "Cacti", "flowering" to "Flowering plants", "trees" to "Trees",
    "herbs" to "Herbs", "climbers" to "Climbers", "ferns" to "Ferns",
    "edible" to "Edible plants", "tropical" to "Tropical plants",
)
private val referenceFields = mapOf(
    "native_range" to "Native range", "lifeform" to "Growth form", "climate" to "Climate",
    "common_name" to "Common name", "habitat" to "Habitat", "growth" to "Growth",
    "light" to "Light", "water" to "Water", "soil" to "Soil", "temperature" to "Temperature",
    "humidity" to "Humidity", "toxicity" to "Toxicity", "propagation" to "Propagation",
    "pests" to "Pests", "diseases" to "Diseases", "seasonal_care" to "Seasonal care",
)

@Composable
internal fun PlantupiaLibraryRoute(
    accountId: Long,
    onToday: () -> Unit,
    onCreate: () -> Unit,
    onProfile: () -> Unit,
    onSpecies: (String) -> Unit,
) {
    val context = LocalContext.current
    val repository = remember(context, accountId) { PlantupiaRepository(context.applicationContext) }
    val focus = LocalFocusManager.current
    val preferences = remember(context) { context.getSharedPreferences("plantupia_species_history", 0) }
    val accountKey = accountId.toString()
    var recent by remember(accountId) { mutableStateOf(readRecentSpecies(preferences, accountKey)) }
    DisposableEffect(preferences, accountKey) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { source, key ->
            if (key == accountKey) recent = readRecentSpecies(source, accountKey)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val preferredCollections = remember(context, accountId) { PlantupiaOnboardingStore(context, accountId).settings }
    var query by rememberSaveable(accountId) { mutableStateOf("") }
    var category by rememberSaveable(accountId) { mutableStateOf("") }
    var filtersOpen by rememberSaveable(accountId) { mutableStateOf(false) }
    var global by rememberSaveable(accountId) { mutableStateOf(false) }
    var globalAvailable by rememberSaveable(accountId) { mutableStateOf(false) }
    var collectionCovers by remember(accountId) { mutableStateOf(emptyMap<String, PlantupiaBotanicalPhoto>()) }
    var retry by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf(emptyList<PlantupiaLibrarySpecies>()) }
    var offset by remember { mutableStateOf<Int?>(null) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var request by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    suspend fun load(page: Int = 0, after: String? = null) {
        loading = true
        error = null
        when (val result = repository.speciesPage(query, category, page, after, global)) {
            is ApiResult.Failure -> if (repository.isCurrentSession()) {
                if (after != null && result.statusCode == 400) {
                    retry++
                    return
                }
                error = result.message
            }
            is ApiResult.Success -> if (repository.isCurrentSession()) {
                entries = (entries + result.value.species).distinctBy { it.key }
                offset = result.value.nextOffset
                cursor = result.value.nextCursor
                if (!global) globalAvailable = result.value.globalTaxonomyAvailable
                if (result.value.collectionCovers.isNotEmpty()) collectionCovers = result.value.collectionCovers
            }
        }
        loading = false
    }

    LaunchedEffect(accountId, query, category, global, retry) {
        request?.cancel()
        entries = emptyList()
        offset = null
        cursor = null
        error = null
        loading = true
        if (global && query.trim().length < 3) {
            loading = false
            return@LaunchedEffect
        }
        if (query.isNotBlank()) delay(300)
        load()
    }
    DisposableEffect(Unit) { onDispose { request?.cancel() } }

    Scaffold(
        containerColor = PlantupiaColors.cream,
        bottomBar = { NovaBottomBar(NovaTab.Library, onToday, {}, onCreate, onProfile) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).statusBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Botanical library", style = PlantupiaText.pageHeading, modifier = Modifier.weight(1f).semantics { heading() })
                    NovaIconButton(NovaIconAsset.Profile, "Open your profile", onProfile, size = 48.dp, contentColor = PlantupiaColors.forest)
                }
            }
            if (globalAvailable) item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !global, onClick = { global = false }, label = { Text("Illustrated library") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = PlantupiaColors.softSage))
                    FilterChip(selected = global, onClick = { global = true }, label = { Text("All taxonomy") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = PlantupiaColors.softSage),
                        modifier = Modifier.testTag("botanical-global-scope"))
                }
            }
            item {
                OutlinedTextField(
                    value = query, onValueChange = { query = it.take(80) },
                    label = { Text("Search by plant name") },
                    singleLine = true, modifier = Modifier.fillMaxWidth().testTag("botanical-search"),
                    shape = PlantupiaShapes.inset,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    leadingIcon = { NovaIcon(NovaIconAsset.Search, null, Modifier.size(20.dp), tint = PlantupiaColors.forest) },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                            NovaIcon(NovaIconAsset.Close, "Clear search", Modifier.size(20.dp), tint = PlantupiaColors.forest)
                        }
                    },
                )
            }
            if (!global) item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { filtersOpen = !filtersOpen }) {
                        Text(if (filtersOpen) "Hide categories" else categories[category] ?: "Plant categories")
                    }
                    if (category.isNotBlank()) TextButton(onClick = { category = ""; filtersOpen = false }) {
                        Text("Clear category")
                    }
                }
                if (filtersOpen) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (mapOf("" to "All plants") + categories).forEach { (key, label) ->
                        FilterChip(selected = category == key, onClick = { category = key; filtersOpen = false },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = PlantupiaColors.softSage))
                    }
                }
            }
            if (!global && query.isBlank() && category.isBlank() && !filtersOpen && error == null) {
                item {
                    Text("Explore by collection", style = PlantupiaText.editorialHeading, modifier = Modifier.semantics { heading() })
                    val collections = categories.entries.sortedByDescending { it.key in preferredCollections }
                    Row(Modifier.fillMaxWidth().padding(top = 9.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        collections.take(2).forEach { (key, name) ->
                            CollectionTile(name, collectionCovers[key], Modifier.weight(1f), large = true) { category = key }
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
                        items(collections.drop(2), key = { it.key }) { (key, name) ->
                            CollectionTile(name, collectionCovers[key], Modifier.width(136.dp)) { category = key }
                        }
                    }
                }
                if (recent.length() > 0) item {
                    Text("Recently explored", style = PlantupiaText.itemTitle)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (i in 0 until recent.length()) {
                            val item = recent.optJSONObject(i) ?: continue
                            val key = item.optString("key")
                            if (key.isNotBlank()) AssistChip(
                                onClick = { onSpecies(key) },
                                label = { Text(item.optString("name")) },
                            )
                        }
                    }
                }
            }
            if (entries.isNotEmpty()) item {
                Text(if (global) "Taxonomy results" else categories[category] ?: "Species",
                    style = PlantupiaText.editorialHeading, modifier = Modifier.semantics { heading() })
            }
            items(entries, key = { it.key }) { species ->
                SpeciesLibraryRow(species) { onSpecies(species.key) }
                HorizontalDivider(color = PlantupiaColors.border)
            }
            when {
                loading -> item {
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = PlantupiaColors.forest)
                    Text(if (query.isBlank()) "Loading the library…" else "Searching plant names…",
                        style = PlantupiaText.supporting, modifier = Modifier.padding(top = 8.dp))
                }
                error != null -> item {
                    Text(error.orEmpty(), style = PlantupiaText.supporting)
                    TextButton(onClick = {
                        if (entries.isEmpty()) retry++ else request = scope.launch { load(offset ?: 0, cursor) }
                    }) { Text("Try again") }
                }
                entries.isEmpty() -> item {
                    val message = when {
                        global && query.trim().length < 3 -> "Enter at least three characters of a scientific or common name."
                        !global && query.isBlank() && category.isBlank() -> "The library has no published entries yet."
                        else -> "No plants match this search."
                    }
                    Text(message, style = PlantupiaText.body)
                    if (query.isNotBlank() && !global && globalAvailable) {
                        TextButton(onClick = { global = true }) { Text("Search all taxonomy") }
                    }
                }
                offset != null || cursor != null -> item {
                    TextButton(onClick = {
                        request = scope.launch { load(offset ?: 0, cursor) }
                    }) { Text("Load more plants") }
                }
            }
        }
    }
}

@Composable
private fun SpeciesLibraryRow(species: PlantupiaLibrarySpecies, open: () -> Unit) {
    Surface(
        onClick = open,
        modifier = Modifier.fillMaxWidth().heightIn(min = 74.dp).testTag("botanical-species-${species.key}"),
        color = PlantupiaColors.cream, contentColor = PlantupiaColors.forestText,
    ) {
        Row(
            Modifier.padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SpeciesImage(species, true, Modifier.size(72.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(species.displayName(), style = PlantupiaText.itemTitle)
                if (species.displayName() != species.scientificName) {
                    Text(species.scientificName, style = PlantupiaText.supporting.copy(fontStyle = FontStyle.Italic))
                }
                if (species.reviewedGuideAvailable) Text("Reviewed care guide", style = PlantupiaText.supporting)
            }
            Text("›", style = PlantupiaText.itemTitle)
        }
    }
}

@Composable
private fun CollectionTile(
    label: String,
    photo: PlantupiaBotanicalPhoto?,
    modifier: Modifier,
    large: Boolean = false,
    open: () -> Unit,
) {
    Surface(onClick = open, color = PlantupiaColors.paper, shape = PlantupiaShapes.inset, modifier = modifier) {
        Column {
            Box(Modifier.fillMaxWidth().height(if (large) 112.dp else 78.dp), contentAlignment = Alignment.Center) {
                if (photo == null) NovaIcon(NovaIconAsset.Plants, null, Modifier.size(29.dp), tint = PlantupiaColors.forest)
                else PlantupiaBotanicalImage(photo, null, Modifier.matchParentSize(), thumbnail = true)
            }
            Text(label, style = if (large) PlantupiaText.itemTitle else PlantupiaText.supporting,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp))
        }
    }
}

@Composable
private fun SpeciesImage(species: PlantupiaLibrarySpecies, thumbnail: Boolean, modifier: Modifier) {
    val photo = species.photo
    var loaded by remember(photo) { mutableStateOf(false) }
    Surface(modifier = modifier.clip(PlantupiaShapes.inset), color = PlantupiaColors.paper) {
        Box(contentAlignment = Alignment.Center) {
            if (!loaded) {
                if (thumbnail) NovaIcon(NovaIconAsset.Plants, null, Modifier.size(25.dp), tint = PlantupiaColors.forest)
                else Text("Photograph unavailable", style = PlantupiaText.supporting)
            }
            if (photo != null) PlantupiaBotanicalImage(
                photo = photo,
                contentDescription = species.scientificName.takeIf { loaded && !thumbnail },
                modifier = Modifier.matchParentSize(),
                thumbnail = thumbnail,
                onLoad = { loaded = it },
            )
        }
    }
}

@Composable
internal fun PlantupiaSpeciesRoute(
    accountId: Long,
    speciesKey: String,
    onBack: () -> Unit,
    onAdd: (PlantupiaLibrarySpecies) -> Unit,
) {
    val context = LocalContext.current
    val repository = remember(context, accountId) { PlantupiaRepository(context.applicationContext) }
    var profile by remember(speciesKey, accountId) { mutableStateOf<PlantupiaSpeciesProfile?>(null) }
    var error by remember(speciesKey, accountId) { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(accountId, speciesKey, retry) {
        error = null
        when (val result = repository.speciesProfile(speciesKey)) {
            is ApiResult.Failure -> if (repository.isCurrentSession()) error = result.message
            is ApiResult.Success -> if (repository.isCurrentSession()) {
                profile = result.value
                val preferences = context.getSharedPreferences("plantupia_species_history", 0)
                val previous = readRecentSpecies(preferences, accountId.toString())
                val updated = JSONArray().put(JSONObject().put("key", speciesKey).put("name", result.value.species.displayName()))
                for (index in 0 until previous.length()) {
                    val entry = previous.optJSONObject(index) ?: continue
                    if (entry.optString("key") != speciesKey && updated.length() < 6) updated.put(entry)
                }
                preferences.edit().putString(accountId.toString(), updated.toString()).apply()
            }
        }
    }

    Scaffold(containerColor = PlantupiaColors.cream) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).statusBarsPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            NovaBackButton(onClick = onBack)
            val detail = profile
            if (detail == null) {
                if (error == null) LinearProgressIndicator(Modifier.fillMaxWidth(), color = PlantupiaColors.forest)
                else {
                    Text(error.orEmpty(), style = PlantupiaText.body)
                    TextButton(onClick = { retry++ }) { Text("Try again") }
                }
            } else {
                val species = detail.species
                val sectionScope = rememberCoroutineScope()
                val careSection = remember { BringIntoViewRequester() }
                val identitySection = remember { BringIntoViewRequester() }
                val growingSection = remember { BringIntoViewRequester() }
                val facts = detail.knowledge.filter {
                    it.optString("field") != "common_name" &&
                        it.optString("field") in referenceFields && it.optString("value").isNotBlank()
                }
                Text(species.displayName(), style = PlantupiaText.pageHeading, modifier = Modifier.semantics { heading() })
                if (species.displayName() != species.scientificName) {
                    Text(species.scientificName, style = PlantupiaText.body.copy(fontStyle = FontStyle.Italic))
                }
                val photos = (listOfNotNull(species.photo) + detail.gallery).distinctBy { it.url }
                var photoIndex by rememberSaveable(species.key) { mutableIntStateOf(0) }
                val currentPhoto = photos.getOrNull(photoIndex) ?: photos.firstOrNull()
                if (currentPhoto != null) {
                    SpeciesImage(species.copy(photo = currentPhoto), false, Modifier.fillMaxWidth().height(290.dp))
                    if (photos.size > 1) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(photos.size, key = { photos[it].url }) { index ->
                            Surface(onClick = { photoIndex = index }, modifier = Modifier.size(64.dp)
                                .semantics { selected = currentPhoto == photos[index] }, shape = PlantupiaShapes.inset) {
                                PlantupiaBotanicalImage(photos[index], "Botanical photo ${index + 1}",
                                    Modifier.fillMaxSize(), thumbnail = true)
                            }
                        }
                    }
                    Text(currentPhoto.attribution, style = PlantupiaText.supporting)
                    if (currentPhoto.modifications.isNotBlank()) {
                        Text(currentPhoto.modifications, style = PlantupiaText.supporting)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BotanicalSourceLink("Photograph source", currentPhoto.sourceUrl)
                        BotanicalSourceLink("Image license", currentPhoto.licenseUrl)
                    }
                } else Text("Photograph unavailable", style = PlantupiaText.supporting)
                Button(
                    onClick = { onAdd(species) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = PlantupiaColors.forest),
                ) { Text("Add to my plants") }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (facts.isNotEmpty()) AssistChip(
                        onClick = { sectionScope.launch { growingSection.bringIntoView() } }, label = { Text("Habitat") },
                    )
                    AssistChip(
                        onClick = { sectionScope.launch { careSection.bringIntoView() } }, label = { Text("Care") },
                    )
                    AssistChip(
                        onClick = { sectionScope.launch { identitySection.bringIntoView() } }, label = { Text("Taxonomy") },
                    )
                }
                if (facts.isNotEmpty()) {
                    HorizontalDivider(color = PlantupiaColors.border)
                    Text("Growing and habitat", style = PlantupiaText.editorialHeading,
                        modifier = Modifier.bringIntoViewRequester(growingSection).semantics { heading() })
                    for ((field, values) in facts.groupBy { it.optString("field") }) {
                        Text(referenceFields.getValue(field), style = PlantupiaText.itemTitle)
                        for (fact in values) {
                            Text(fact.optString("value"), style = PlantupiaText.body)
                            BotanicalSourceLink(fact.optString("attribution").ifBlank { "Reference source" },
                                fact.optString("source_url"))
                        }
                    }
                }
                HorizontalDivider(color = PlantupiaColors.border)
                Text("Care guide", style = PlantupiaText.editorialHeading,
                    modifier = Modifier.bringIntoViewRequester(careSection).semantics { heading() })
                val guide = detail.guide
                if (guide == null) Text("A reviewed in-app care guide is unavailable for this species.", style = PlantupiaText.supporting)
                else SpeciesGuide(guide)
                detail.taxonomy?.let {
                    BotanicalSourceLink("Growing information from NC State Extension", it.optString("horticulture_url"))
                }
                HorizontalDivider(color = PlantupiaColors.border)
                Text("Botanical identity", style = PlantupiaText.editorialHeading,
                    modifier = Modifier.bringIntoViewRequester(identitySection).semantics { heading() })
                val aliases = species.aliases.filterNot { it.equals(species.displayName(), true) }.distinct()
                if (aliases.isNotEmpty()) {
                    Text("Also known as", style = PlantupiaText.editorialHeading)
                    Text(aliases.joinToString(" · "), style = PlantupiaText.body)
                }
                if (detail.scientificSynonyms.isNotEmpty()) {
                    Text("Scientific synonyms", style = PlantupiaText.editorialHeading)
                    Text(detail.scientificSynonyms.joinToString(" · "), style = PlantupiaText.body.copy(fontStyle = FontStyle.Italic))
                }
                detail.taxonomy?.takeIf { it.length() > 0 }?.let { taxonomy ->
                    Text("Classification", style = PlantupiaText.editorialHeading)
                    val ranks = listOf("kingdom", "phylum", "class", "order", "family", "genus")
                    for (rank in ranks) {
                        taxonomy.optString(rank).takeIf { it.isNotBlank() }?.let {
                            Text("${rank.replaceFirstChar(Char::uppercase)} · $it", style = PlantupiaText.body)
                        }
                    }
                    val taxonUrl = taxonomy.optString("url")
                    BotanicalSourceLink("Taxonomy at ${taxonomy.optString("source", "source")}", taxonUrl)
                    BotanicalSourceLink("Checklist and attribution", taxonomy.optString("dataset_url"))
                    val rankSources = taxonomy.optJSONObject("rank_sources")
                    ranks.mapNotNull { rankSources?.optJSONObject(it) }
                        .distinctBy { it.optString("url") }
                        .filter { it.optString("url") != taxonUrl }
                        .forEach { BotanicalSourceLink(it.optString("source"), it.optString("url")) }
                    val accepted = taxonomy.optString("accepted_name")
                    if (accepted.isNotBlank()) {
                        BotanicalSourceLink("Accepted name at Kew · $accepted", taxonomy.optString("accepted_name_url"))
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeciesGuide(guide: JSONObject) {
    val sections = guide.optJSONArray("sections") ?: JSONArray()
    val instructions = guide.optString(if (sections.length() > 0) "legacy_instructions" else "instructions")
    if (instructions.isNotBlank()) Text(instructions, style = PlantupiaText.body)
    val context = guide.optString("context_notes")
    if (context.isNotBlank()) Text(context, style = PlantupiaText.supporting)
    for (index in 0 until sections.length()) {
        val section = sections.optJSONObject(index) ?: continue
        Text(section.optString("title"), style = PlantupiaText.itemTitle)
        Text(section.optString("instructions"), style = PlantupiaText.body)
        val note = section.optString("context_notes")
        if (note.isNotBlank()) Text(note, style = PlantupiaText.supporting)
        if (section.optString("source_url") != guide.optString("source_url")) {
            BotanicalSourceLink(section.optString("source_reference").ifBlank { "Section source" }, section.optString("source_url"))
        }
    }
    BotanicalSourceLink(guide.optString("source_reference").ifBlank { "Guide source" }, guide.optString("source_url"))
}

@Composable
internal fun BotanicalSourceLink(label: String, url: String) {
    if (!url.startsWith("https://")) return
    val handler = LocalUriHandler.current
    TextButton(onClick = { runCatching { handler.openUri(url) } }) { Text(label) }
}

private fun readRecentSpecies(preferences: SharedPreferences, key: String): JSONArray =
    runCatching { JSONArray(preferences.getString(key, "[]")) }.getOrDefault(JSONArray())

private fun PlantupiaLibrarySpecies.displayName() =
    commonName.ifBlank { aliases.firstOrNull().orEmpty() }.ifBlank { scientificName }.replaceFirstChar(Char::uppercase)
