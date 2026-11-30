package com.nova.app.feature.plants

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.LocationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.nova.app.R
import com.nova.app.ui.icons.NovaIconAsset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class PlantupiaOnboardingStore(context: Context, private val accountId: Long) {
    private val preferences = context.getSharedPreferences("plantupia_onboarding", Context.MODE_PRIVATE)

    var step: Int
        get() = preferences.getInt("$accountId.step", -1)
        set(value) { preferences.edit().putInt("$accountId.step", value).apply() }

    var settings: Set<String>
        get() = preferences.getStringSet("$accountId.settings", emptySet()).orEmpty().toSet()
        set(value) { preferences.edit().putStringSet("$accountId.settings", value.toSet()).apply() }

    var locality: String
        get() = preferences.getString("$accountId.locality", "").orEmpty()
        set(value) { preferences.edit().putString("$accountId.locality", value).apply() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlantupiaOnboarding(
    store: PlantupiaOnboardingStore,
    onFinish: (PlantupiaCreateMode?) -> Unit,
    onBrowseLibrary: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by rememberSaveable { mutableIntStateOf(store.step.coerceIn(0, 2)) }
    var settings by remember { mutableStateOf(store.settings) }
    var locality by remember { mutableStateOf(store.locality) }
    var feedback by remember { mutableStateOf("") }
    var readingLocation by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    LaunchedEffect(step) { scroll.scrollTo(0) }

    fun selectStep(value: Int) {
        step = value
        store.step = value
    }
    fun lookupLocation() {
        readingLocation = true
        feedback = ""
        scope.launch {
            val result = lookupLocality(context)
            if (result == null) feedback = "Your area could not be found. You can enter it below."
            else {
                locality = result
                store.locality = result
            }
            readingLocation = false
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) lookupLocation()
        else feedback = "Enter a city or area below, or continue without a location."
    }

    Dialog(
        onDismissRequest = { if (step > 0) selectStep(step - 1) else onFinish(null) },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = PlantupiaColors.cream, contentColor = PlantupiaColors.forestText) {
            Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
                    .verticalScroll(scroll).padding(horizontal = 24.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(15.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    if (step > 0) TextButton(onClick = { selectStep(step - 1) }) { Text("Back") }
                    else Spacer(Modifier.weight(1f))
                    TextButton(onClick = { onFinish(null) }) { Text("Skip setup") }
                }
                LinearProgressIndicator(
                    progress = { (step + 1) / 3f },
                    modifier = Modifier.fillMaxWidth(),
                    color = PlantupiaColors.forest,
                    trackColor = PlantupiaColors.softSage,
                )
                when (step) {
                    0 -> {
                        PlantupiaArrivalArtwork(light = true)
                        Text("A place for what grows", style = PlantupiaText.display, modifier = Modifier.semantics { heading() })
                        Text("Get to know your plants, keep track of their care, and see how they change over time.", style = PlantupiaText.body)
                    }
                    1 -> {
                        Text("Where do you grow?", style = PlantupiaText.display, modifier = Modifier.semantics { heading() })
                        Text("Choose the collections you’d like to see first in the botanical library.", style = PlantupiaText.body)
                        fun togglePreference(id: String) {
                            settings = if (id in settings) settings - id else settings + id
                            store.settings = settings
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PlantupiaEnvironment.entries.forEach { environment ->
                                SpaceOption("${environment.label}s", environment.key in settings, Modifier.weight(1f),
                                    artwork = environment.artwork, multiple = true) {
                                    togglePreference(environment.key)
                                }
                            }
                        }
                        SpaceOption("In a garden", "edible" in settings, Modifier.fillMaxWidth(),
                            icon = R.drawable.plantupia_place_garden, multiple = true) { togglePreference("edible") }
                        HorizontalDivider(color = PlantupiaColors.border)
                        Text("Your area", style = PlantupiaText.editorialHeading)
                        Text("Plantupia can fill in a city or area when you create a space. You can change it on the space form.", style = PlantupiaText.body)
                        OutlinedTextField(
                            value = locality, onValueChange = {
                                locality = it.take(120)
                                store.locality = locality
                            },
                            label = { Text("City or area (optional)") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TextButton(enabled = !readingLocation, onClick = {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                                PackageManager.PERMISSION_GRANTED) lookupLocation()
                            else permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                        }) { Text(if (readingLocation) "Finding your area…" else "Use approximate location") }
                        if (feedback.isNotBlank()) Text(feedback, style = PlantupiaText.supporting)
                    }
                    else -> {
                        Image(painterResource(R.drawable.plantupia_place_first_plant), null, Modifier.size(120.dp, 88.dp))
                        Text("Start with one plant", style = PlantupiaText.display, modifier = Modifier.semantics { heading() })
                        PlantupiaActionRow(NovaIconAsset.Plants, "Add my first plant", { onFinish(PlantupiaCreateMode.ADD_PLANT) },
                            accent = true)
                        PlantupiaActionRow(NovaIconAsset.Home, "Add a space", { onFinish(PlantupiaCreateMode.ADD_SPACE) })
                        PlantupiaActionRow(NovaIconAsset.Search, "Explore the botanical library", onBrowseLibrary)
                    }
                }
                if (step < 2) Button(
                    onClick = { selectStep(step + 1) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = PlantupiaColors.forest),
                ) { Text("Continue") }
            }
        }
    }
}

@Suppress("DEPRECATION")
private suspend fun lookupLocality(context: Context): String? = withContext(Dispatchers.IO) {
    runCatching {
        if (!Geocoder.isPresent()) return@runCatching null
        val manager = context.getSystemService(LocationManager::class.java)
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED) return@runCatching null
        val location = try {
            manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        } catch (_: SecurityException) {
            // Permission can be revoked between the check and the location call.
            return@runCatching null
        } ?: return@runCatching null
        val address = Geocoder(context).getFromLocation(location.latitude, location.longitude, 1)?.firstOrNull()
        address?.locality ?: address?.subAdminArea ?: address?.adminArea
    }.getOrNull()?.take(120)
}
