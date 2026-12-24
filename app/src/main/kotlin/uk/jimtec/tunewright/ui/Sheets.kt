package uk.jimtec.tunewright.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.jimtec.tunewright.DEFAULT_A4
import uk.jimtec.tunewright.MAX_A4
import uk.jimtec.tunewright.MIN_A4
import uk.jimtec.tunewright.MainViewModel
import uk.jimtec.tunewright.ThemeChoice
import uk.jimtec.tunewright.TunerSettings
import uk.jimtec.tunewright.music.CustomTuningCodec
import uk.jimtec.tunewright.music.Instrument
import uk.jimtec.tunewright.music.Notes
import uk.jimtec.tunewright.music.Presets
import uk.jimtec.tunewright.music.Tuning
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TuningSheet(vm: MainViewModel, settings: TunerSettings, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var instrument by rememberSaveable { mutableStateOf(settings.tuning.instrument) }
    var editing by rememberSaveable(stateSaver = TuningSaver) { mutableStateOf<Tuning?>(null) }
    val close = {
        scope.launch { state.hide() }.invokeOnCompletion { onDismiss() }
        Unit
    }
    val tunings = settings.tuningsFor(instrument)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        // A fixed height, so the sheet doesn't jump when switching between instruments.
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.82f).navigationBarsPadding()) {
            Text(
                "Tuning",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Instrument.entries.forEach { option ->
                    FilterChip(
                        selected = option == instrument,
                        onClick = { instrument = option },
                        label = { Text(option.label) },
                    )
                }
            }
            // Opens at the tuning in use. Each instrument's list keeps its own place.
            val listState = key(instrument) {
                rememberLazyListState((tunings.indexOfFirst { it.id == settings.tuning.id } - 2).coerceAtLeast(0))
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
                items(tunings, key = { it.id }) { tuning ->
                    TuningRow(
                        tuning = tuning,
                        selected = tuning.id == settings.tuning.id,
                        onSelect = {
                            vm.selectTuning(tuning)
                            close()
                        },
                        onEdit = { editing = tuning },
                    )
                }
            }
            OutlinedButton(
                onClick = {
                    val base = if (settings.tuning.instrument == instrument) settings.tuning else Presets.forInstrument(instrument).first()
                    editing = Tuning(vm.newCustomId(), "", instrument, base.notes, base.flats, custom = true)
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp).height(52.dp),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("New custom tuning")
            }
        }
    }

    editing?.let { tuning ->
        val isNew = settings.custom.none { it.id == tuning.id }
        CustomTuningSheet(
            start = tuning,
            isNew = isNew,
            onSave = {
                vm.saveCustom(it)
                editing = null
                close()
            },
            onDelete = {
                vm.deleteCustom(tuning)
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun TuningRow(tuning: Tuning, selected: Boolean, onSelect: () -> Unit, onEdit: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = 64.dp)
            .padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                tuning.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
            )
            Text(tuning.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        if (tuning.custom) {
            IconButton(onClick = onEdit) {
                Icon(Icons.Filled.Edit, contentDescription = "Edit ${tuning.name}")
            }
        }
        if (selected) {
            Icon(Icons.Filled.Check, contentDescription = "Selected", modifier = Modifier.padding(horizontal = 12.dp))
        } else {
            Spacer(Modifier.width(48.dp))
        }
    }
}

private val TuningSaver = Saver<Tuning?, String>(
    save = { tuning -> tuning?.let { CustomTuningCodec.encode(listOf(it)) } },
    restore = { CustomTuningCodec.decode(it).firstOrNull() },
)

private fun List<Int>.withNote(index: Int, midi: Int): List<Int> = mapIndexed { i, old -> if (i == index) midi else old }

/** One line of at most 32 characters, without cutting an emoji in half. */
private fun tidyName(text: String): String {
    val line = text.replace(Regex("[\\r\\n]+"), " ").take(32)
    return if (line.isNotEmpty() && line.last().isHighSurrogate()) line.dropLast(1) else line
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomTuningSheet(
    start: Tuning,
    isNew: Boolean,
    onSave: (Tuning) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    // Saveable, so unsaved edits survive the screen being recreated, such as when dark mode switches on.
    var name by rememberSaveable(start.id) { mutableStateOf(start.name) }
    var notes by rememberSaveable(start.id) { mutableStateOf(start.notes) }
    var flats by rememberSaveable(start.id) { mutableStateOf(start.flats) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.82f).navigationBarsPadding().imePadding().padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (isNew) "New ${start.instrument.label.lowercase()} tuning" else "Edit tuning",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                SingleChoiceSegmentedButtonRow {
                    listOf(false to "♯", true to "♭").forEachIndexed { index, (choice, sign) ->
                        SegmentedButton(
                            selected = flats == choice,
                            onClick = { flats = choice },
                            shape = SegmentedButtonDefaults.itemShape(index, 2),
                            icon = {},
                            modifier = Modifier.semantics { contentDescription = if (choice) "Write notes with flats" else "Write notes with sharps" },
                        ) { Text(sign, modifier = Modifier.clearAndSetSemantics {}) }
                    }
                }
            }
            OutlinedTextField(
                value = name,
                onValueChange = { name = tidyName(it) },
                label = { Text("Name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                itemsIndexed(notes) { index, midi ->
                    Row(Modifier.fillMaxWidth().height(60.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("String ${notes.size - index}", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        FilledTonalIconButton(
                            onClick = { notes = notes.withNote(index, midi - 1) },
                            enabled = midi > Notes.MIN_MIDI,
                            modifier = Modifier.semantics { contentDescription = "Lower string ${notes.size - index}" },
                        ) { Text("−", style = MaterialTheme.typography.titleLarge, modifier = Modifier.clearAndSetSemantics {}) }
                        Column(Modifier.width(92.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(Notes.name(midi, flats), style = MaterialTheme.typography.titleLarge)
                        }
                        FilledTonalIconButton(
                            onClick = { notes = notes.withNote(index, midi + 1) },
                            enabled = midi < Notes.MAX_MIDI,
                        ) { Icon(Icons.Filled.Add, contentDescription = "Raise string ${notes.size - index}") }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!isNew) {
                    OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.weight(1f).height(52.dp)) {
                        Text("Delete")
                    }
                }
                Button(
                    onClick = {
                        onSave(start.copy(name = name.trim().ifEmpty { "Custom" }, notes = notes, flats = flats, custom = true))
                    },
                    modifier = Modifier.weight(1f).height(52.dp),
                ) { Text("Save") }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this tuning?") },
            text = { Text(start.name) },
            confirmButton = { TextButton(onClick = onDelete) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Keep") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    settings: TunerSettings,
    theme: ThemeChoice,
    onTheme: (ThemeChoice) -> Unit,
    onA4: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Settings", style = MaterialTheme.typography.titleLarge)
            Text("Reference pitch", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("A = ${settings.a4} Hz", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { onA4(DEFAULT_A4) }, enabled = settings.a4 != DEFAULT_A4) { Text("Reset to 440") }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalIconButton(
                    onClick = { onA4(settings.a4 - 1) },
                    enabled = settings.a4 > MIN_A4,
                    modifier = Modifier.semantics { contentDescription = "Lower reference pitch" },
                ) { Text("−", style = MaterialTheme.typography.titleLarge, modifier = Modifier.clearAndSetSemantics {}) }
                Slider(
                    value = settings.a4.toFloat(),
                    onValueChange = { if (it.roundToInt() != settings.a4) onA4(it.roundToInt()) },
                    valueRange = MIN_A4.toFloat()..MAX_A4.toFloat(),
                    modifier = Modifier.weight(1f).semantics {
                        contentDescription = "Reference pitch"
                        stateDescription = "${settings.a4} hertz"
                    },
                )
                FilledTonalIconButton(
                    onClick = { onA4(settings.a4 + 1) },
                    enabled = settings.a4 < MAX_A4,
                ) { Icon(Icons.Filled.Add, contentDescription = "Raise reference pitch") }
            }
            Text("Appearance", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ThemeChoice.entries.forEachIndexed { index, choice ->
                    SegmentedButton(
                        selected = theme == choice,
                        onClick = { onTheme(choice) },
                        shape = SegmentedButtonDefaults.itemShape(index, ThemeChoice.entries.size),
                    ) {
                        Text(choice.name.lowercase().replaceFirstChar(Char::titlecase))
                    }
                }
            }
            Text(
                "Sound from the microphone is only used for measuring pitch while the app is open. It's never saved or sent anywhere.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}
