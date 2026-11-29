package com.nova.app.feature.plants

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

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
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = PlantupiaColors.paper,
        contentColor = PlantupiaColors.forestText,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text("Create", style = PlantupiaText.pageHeading, modifier = Modifier.semantics { heading() })
            CreationAction("Add plant", "Start a record for an individual plant", onAddPlant)
            CreationAction("Identify plant", "Compare two photographs of the same plant", onIdentify)
            CreationAction("Add space", "Create a room, balcony, garden or another growing space", onAddSpace)
            CreationAction("Create care task", "Schedule something for one of your plants", onCreateTask)
            CreationAction("Record care", "Save an action or observation", onRecordCare)
            HorizontalDivider(color = PlantupiaColors.border)
            CreationAction("Share with the Circle", "Ask a question or share a public moment", onCommunity)
        }
    }
}

@Composable
private fun CreationAction(title: String, description: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        shape = PlantupiaShapes.inset,
        color = PlantupiaColors.paper,
    ) {
        Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = PlantupiaText.itemTitle)
            Text(description, style = PlantupiaText.supporting)
        }
    }
}
