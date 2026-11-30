package com.nova.app.feature.plants

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlantupiaCareTaskDialog(
    plantName: String,
    saving: Boolean,
    error: String?,
    onClose: () -> Unit,
    onSave: (String, LocalDate) -> Unit,
) {
    val context = LocalContext.current
    var title by rememberSaveable { mutableStateOf("") }
    var dateText by rememberSaveable { mutableStateOf(LocalDate.now().plusDays(1).toString()) }
    val date = LocalDate.parse(dateText)
    AlertDialog(
        onDismissRequest = { if (!saving) onClose() },
        containerColor = PlantupiaColors.paper,
        title = { Text("Create care task", style = PlantupiaText.editorialHeading) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(plantName, style = PlantupiaText.itemTitle)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Water", "Fertilize", "Clean leaves", "Prune", "Repot", "Take a progress photo").forEach { action ->
                        FilterChip(selected = title == action, enabled = !saving,
                            onClick = { title = action }, label = { Text(action) })
                    }
                }
                OutlinedTextField(
                    value = title, onValueChange = { title = it.take(120) },
                    label = { Text("Task name") }, singleLine = true, enabled = !saving,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(enabled = !saving, onClick = {
                    DatePickerDialog(context, { _, year, month, day ->
                        dateText = LocalDate.of(year, month + 1, day).toString()
                    }, date.year, date.monthValue - 1, date.dayOfMonth).apply {
                        datePicker.minDate = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    }.show()
                }) { Text(date.format(DateTimeFormatter.ofPattern("EEE, d MMM"))) }
                error?.let { Text(it, color = PlantupiaColors.errorText, style = PlantupiaText.supporting) }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving && title.isNotBlank() && !date.isBefore(LocalDate.now()),
                onClick = { onSave(title.trim(), date) }) { Text(if (saving) "Saving…" else "Schedule task") }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onClose) { Text("Cancel") } },
    )
}
