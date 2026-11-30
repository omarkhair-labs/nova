package com.nova.app.feature.plants

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import com.nova.app.R
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nova.app.ui.icons.NovaIcon
import com.nova.app.ui.icons.NovaIconAsset
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlantupiaCreationSheet(
    onClose: () -> Unit,
    onAddPlant: () -> Unit,
    onIdentify: () -> Unit,
    onAddSpace: () -> Unit,
    onRecordCare: () -> Unit,
    onCreateTask: () -> Unit,
    onCommunity: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var leaving by remember { mutableStateOf(false) }

    fun choose(action: () -> Unit) {
        if (leaving) return
        leaving = true
        scope.launch {
            try {
                sheet.hide()
                if (!sheet.isVisible) action()
            } finally {
                leaving = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!leaving) onClose() },
        sheetState = sheet,
        containerColor = PlantupiaColors.paper,
        contentColor = PlantupiaColors.forestText,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text("Create", style = PlantupiaText.editorialHeading,
                modifier = Modifier.padding(bottom = 8.dp).semantics { heading() })
            Surface(
                onClick = { choose(onAddPlant) },
                modifier = Modifier.fillMaxWidth(),
                shape = PlantupiaShapes.card,
                color = PlantupiaColors.softSage,
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Image(painterResource(R.drawable.plantupia_place_first_plant), null, Modifier.size(66.dp, 52.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Add plant", style = PlantupiaText.itemTitle)
                        Text("Choose a species or start with your own name.", style = PlantupiaText.supporting)
                    }
                }
            }
            CreationAction("Identify plant", NovaIconAsset.Photo) { choose(onIdentify) }
            CreationAction("Add space", NovaIconAsset.Home) { choose(onAddSpace) }
            HorizontalDivider(color = PlantupiaColors.border, modifier = Modifier.padding(vertical = 5.dp))
            Text("Care and community", style = PlantupiaText.sectionLabel,
                modifier = Modifier.semantics { heading() }.padding(vertical = 4.dp))
            CreationAction("Create care task", NovaIconAsset.CareCalendar) { choose(onCreateTask) }
            CreationAction("Record care", NovaIconAsset.Edit) { choose(onRecordCare) }
            CreationAction("Share with the Circle", NovaIconAsset.Share) { choose(onCommunity) }
        }
    }
}

@Composable
private fun CreationAction(title: String, icon: NovaIconAsset, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        shape = PlantupiaShapes.inset,
        color = PlantupiaColors.paper,
    ) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(shape = PlantupiaShapes.inset, color = PlantupiaColors.cream) {
                Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                    NovaIcon(icon, null, Modifier.size(19.dp), tint = PlantupiaColors.forest)
                }
            }
            Text(title, style = PlantupiaText.itemTitle, modifier = Modifier.weight(1f))
            Text("›", style = PlantupiaText.supporting)
        }
    }
}
