package uk.jimtec.tunewright.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.jimtec.tunewright.MainViewModel
import uk.jimtec.tunewright.R
import uk.jimtec.tunewright.ThemeChoice
import uk.jimtec.tunewright.TunerSettings
import uk.jimtec.tunewright.audio.MicStatus
import uk.jimtec.tunewright.audio.TunerReading
import uk.jimtec.tunewright.music.Notes
import uk.jimtec.tunewright.music.Tuning
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class MicAccess { GRANTED, ASK, GO_TO_SETTINGS }

@Composable
fun TunerScreen(vm: MainViewModel, onThemeChange: (ThemeChoice) -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val reading by vm.reading.collectAsStateWithLifecycle()
    val toneString by vm.toneString.collectAsStateWithLifecycle()
    val micStatus by vm.micStatus.collectAsStateWithLifecycle()
    val theme by vm.theme.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current

    var showTunings by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var asked by rememberSaveable { mutableStateOf(false) }
    var denied by rememberSaveable { mutableStateOf(false) }
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val requestMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        denied = !ok
    }
    LaunchedEffect(Unit) {
        if (!granted && !asked) {
            asked = true
            requestMic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    LifecycleResumeEffect(Unit) {
        // The permission can be granted in system settings while we're away.
        granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        onPauseOrDispose {}
    }
    // The mic is only open while the app is on screen.
    LifecycleStartEffect(granted) {
        if (granted) vm.startListening()
        onStopOrDispose { vm.stopListening() }
    }
    DisposableEffect(granted) {
        view.keepScreenOn = granted
        onDispose { view.keepScreenOn = false }
    }
    // A small buzz when a string lands, so you don't have to watch the screen.
    var confirmed by remember { mutableStateOf(reading.tuned) }
    LaunchedEffect(reading.tuned) {
        if ((reading.tuned - confirmed).isNotEmpty()) {
            view.performHapticFeedback(
                if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY,
            )
        }
        confirmed = reading.tuned
    }

    val micAccess = when {
        granted -> MicAccess.GRANTED
        denied && !ActivityCompat.shouldShowRequestPermissionRationale(context as Activity, Manifest.permission.RECORD_AUDIO) ->
            MicAccess.GO_TO_SETTINGS
        else -> MicAccess.ASK
    }
    val onAllowMic = {
        if (micAccess == MicAccess.GO_TO_SETTINGS) {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
            )
        } else {
            requestMic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            val wide = maxWidth > maxHeight && maxHeight < 560.dp
            val readout: @Composable (Modifier) -> Unit = { m ->
                Readout(settings, reading, toneString, granted, micStatus, m)
            }
            val controls: @Composable (Modifier) -> Unit = { m ->
                Controls(
                    settings = settings,
                    reading = reading,
                    toneString = toneString,
                    micAccess = micAccess,
                    micFailed = micStatus == MicStatus.FAILED,
                    onAllowMic = onAllowMic,
                    onRetryMic = vm::retryMic,
                    onAuto = vm::setAuto,
                    onToneMode = vm::setToneMode,
                    onString = vm::tapString,
                    onChooseTuning = { showTunings = true },
                    onShowSettings = { showSettings = true },
                    modifier = m,
                )
            }
            if (wide) {
                Row(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(Modifier.weight(1f).fillMaxSize()) {
                        Header { showSettings = true }
                        readout(Modifier.weight(1f).fillMaxWidth())
                    }
                    controls(Modifier.weight(1f).align(Alignment.Bottom))
                }
            } else {
                Column(Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
                    Header { showSettings = true }
                    readout(Modifier.weight(1f).fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    controls(Modifier.fillMaxWidth())
                }
            }
        }
    }

    if (showTunings) {
        TuningSheet(vm, settings, onDismiss = { showTunings = false })
    }
    if (showSettings) {
        SettingsSheet(settings, theme, onTheme = onThemeChange, onA4 = vm::setA4, onDismiss = { showSettings = false })
    }
}

@Composable
private fun Header(onSettings: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("TuneWright", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
        IconButton(onClick = onSettings) {
            Icon(Icons.Filled.Settings, contentDescription = "Settings")
        }
    }
}

/** Every line here has its own fixed slot, so nothing moves as the reading changes. */
@Composable
private fun Readout(
    settings: TunerSettings,
    reading: TunerReading,
    toneString: Int?,
    granted: Boolean,
    micStatus: MicStatus,
    modifier: Modifier,
) {
    val tuning = settings.tuning
    // The audio thread can deliver one last reading from the previous tuning, with a higher string number.
    val heardString = reading.stringIndex?.takeIf { it < tuning.notes.size }
    val index = toneString?.takeIf { it < tuning.notes.size } ?: heardString ?: settings.lockedString
    val hasPitch = heardString != null && toneString == null
    val inTune = hasPitch && reading.inTune
    val green = inTuneColor()
    BoxWithConstraints(modifier) {
        val short = maxHeight < 380.dp
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(
                text = index?.let { "String ${tuning.notes.size - it}" } ?: tuning.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.height(textDp(24)),
            )
            NoteText(
                text = index?.let { tuning.label(tuning.notes[it]) } ?: "–",
                sizeDp = if (short) 64 else 96,
                color = when {
                    inTune -> green
                    index == null -> MaterialTheme.colorScheme.outline
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
            Direction(reading, hasPitch, toneString != null, granted, micStatus, settings)
            Box(Modifier.weight(1f, fill = false).widthIn(max = 420.dp).fillMaxWidth().heightIn(min = 90.dp, max = 230.dp).padding(top = 4.dp)) {
                TuningGauge(
                    cents = reading.cents.toFloat(),
                    active = hasPitch,
                    inTune = inTune,
                    modifier = Modifier.fillMaxSize(),
                )
                Text("♭", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.BottomStart).padding(start = 12.dp))
                Text("♯", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp))
            }
            Text(
                text = detailLine(reading, hasPitch, tuning, settings.a4, toneString),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp).height(textDp(22)),
            )
        }
    }
}

/** A fixed height for one line of text that still makes room for larger system text. */
@Composable
private fun textDp(size: Int): Dp = with(LocalDensity.current) { size.sp.toDp() }.coerceAtLeast(size.dp)

@Composable
private fun NoteText(text: String, sizeDp: Int, color: androidx.compose.ui.graphics.Color) {
    // Already as large as the screen allows, so it doesn't also grow with the system's text size.
    val size = with(LocalDensity.current) { sizeDp.dp.toSp() }
    // The octave number is smaller, so the note itself is what you read at a glance.
    val octaveStart = text.indexOfFirst { it.isDigit() || it == '-' }.let { if (it < 0) text.length else it }
    val styled = buildAnnotatedString {
        append(text.substring(0, octaveStart))
        withStyle(SpanStyle(fontSize = size * 0.42f, fontWeight = FontWeight.Normal)) {
            append(text.substring(octaveStart))
        }
    }
    Text(
        text = styled,
        fontSize = size,
        lineHeight = size * 1.1f,
        fontWeight = FontWeight.Medium,
        color = color,
        maxLines = 1,
        modifier = Modifier.height((sizeDp * 1.15f).dp),
    )
}

@Composable
private fun Direction(
    reading: TunerReading,
    hasPitch: Boolean,
    playingTone: Boolean,
    granted: Boolean,
    micStatus: MicStatus,
    settings: TunerSettings,
) {
    val green = inTuneColor()
    val text: String
    var arrowUp: Boolean? = null
    var color = MaterialTheme.colorScheme.onSurfaceVariant
    when {
        playingTone -> text = "Playing reference tone"
        granted && micStatus == MicStatus.FAILED -> {
            text = "Can't open the microphone"
            color = MaterialTheme.colorScheme.error
        }
        !granted -> text = "The tuner needs the microphone"
        micStatus == MicStatus.SILENCED -> {
            text = "Microphone is off or in use"
            color = MaterialTheme.colorScheme.error
        }
        hasPitch && reading.inTune -> {
            text = "In tune"
            color = green
        }
        hasPitch -> {
            val flat = reading.cents < 0
            text = if (flat) "Tune up" else "Tune down"
            arrowUp = flat
            color = MaterialTheme.colorScheme.onSurface
        }
        settings.lockedString != null -> text = "Play this string"
        settings.tuning.instrument.isBass -> text = "Play a string, close to the phone"
        else -> text = "Play a string"
    }
    Row(
        Modifier.height(textDp(36)).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (arrowUp != null) {
            Icon(
                imageVector = if (arrowUp) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(28.dp),
            )
        }
        Text(text, style = MaterialTheme.typography.titleLarge, color = color, maxLines = 1)
    }
}

private fun detailLine(reading: TunerReading, hasPitch: Boolean, tuning: Tuning, a4: Int, toneString: Int?): String {
    if (toneString != null) {
        val note = tuning.notes.getOrNull(toneString) ?: return ""
        return "%.1f Hz".format(Locale.ROOT, Notes.hz(note, a4.toDouble()))
    }
    if (!hasPitch) return ""
    val heard = tuning.label(Notes.nearest(reading.hz, a4.toDouble()))
    val cents = reading.cents.roundToInt()
    val signed = when {
        cents > 0 -> "+$cents"
        cents < 0 -> "−${abs(cents)}"
        else -> "0"
    }
    val unit = if (abs(cents) == 1) "cent" else "cents"
    return "Hearing $heard · %.1f Hz · $signed $unit".format(Locale.ROOT, reading.hz)
}

@Composable
private fun Controls(
    settings: TunerSettings,
    reading: TunerReading,
    toneString: Int?,
    micAccess: MicAccess,
    micFailed: Boolean,
    onAllowMic: () -> Unit,
    onRetryMic: () -> Unit,
    onAuto: () -> Unit,
    onToneMode: (Boolean) -> Unit,
    onString: (Int) -> Unit,
    onChooseTuning: () -> Unit,
    onShowSettings: () -> Unit,
    modifier: Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (micAccess != MicAccess.GRANTED) {
            Button(onClick = onAllowMic, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(if (micAccess == MicAccess.GO_TO_SETTINGS) "Allow microphone in Settings" else "Allow microphone")
            }
        } else if (micFailed) {
            Button(onClick = onRetryMic, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("Try the microphone again")
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = settings.lockedString == null,
                onClick = onAuto,
                label = { Text("Auto") },
                leadingIcon = {
                    // Always reserved, so the chips beside it stay put.
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        modifier = Modifier.size(FilterChipDefaults.IconSize).alpha(if (settings.lockedString == null) 1f else 0f),
                    )
                },
            )
            FilterChip(
                selected = settings.toneMode,
                onClick = { onToneMode(!settings.toneMode) },
                label = { Text("Play tone") },
                leadingIcon = {
                    Icon(painterResource(R.drawable.ic_tone), contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize))
                },
            )
            Spacer(Modifier.weight(1f))
            // With large system text there's only room for the number.
            val large = LocalDensity.current.fontScale > 1.3f
            TextButton(onClick = onShowSettings, contentPadding = PaddingValues(horizontal = if (large) 4.dp else 12.dp)) {
                Text(
                    if (large) "${settings.a4} Hz" else "A = ${settings.a4} Hz",
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.semantics { contentDescription = "Reference pitch, A = ${settings.a4} hertz" },
                )
            }
        }
        StringRow(settings, reading, toneString, onString)
        TuningButton(settings.tuning, onChooseTuning)
    }
}

@Composable
private fun StringRow(settings: TunerSettings, reading: TunerReading, toneString: Int?, onString: (Int) -> Unit) {
    val tuning = settings.tuning
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        tuning.notes.forEachIndexed { index, midi ->
            StringButton(
                label = tuning.label(midi),
                number = tuning.notes.size - index,
                locked = settings.lockedString == index,
                active = (reading.stringIndex == index && reading.hasPitch) || toneString == index,
                tuned = index in reading.tuned,
                compact = tuning.notes.size >= 7,
                onClick = { onString(index) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun StringButton(
    label: String,
    number: Int,
    locked: Boolean,
    active: Boolean,
    tuned: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val background = when {
        locked -> scheme.primary
        active -> scheme.secondaryContainer
        else -> scheme.surfaceContainerHigh
    }
    val foreground = when {
        locked -> scheme.onPrimary
        active -> scheme.onSecondaryContainer
        else -> scheme.onSurface
    }
    val description = "String $number, $label" + (if (tuned) ", tuned" else "") + (if (locked) ", selected" else "")
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = background,
        contentColor = foreground,
        border = if (active && !locked) BorderStroke(2.dp, scheme.onSecondaryContainer) else null,
        modifier = modifier.height(72.dp).semantics { contentDescription = description },
    ) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                if (tuned) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        tint = if (locked) foreground else inTuneColor(),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Text(
                text = label,
                fontSize = if (compact) 13.sp else 17.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
            )
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun TuningButton(tuning: Tuning, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${tuning.instrument.label} · ${tuning.name}",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    tuning.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Change tuning")
        }
    }
}
