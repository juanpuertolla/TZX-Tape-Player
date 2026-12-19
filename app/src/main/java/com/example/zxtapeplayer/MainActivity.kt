package com.example.zxtapeplayer

import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.media.AudioManager
import android.media.AudioFocusRequest
import android.os.Build
import java.util.concurrent.Executors
import android.widget.Toast
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import kotlin.concurrent.thread
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private val sampleRate = PulseGenerator.DEFAULT_SAMPLE_RATE
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var playing = false

    @Volatile
    private var paused = false

    @Volatile
    private var sessionId = 0

    @Volatile
    private var audioTrack: AudioTrack? = null

    private var audioThread: Thread? = null
    private var loadedTzx by mutableStateOf<TzxFile?>(null)
    private var currentBlockIndex = 0
    private var currentPlaybackIndex = 0
    private var playbackOrder = IntArray(0)

    // Modo de máquina para el bloque condicional 0x2A.
    private var mode48K by mutableStateOf(true)

    private fun presetProfile(mode: String, special: Boolean): DspProfile {
        val preamp = when (mode) { "Low" -> 2; "Medium" -> if (special) 4 else 5; "High" -> if (special) 6 else 8; else -> 0 }
        val gains = when (mode) {
            "Low" -> if (special) listOf(4,4,4,2) else listOf(2,2,2,2)
            "Medium" -> if (special) listOf(4,4,4,2) else listOf(4,4,4,4)
            "High" -> if (special) listOf(4,4,4,2) else listOf(4,4,4,4)
            else -> emptyList()
        }
        return DspProfile(mode, preamp, gains + List(9 - gains.size) { 0 }, 2.5)
    }

    private var selectedPreset by mutableStateOf("Low")
    private var customGeneral = presetProfile("Low", false).copy(mode = "Custom")
    private var customSpecial = presetProfile("Low", true).copy(mode = "Custom")
    private var generalDsp by mutableStateOf(presetProfile("Low", false))
    private var specialDsp by mutableStateOf(presetProfile("Low", true))
    private var dspEnabled by mutableStateOf(true)

    // Named snapshots share the original DSP settings file for upgrade compatibility.
    private var savedDspProfiles by mutableStateOf<Map<String, DspSavedProfile>>(emptyMap())
    private var selectedDspProfileName by mutableStateOf<String?>(null)
    private fun normalizeSavedDsp(profile: DspProfile): DspProfile =
        profile.copy(mode = "Custom", bands = profile.bands.toList(),
            q = profile.q.toFloat().toDouble())

    private fun currentDspSnapshot() = DspSavedProfile(
        normalizeSavedDsp(generalDsp), normalizeSavedDsp(specialDsp), dspEnabled
    )

    private fun existingDspProfileName(name: String): String? =
        savedDspProfiles.keys.firstOrNull { it.equals(name.trim(), ignoreCase = true) }

    private fun saveNamedDspProfile(name: String, overwrite: Boolean): Boolean {
        if (playing && !paused) return false
        val cleanName = name.trim()
        if (!DspSavedProfiles.validName(cleanName)) return false
        val existing = existingDspProfileName(cleanName)
        if (existing != null && !overwrite) return false
        val savedName = existing ?: cleanName
        val updated = savedDspProfiles + (savedName to currentDspSnapshot())
        val editor = getSharedPreferences("audio_dsp_v1", MODE_PRIVATE).edit()
        DspSavedProfiles.write(editor, updated).putString("named_selected", savedName).apply()
        savedDspProfiles = updated
        selectedDspProfileName = savedName
        return true
    }

    private fun loadNamedDspProfile(name: String): Boolean {
        if (playing && !paused) return false
        val saved = savedDspProfiles[name] ?: return false
        customGeneral = normalizeSavedDsp(saved.general)
        customSpecial = normalizeSavedDsp(saved.special)
        selectedPreset = "Custom"
        generalDsp = customGeneral
        specialDsp = customSpecial
        dspEnabled = saved.enabled
        selectedDspProfileName = name
        publishDspConfig()
        persistDsp()
        return true
    }

    private fun deleteNamedDspProfile(name: String): Boolean {
        if (playing && !paused || name !in savedDspProfiles) return false
        val updated = savedDspProfiles - name
        val editor = getSharedPreferences("audio_dsp_v1", MODE_PRIVATE).edit()
        DspSavedProfiles.write(editor, updated)
        if (selectedDspProfileName == name) {
            editor.remove("named_selected")
            selectedDspProfileName = null
        }
        editor.apply()
        savedDspProfiles = updated
        // Deleting a snapshot does not change the working EQ or its playback state.
        return true
    }

    private fun selectPreset(mode: String) {
        if (mode != "Custom") selectedDspProfileName = null
        if (mode == "Custom" && selectedPreset != "Custom") {
            customGeneral = generalDsp.copy(mode = "Custom")
            customSpecial = specialDsp.copy(mode = "Custom")
        }
        selectedPreset = mode
        generalDsp = if (mode == "Custom") customGeneral else presetProfile(mode, false)
        specialDsp = if (mode == "Custom") customSpecial else presetProfile(mode, true)
        publishDspConfig()
        persistDsp()
    }

    private fun persistDsp() {
        val editor = getSharedPreferences("audio_dsp_v1", MODE_PRIVATE).edit()
        editor.putString("preset", selectedPreset).putBoolean("enabled", dspEnabled).remove("independent")
        editor.putString("named_selected", selectedDspProfileName)
        for ((key, profile) in listOf("general" to customGeneral, "special" to customSpecial)) {
            editor.putInt("$key.preamp", profile.preamp)
            editor.putString("$key.bands", profile.bands.joinToString(","))
            editor.putFloat("$key.q", profile.q.toFloat())
            editor.putBoolean("$key.limiter", profile.limiter)
            editor.putBoolean("$key.silence", profile.silence)
        }
        editor.apply()
    }

    private fun loadDspPreferences() {
        val prefs = getSharedPreferences("audio_dsp_v1", MODE_PRIVATE)
        fun read(key: String, fallback: DspProfile): DspProfile = runCatching {
            val bands = prefs.getString("$key.bands", null)?.split(",")?.map { it.toInt() }
            fallback.copy(
                preamp = prefs.getInt("$key.preamp", fallback.preamp).coerceIn(-12, 12),
                bands = bands?.takeIf { it.size == 9 && it.all { gain -> gain in -12..12 } } ?: fallback.bands,
                q = prefs.getFloat("$key.q", fallback.q.toFloat()).toDouble().takeIf { it in 0.5..5.0 } ?: fallback.q,
                limiter = prefs.getBoolean("$key.limiter", fallback.limiter),
                silence = prefs.getBoolean("$key.silence", fallback.silence)
            )
        }.getOrDefault(fallback)
        customGeneral = read("general", presetProfile("Low", false).copy(mode = "Custom"))
        customSpecial = read("special", presetProfile("Low", true).copy(mode = "Custom"))
        val savedPreset = prefs.getString("preset", "Low")
        selectedPreset = savedPreset?.takeIf { it in listOf("Low", "Medium", "High", "Custom") } ?: "Low"
        generalDsp = if (selectedPreset == "Custom") customGeneral else presetProfile(selectedPreset, false)
        specialDsp = if (selectedPreset == "Custom") customSpecial else presetProfile(selectedPreset, true)
        dspEnabled = prefs.getBoolean("enabled", savedPreset != "Off")
        savedDspProfiles = DspSavedProfiles.read(prefs).mapValues { (_, saved) ->
            saved.copy(general = normalizeSavedDsp(saved.general), special = normalizeSavedDsp(saved.special))
        }
        selectedDspProfileName = prefs.getString("named_selected", null)?.takeIf { it in savedDspProfiles }
        publishDspConfig()
    }
    private data class PlaybackDspConfig(val general: DspProfile, val special: DspProfile)
    @Volatile private var playbackDspConfig = PlaybackDspConfig(generalDsp, specialDsp)
    private fun publishDspConfig() {
        playbackDspConfig = if (dspEnabled) PlaybackDspConfig(generalDsp, specialDsp)
        else PlaybackDspConfig(presetProfile("Off", false), presetProfile("Off", true))
    }
    private var generalStats by mutableStateOf(DspStats())
    private var specialStats by mutableStateOf(DspStats())

    // Elecciones para los bloques 0x28; clave: índice del bloque en el TZX.
    private val selectChoices = mutableMapOf<Int, Int>()
    private var pendingTape by mutableStateOf<TzxFile?>(null)
    private var pendingName = ""
    private var pendingResult: ((String?) -> Unit)? = null
    private var pendingSelectIndices by mutableStateOf<List<Int>>(emptyList())
    private var pendingSelectPosition by mutableIntStateOf(0)

    // Mensajes TZX 0x31 (no generan PCM).
    private var messageText by mutableStateOf<String?>(null)
    @Volatile private var waitingForMessageConfirmation = false
    private var messageToken = 0

    private fun clearMessage() {
        messageToken++
        waitingForMessageConfirmation = false
        messageText = null
    }

    // Duración estimada de cada bloque, en muestras.
    private var blockSamples = LongArray(0)

    // Posición inicial de cada bloque en la cinta.
    private var blockStarts = LongArray(0)

    private var totalSamples = 0L

    // Posición desde la que comienza la sesión actual.
    @Volatile
    private var sessionStartSample = 0L

    // Estado visible en Compose.
    private var status by mutableStateOf("Ready")
    private var unsupportedTapeMessage by mutableStateOf<String?>(null)
    private var fileName by mutableStateOf(
        "No file selected"
    )
    private var customInfoDialog by mutableStateOf<TzxBlock.CustomInfo?>(null)

    private var tapeProgress by mutableFloatStateOf(0f)
    private var blockProgress by mutableFloatStateOf(0f)
    private var displayedBlock by mutableIntStateOf(0)
    private var elapsedSamples by mutableLongStateOf(0L)

    // -----------------------------------------
    // INFORMACIÓN DEL BLOQUE VISIBLE
    // -----------------------------------------

    private fun describeBlock(index: Int): String {
        val tzx = loadedTzx ?: return "No tape loaded"
        if (index !in tzx.blocks.indices) return "No block selected"

        val block = tzx.blocks[index]

        fun dataName(data: ByteArray): String {
            val header = parseSpectrumHeader(data)
            if (header != null) {
                return header.name.ifEmpty { "(unnamed)" }
            }

            val previousHeader = if (index > 0) {
                when (val previous = tzx.blocks[index - 1]) {
                    is TzxBlock.StandardSpeedData -> parseSpectrumHeader(previous.data)
                    is TzxBlock.TurboSpeedData -> parseSpectrumHeader(previous.data)
                    else -> null
                }
            } else null

            return previousHeader?.name?.takeIf { it.isNotEmpty() }
                ?: "Data block"
        }

        // Presentación de las cabeceras estándar como en la ROM del Spectrum.
        if (block is TzxBlock.StandardSpeedData) {
            val header = parseSpectrumHeader(block.data) ?: run {
                val previous = tzx.blocks.getOrNull(index - 1)
                        as? TzxBlock.StandardSpeedData
                val candidate = previous?.let { parseSpectrumHeader(it.data) }
                candidate?.takeIf {
                    block.data.size == it.dataLength + 2 &&
                            block.data.isNotEmpty() &&
                            (block.data[0].toInt() and 0xFF) == 0xFF
                }
            }
            if (header != null) {
                val label = when (header.type) {
                    0 -> "Program"
                    1 -> "Number array"
                    2 -> "Character array"
                    else -> "Bytes"
                }
                val name = header.name.ifEmpty { "(unnamed)" }
                    .replace('\n', ' ').replace('\r', ' ')
                return "$label: $name"
            }
        }

        val (format, name) = when (block) {
            is TzxBlock.StandardSpeedData -> "Standard Speed Data" to dataName(block.data)
            is TzxBlock.TurboSpeedData -> "Turbo Speed Data" to dataName(block.data)
            is TzxBlock.PureData -> "Pure Data" to "Data block"
            is TzxBlock.DirectRecording -> "Direct Recording" to "Direct recording"
            is TzxBlock.CswRecording -> "CSW Recording" to "CSW recording"
            is TzxBlock.GeneralizedData -> "Generalized Data" to "Generalized data"
            is TzxBlock.PureTone -> "Pure Tone" to "Pure tone"
            is TzxBlock.PulseSequence -> "Pulse Sequence" to "Pulse sequence"
            is TzxBlock.JumpToBlock -> "Jump to Block" to "Relative jump ${block.relativeOffset}"
            is TzxBlock.LoopStart -> "Loop Start" to "Loop start"
            is TzxBlock.LoopEnd -> "Loop End" to "Loop end"
            is TzxBlock.CallSequence -> "Call Sequence" to "Sequence of ${block.relativeOffsets.size} calls"
            is TzxBlock.ReturnFromSequence -> "Return from Sequence" to "Return from sequence"
            is TzxBlock.SelectBlock -> "Select Block" to "Path selection (${block.options.size} options)"
            is TzxBlock.StopTape48K -> "Stop Tape 48K" to "Stop in 48K mode"
            is TzxBlock.TextDescription -> "Text Description" to block.text
            is TzxBlock.MessageBlock -> "Message Block" to block.message
            is TzxBlock.ArchiveInfo -> "Archive Info" to
                    (block.entries.firstOrNull { it.type == 0 }?.text
                        ?: "Archive information (${block.entries.size} entries)")
            is TzxBlock.HardwareInfo -> "Hardware Type" to "Hardware (${block.entries.size} entries)"
            is TzxBlock.GlueBlock -> "Glue Block" to "TZX ${block.majorVersion}.${block.minorVersion}"
            is TzxBlock.IgnoredBlock -> "TZX 0x${block.blockId.toString(16).uppercase()}" to "Ignored block"
            is TzxBlock.CustomInfo -> "Custom Info" to block.identifier.trimEnd(' ', '\u0000')
            is TzxBlock.SetSignalLevel -> "Set Signal Level" to "Signal level ${block.level}"
            is TzxBlock.GroupStart -> "Group Start" to block.name
            is TzxBlock.GroupEnd -> "Group End" to "Group end"
            is TzxBlock.Pause -> "Pause" to
                    if (block.durationMs == 0) "Automatic stop" else "Pause"
        }

        return "Name: ${name.replace('\n', ' ').replace('\r', ' ')} - $format"
    }

    // -----------------------------------------
    // PREPARAR DURACIONES
    // -----------------------------------------

    private data class PreparedTape(val order: IntArray, val samples: LongArray, val starts: LongArray, val total: Long)
    private val loadExecutor = Executors.newSingleThreadExecutor()
    private var loading by mutableStateOf(false)
    private var loadToken = 0
    private var loadFuture: java.util.concurrent.Future<*>? = null
    private fun cancelLoad() {
        if (!loading) return
        loadToken++
        loadFuture?.cancel(true)
        loadFuture = null
        loading = false
        val callback = pendingResult
        discardPending()
        callback?.invoke("Load cancelled")
        status = "Load cancelled"
    }
    private var destroyed = false

    private fun prepareProgress(tzx: TzxFile, choices: Map<Int, Int>): PreparedTape {
        // Expandir la secuencia de ejecución: las repeticiones cuentan también
        // para el tiempo total y la barra de progreso.
        data class LoopFrame(val firstIndex: Int, var remaining: Int)
        data class CallFrame(val callIndex: Int, val offsets: List<Int>, var nextCall: Int)
        val stack = ArrayDeque<LoopFrame>()
        val calls = ArrayDeque<CallFrame>()
        val order = ArrayList<Int>()
        var index = 0
        val maxEntries = 500_000

        while (index < tzx.blocks.size) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            if (order.size >= maxEntries) {
                throw TzxFormatException("Too many TZX repetitions (limit: $maxEntries blocks)")
            }
            val block = tzx.blocks[index]
            order.add(index)
            when (block) {
                is TzxBlock.JumpToBlock -> {
                    val destination = index.toLong() + block.relativeOffset
                    if (destination < 0L || destination >= tzx.blocks.size.toLong()) {
                        throw TzxFormatException(
                            "TZX 0x23 jump out of range: block ${index + 1}, destination ${destination + 1}"
                        )
                    }
                    // Un salto explícito cambia el flujo; descartamos bucles pendientes.
                    stack.clear()
                    calls.clear()
                    index = destination.toInt()
                }
                is TzxBlock.SelectBlock -> {
                    val chosen = choices[index] ?: 0
                    if (chosen !in block.options.indices) {
                        throw TzxFormatException("Invalid 0x28 option in block ${index + 1}")
                    }
                    val destination = index.toLong() + block.options[chosen].relativeOffset
                    if (destination !in 0L until tzx.blocks.size.toLong()) {
                        throw TzxFormatException("0x28 destination out of range in block ${index + 1}")
                    }
                    // Igual que un salto explícito: se abandona el contexto anterior.
                    stack.clear()
                    calls.clear()
                    index = destination.toInt()
                }
                is TzxBlock.CallSequence -> {
                    if (block.relativeOffsets.isEmpty()) {
                        index++
                    } else {
                        if (calls.size >= 64) {
                            throw TzxFormatException("Too many nested TZX calls")
                        }
                        val destination = index.toLong() + block.relativeOffsets[0]
                        if (destination !in 0L until tzx.blocks.size.toLong()) {
                            throw TzxFormatException("Call Sequence destination out of range in block ${index + 1}")
                        }
                        calls.addLast(CallFrame(index, block.relativeOffsets, 1))
                        index = destination.toInt()
                    }
                }
                is TzxBlock.ReturnFromSequence -> {
                    if (calls.isEmpty()) {
                        throw TzxFormatException("Return from Sequence without Call Sequence")
                    }
                    val frame = calls.last()
                    if (frame.nextCall < frame.offsets.size) {
                        val destination = frame.callIndex.toLong() + frame.offsets[frame.nextCall]
                        if (destination !in 0L until tzx.blocks.size.toLong()) {
                            throw TzxFormatException("Call Sequence destination out of range in block ${frame.callIndex + 1}")
                        }
                        frame.nextCall++
                        index = destination.toInt()
                    } else {
                        calls.removeLast()
                        index = frame.callIndex + 1
                    }
                }
                is TzxBlock.LoopStart -> {
                    if (block.repetitions < 1) {
                        throw TzxFormatException("Invalid TZX loop repetition count")
                    }
                    if (stack.size >= 64) throw TzxFormatException("Too many nested TZX loops (limit: 64)")
                    stack.addLast(LoopFrame(index + 1, block.repetitions))
                    index++
                }
                is TzxBlock.LoopEnd -> {
                    if (stack.isEmpty()) {
                        throw TzxFormatException("TZX loop end without start")
                    }
                    val frame = stack.last()
                    frame.remaining--
                    if (frame.remaining > 0) index = frame.firstIndex
                    else {
                        stack.removeLast()
                        index++
                    }
                }
                else -> index++
            }
        }
        if (stack.isNotEmpty()) {
            throw TzxFormatException("Unclosed TZX loop")
        }
        if (calls.isNotEmpty()) {
            throw TzxFormatException("Call Sequence without 0x27 return")
        }

        val playbackOrder = order.toIntArray()
        val blockSamples = LongArray(playbackOrder.size)
        val blockStarts = LongArray(playbackOrder.size + 1)
        var accumulated = 0L
        val normalDurations = HashMap<Int, Long>()
        val adjustedDurations = HashMap<Int, Long>()
        for (step in playbackOrder.indices) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            blockStarts[step] = accumulated
            val blockIndex = playbackOrder[step]
            val samples = try {
                val original = tzx.blocks[blockIndex]
                val effective = PulseGenerator.effectivePlaybackBlock(tzx.blocks, playbackOrder, step)
                val cache = if (effective === original) normalDurations else adjustedDurations
                cache.getOrPut(blockIndex) {
                    PulseGenerator.calculateBlockSamples(effective, sampleRate = sampleRate)
                }
            } catch (e: IllegalArgumentException) {
                throw TzxFormatException("Invalid TZX block #${blockIndex + 1}: ${e.message ?: "Invalid parameters"}")
            }
            blockSamples[step] = samples
            if (samples < 0L || samples > Long.MAX_VALUE - accumulated) {
                throw TzxFormatException("TZX duration exceeds supported range")
            }
            accumulated += samples
        }
        blockStarts[playbackOrder.size] = accumulated
        return PreparedTape(playbackOrder, blockSamples, blockStarts, accumulated)
    }

    private fun applyPrepared(tape: PreparedTape) {
        playbackOrder = tape.order
        blockSamples = tape.samples
        blockStarts = tape.starts
        totalSamples = tape.total
        currentPlaybackIndex = 0
        resetProgress()
    }

    private fun clearTape() {
        loadedTzx = null
        currentBlockIndex = 0
        currentPlaybackIndex = 0
        playbackOrder = IntArray(0)
        blockSamples = LongArray(0)
        blockStarts = LongArray(0)
        totalSamples = 0L
        pendingSelectIndices = emptyList()
        pendingSelectPosition = 0
        selectChoices.clear()
        fileName = "No file loaded"
        resetProgress()
    }

    private fun loadTape(uri: Uri) {
        unsupportedTapeMessage = null
        stopAudio(resetPosition = false)
        loading = true
        status = "Loading tape..."
        val token = ++loadToken
        loadFuture = loadExecutor.submit {
            try {
                val bytes = contentResolver.openInputStream(uri)?.use { TzxParser.readBounded(it) }
                    ?: throw TzxFormatException("Could not open the file")
                val name = getFileName(uri)
                val tzx = if (name.endsWith(".tap", ignoreCase = true)) TapParser.parse(bytes) else TzxParser.parse(bytes)
                val indices = tzx.blocks.indices.filter { tzx.blocks[it] is TzxBlock.SelectBlock }
                val prepared = if (indices.isEmpty()) prepareProgress(tzx, emptyMap()) else null
                mainHandler.post {
                    if (!destroyed && token == loadToken) {
                        acceptCandidate(tzx, name, indices, prepared, null)
                    }
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (!destroyed && token == loadToken) {
                        loading = false
                        status = if (e is UnsupportedTzxBlockException) {
                            unsupportedTapeMessage = e.message
                            "Unsupported TZX block - Choose another file"
                        } else "Error: ${e.message}"
                    }
                }
            }
        }
    }

    private fun loadLibraryTape(bytes: ByteArray, entryName: String, onResult: (String?) -> Unit) {
        if (loading || playing || paused || destroyed) {
            onResult("Player is busy")
            return
        }
        loading = true
        val token = ++loadToken
        loadFuture = loadExecutor.submit {
            try {
                val name = entryName.substringAfterLast('/').substringAfterLast('\\')
                val tzx = if (name.endsWith(".tap", ignoreCase = true)) TapParser.parse(bytes) else TzxParser.parse(bytes)
                val indices = tzx.blocks.indices.filter { tzx.blocks[it] is TzxBlock.SelectBlock }
                val prepared = if (indices.isEmpty()) prepareProgress(tzx, emptyMap()) else null
                mainHandler.post {
                    if (!destroyed && token == loadToken) {
                        acceptCandidate(tzx, name, indices, prepared, onResult)
                    }
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (!destroyed && token == loadToken) {
                        loading = false
                        onResult(e.message ?: "Could not load tape")
                    }
                }
            }
        }
    }

    private fun discardPending() {
        pendingTape = null
        pendingName = ""
        pendingResult = null
        pendingSelectIndices = emptyList()
        pendingSelectPosition = 0
        selectChoices.clear()
    }

    private fun acceptCandidate(tzx: TzxFile, name: String, indices: List<Int>, prepared: PreparedTape?, callback: ((String?) -> Unit)?) {
        if (prepared != null) {
            commitCandidate(tzx, name, prepared)
            callback?.invoke(null)
        } else {
            pendingTape = tzx
            pendingName = name
            pendingResult = callback
            pendingSelectIndices = indices
            pendingSelectPosition = 0
            selectChoices.clear()
            status = "Select the tape options"
        }
    }

    private fun commitCandidate(tzx: TzxFile, name: String, prepared: PreparedTape) {
        stopAudio()
        clearTape()
        discardPending()
        unsupportedTapeMessage = null
        loadedTzx = tzx
        fileName = name
        applyPrepared(prepared)
        loading = false
        status = if (name.endsWith(".tap", ignoreCase = true)) "TAP loaded successfully" else "TZX loaded successfully"
    }

    private fun prepareSelectedTape(tzx: TzxFile) {
        val choices = selectChoices.toMap()
        val name = pendingName
        val token = ++loadToken
        loading = true
        status = "Preparing tape..."
        loadFuture = loadExecutor.submit {
            try {
                val prepared = prepareProgress(tzx, choices)
                mainHandler.post {
                    if (!destroyed && token == loadToken) {
                        val callback = pendingResult
                        commitCandidate(tzx, name, prepared)
                        callback?.invoke(null)
                    }
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (!destroyed && token == loadToken) {
                        val callback = pendingResult
                        discardPending()
                        loading = false
                        status = "Error: ${e.message}"
                        callback?.invoke(e.message ?: "Could not prepare TZX")
                    }
                }
            }
        }
    }

    private fun resetProgress() {

        tapeProgress = 0f
        blockProgress = 0f
        elapsedSamples = 0L

        displayedBlock =
            if (loadedTzx == null) 0 else 1
    }

    // -----------------------------------------
    // FORMATO DEL TIEMPO
    // -----------------------------------------

    private fun formatTime(samples: Long): String {

        val seconds =
            (samples.coerceAtLeast(0L) / sampleRate)

        val minutes = seconds / 60
        val remainingSeconds = seconds % 60

        return "%02d:%02d".format(
            minutes,
            remainingSeconds
        )
    }

    // -----------------------------------------
    // ACTUALIZAR INDICADORES
    // -----------------------------------------

    private fun updateProgress(position: Long) {

        if (playbackOrder.isEmpty()) return

        val tzx = loadedTzx ?: return

        if (tzx.blocks.isEmpty()) return

        val safePosition =
            position.coerceIn(0L, totalSamples)

        elapsedSamples = safePosition

        tapeProgress =
            if (totalSamples > 0L) {
                safePosition.toFloat() /
                        totalSamples.toFloat()
            } else {
                1f
            }

        // Localizar el bloque correspondiente
        // a la posición de reproducción.

        var index = playbackOrder.lastIndex

        for (i in playbackOrder.indices) {

            if (safePosition < blockStarts[i + 1]) {
                index = i
                break
            }
        }

        displayedBlock = if (index >= 0) playbackOrder[index] + 1 else 0

        val length = blockSamples[index]

        val positionInsideBlock =
            (safePosition - blockStarts[index])
                .coerceIn(0L, length)

        blockProgress =
            if (length > 0L) {
                positionInsideBlock.toFloat() /
                        length.toFloat()
            } else {
                1f
            }
    }

    // -----------------------------------------
    // CONSULTAR AUDIO REALMENTE REPRODUCIDO
    // -----------------------------------------

    private fun refreshPlaybackProgress(id: Int) {

        if (!isSessionActive(id)) return

        val track = audioTrack ?: return

        val framesPlayed =
            track.playbackHeadPosition.toLong() and
                    0xFFFFFFFFL

        updateProgress(
            sessionStartSample + framesPlayed
        )
    }

    // -----------------------------------------
    // ACTUALIZACIÓN PERIÓDICA DE LA INTERFAZ
    // -----------------------------------------

    private fun startProgressUpdates(id: Int) {

        val updater = object : Runnable {

            override fun run() {

                if (!isSessionActive(id)) return

                refreshPlaybackProgress(id)

                mainHandler.postDelayed(this, 100)
            }
        }

        mainHandler.post(updater)
    }

    // -----------------------------------------
    // CONTROL DE SESIONES
    // -----------------------------------------

    private fun isSessionActive(id: Int): Boolean {
        return playing && sessionId == id
    }

    // -----------------------------------------
    // PAUSA
    // -----------------------------------------

    private val audioManager by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private var focusRequest: AudioFocusRequest? = null
    private var focusListener: AudioManager.OnAudioFocusChangeListener? = null
    private var focusGeneration = 0
    private var receiverRegistered = false
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && playing) {
                pauseAudio()
                status = "Audio disconnected - Press PLAY to resume"
            }
        }
    }

    private fun acquireAudioFocus(): Boolean {
        if (focusListener != null) return true
        val generation = ++focusGeneration
        val listener = AudioManager.OnAudioFocusChangeListener { change ->
            mainHandler.post {
                if (!destroyed && generation == focusGeneration && playing &&
                    (change == AudioManager.AUDIOFOCUS_LOSS ||
                            change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ||
                            change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)) {
                    pauseAudio()
                    status = "Audio focus lost - Press PLAY to resume"
                }
            }
        }
        val result = if (Build.VERSION.SDK_INT >= 26) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(listener, mainHandler).build()
            focusRequest = request
            audioManager.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(listener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
        if (result != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            focusRequest = null
            focusGeneration++
            status = "Audio focus unavailable - Press PLAY to retry"
            return false
        }
        focusListener = listener
        return true
    }

    private fun releaseAudioFocus() {
        focusGeneration++
        val listener = focusListener ?: return
        focusListener = null
        if (Build.VERSION.SDK_INT >= 26) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(listener)
        }
        focusRequest = null
    }

    private fun pauseAudio() {

        if (!playing || paused) return

        paused = true

        audioTrack?.let { track ->

            try {
                track.pause()
            } catch (_: Exception) {
            }
        }

        refreshPlaybackProgress(sessionId)

        releaseAudioFocus()
        status = "Paused"
    }

    // -----------------------------------------
    // CONTINUAR
    // -----------------------------------------

    private fun resumeAudio() {

        if (!playing || !paused) return
        if (!acquireAudioFocus()) return

        try {

            val track = audioTrack
                ?: error("AudioTrack unavailable")

            track.play()

            paused = false
            status = "Playing"

        } catch (e: Exception) {

            stopAudio(resetPosition = false)
            status =
                "Resume error: ${e.message}"
        }
    }

    // -----------------------------------------
    // DETENER Y REBOBINAR
    // -----------------------------------------

    private fun stopAudio(
        resetPosition: Boolean = true
    ) {

        clearMessage()
        releaseAudioFocus()
        sessionId++
        playing = false
        paused = false

        val track = audioTrack
        audioTrack = null

        try {
            track?.pause()
            track?.flush()
        } catch (_: Exception) {
        }

        audioThread?.interrupt()
        audioThread = null

        if (resetPosition) {

            currentBlockIndex = 0
            currentPlaybackIndex = 0
            sessionStartSample = 0L

            resetProgress()
        }
    }

    // Saltar al bloque anterior o siguiente en el orden real de reproducción.
    // Detenemos la sesión para evitar que el hilo anterior siga escribiendo audio.
    private fun skipBlock(direction: Int) {
        if (loadedTzx == null || playbackOrder.isEmpty()) return

        val base = if (playing) {
            // El bloque mostrado refleja la posición audible (AudioTrack).
            val shown = displayedBlock - 1
            val candidate = playbackOrder.indices.firstOrNull {
                playbackOrder[it] == shown && it >= currentPlaybackIndex
            }
            candidate ?: currentPlaybackIndex.coerceIn(playbackOrder.indices)
        } else {
            currentPlaybackIndex.coerceIn(playbackOrder.indices)
        }

        val target = (base + direction).coerceIn(playbackOrder.indices)
        stopAudio(resetPosition = false)
        currentPlaybackIndex = target
        currentBlockIndex = playbackOrder[target]
        sessionStartSample = blockStarts[target]
        updateProgress(sessionStartSample)
        // Permitir seleccionar bloques sin duración.
        displayedBlock = currentBlockIndex + 1
        blockProgress = 0f
        status = "Block ${currentBlockIndex + 1} selected"
    }

    // -----------------------------------------
    // ESPERAR DURANTE PAUSA
    // -----------------------------------------

    private fun waitWhilePaused(id: Int) {

        while (
            isSessionActive(id) &&
            paused
        ) {
            Thread.sleep(10)
        }
    }

    // -----------------------------------------
    // ESPERAR FINAL DEL AUDIO EN COLA
    // -----------------------------------------

    private fun waitForPlayback(
        track: AudioTrack,
        framesWritten: Long,
        id: Int
    ) {

        while (isSessionActive(id)) {

            waitWhilePaused(id)

            if (!isSessionActive(id)) break

            val framesPlayed =
                track.playbackHeadPosition.toLong() and
                        0xFFFFFFFFL

            if (framesPlayed >= framesWritten) {
                break
            }

            Thread.sleep(10)
        }
    }

    // -----------------------------------------
    // REPRODUCIR
    // -----------------------------------------

    private fun playTzx() {
        if (loading) return

        if (playing && paused) {
            resumeAudio()
            return
        }

        if (playing) return

        val tzx = loadedTzx

        if (tzx == null) {

            status =
                "Select a tape file first"

            return
        }

        if (tzx.blocks.isEmpty()) {

            status = "The tape contains no blocks"
            return
        }

        if (currentPlaybackIndex >= playbackOrder.size) {
            currentPlaybackIndex = 0
        }

        if (playbackOrder.isEmpty()) return
        if (!acquireAudioFocus()) return
        val startIndex = currentPlaybackIndex

        sessionStartSample =
            blockStarts[startIndex]

        updateProgress(sessionStartSample)

        sessionId++
        val id = sessionId

        playing = true
        paused = false

        status = "Starting playback..."

        startProgressUpdates(id)

        publishDspConfig()
        val initialConfig = playbackDspConfig
        generalStats = DspStats()
        specialStats = DspStats()

        audioThread = thread(name = "ZXAudio") {

            var lastStatsAt = 0L
            var config = initialConfig
            var dsp = config.general.create(sampleRate)
            var dsp19 = config.special.create(sampleRate)
            var activeDsp = dsp
            var useSpecial = false
            var accumulatedGeneral = DspStats()
            var accumulatedSpecial = DspStats()
            fun refreshDsp() {
                val next = playbackDspConfig
                if (next != config) {
                    accumulatedGeneral += dsp.stats()
                    if (dsp19 !== dsp) accumulatedSpecial += dsp19.stats()
                    dsp = next.general.create(sampleRate)
                    dsp19 = next.special.create(sampleRate)
                    config = next
                    activeDsp = if (useSpecial) dsp19 else dsp
                }
            }
            fun publishStats(force: Boolean = false) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (!force && now - lastStatsAt < 200) return
                lastStatsAt = now
                val g = accumulatedGeneral + dsp.stats()
                val sp = accumulatedSpecial + (if (dsp19 !== dsp) dsp19.stats() else DspStats())
                runOnUiThread {
                    if (sessionId == id) { generalStats = g; specialStats = sp }
                }
            }
            var track: AudioTrack? = null

            var finalStatus = "Stopped"
            var nextIndex = startIndex

            try {

                val minBuffer =
                    AudioTrack.getMinBufferSize(
                        sampleRate,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT
                    )

                if (minBuffer <= 0) {

                    throw IllegalStateException(
                        "Audio buffer unavailable"
                    )
                }

                val localTrack =
                    AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(
                                    AudioAttributes.USAGE_MEDIA
                                )
                                .setContentType(
                                    AudioAttributes.CONTENT_TYPE_MUSIC
                                )
                                .build()
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setSampleRate(sampleRate)
                                .setChannelMask(
                                    AudioFormat.CHANNEL_OUT_MONO
                                )
                                .setEncoding(
                                    AudioFormat.ENCODING_PCM_16BIT
                                )
                                .build()
                        )
                        .setBufferSizeInBytes(
                            maxOf(
                                minBuffer * 2,
                                PulseGenerator.CHUNK_SIZE * 2
                            )
                        )
                        .setTransferMode(
                            AudioTrack.MODE_STREAM
                        )
                        .build()

                track = localTrack

                if (
                    localTrack.state !=
                    AudioTrack.STATE_INITIALIZED
                ) {

                    throw IllegalStateException(
                        "AudioTrack not initialized"
                    )
                }

                if (isSessionActive(id)) {

                    audioTrack = localTrack

                    if (!paused) {
                        localTrack.play()
                    }

                    val generator =
                        PulseGenerator(
                            sampleRate = sampleRate
                        )

                    val buffer =
                        ShortArray(
                            PulseGenerator.CHUNK_SIZE
                        )

                    var framesWritten = 0L
                    var stopAtPause = false

                    for (
                    index in startIndex
                            until playbackOrder.size
                    ) {

                        if (!isSessionActive(id)) break

                        waitWhilePaused(id)

                        if (!isSessionActive(id)) break

                        val sourceIndex = playbackOrder[index]
                        val block = PulseGenerator.effectivePlaybackBlock(tzx.blocks, playbackOrder, index)

                        runOnUiThread {

                            if (
                                isSessionActive(id) &&
                                !paused
                            ) {

                                status =
                                    "Playing block " +
                                            "${sourceIndex + 1} of " +
                                            "${tzx.blocks.size}"
                            }
                        }

                        when (block) {

                            is TzxBlock.StandardSpeedData -> {

                                generator.startStandardBlock(
                                    data = block.data,
                                    pilotCount =
                                        block.pilotCount,
                                    pauseMs = block.pauseMs
                                )
                            }

                            is TzxBlock.TurboSpeedData -> {

                                generator.startTurboBlock(
                                    block
                                )
                            }

                            is TzxBlock.PureData -> {
                                generator.startPureData(block)
                            }

                            is TzxBlock.DirectRecording -> {
                                generator.startDirectRecording(block)
                            }

                            is TzxBlock.CswRecording -> {
                                generator.startCswRecording(block)
                            }

                            is TzxBlock.GeneralizedData -> {
                                generator.startGeneralizedData(block)
                            }

                            is TzxBlock.PureTone -> {

                                generator.startPureTone(block)
                            }

                            is TzxBlock.PulseSequence -> {
                                generator.startPulseSequence(block)
                            }

                            is TzxBlock.SetSignalLevel -> {
                                generator.setSignalLevel(block.level)
                            }

                            is TzxBlock.GroupStart, TzxBlock.GroupEnd,
                            is TzxBlock.LoopStart, TzxBlock.LoopEnd,
                            is TzxBlock.JumpToBlock,
                            is TzxBlock.CallSequence, is TzxBlock.ReturnFromSequence,
                            is TzxBlock.SelectBlock, is TzxBlock.ArchiveInfo,
                            is TzxBlock.TextDescription, is TzxBlock.CustomInfo,
                            is TzxBlock.HardwareInfo, is TzxBlock.GlueBlock, is TzxBlock.IgnoredBlock -> {
                                // Metadatos: no modifican el generador ni emiten muestras.
                            }

                            is TzxBlock.MessageBlock -> {
                                // 0 segundos: detener el avance hasta confirmar.
                                // Otros valores: mostrar durante N segundos sin añadir PCM.
                                if (block.durationSeconds == 0) {
                                    waitForPlayback(localTrack, framesWritten, id)
                                    if (!isSessionActive(id)) break
                                    waitingForMessageConfirmation = true
                                }
                                runOnUiThread {
                                    if (isSessionActive(id)) {
                                        messageToken++
                                        val token = messageToken
                                        messageText = block.message
                                        if (block.durationSeconds > 0) {
                                            mainHandler.postDelayed({
                                                if (messageToken == token && sessionId == id) {
                                                    messageText = null
                                                }
                                            }, block.durationSeconds * 1000L)
                                        }
                                    }
                                }
                                if (block.durationSeconds == 0) {
                                    while (isSessionActive(id) && waitingForMessageConfirmation) {
                                        Thread.sleep(10)
                                    }
                                }
                            }

                            is TzxBlock.StopTape48K -> {
                                if (mode48K) {
                                    // Dejar sonar todo el audio ya escrito antes de detener.
                                    waitForPlayback(localTrack, framesWritten, id)
                                    if (isSessionActive(id)) {
                                        nextIndex = index + 1
                                        stopAtPause = true
                                    }
                                    break
                                }
                                // En 128K no se emiten muestras ni se detiene.
                            }

                            is TzxBlock.Pause -> {

                                if (block.durationMs == 0) {

                                    waitForPlayback(
                                        localTrack,
                                        framesWritten,
                                        id
                                    )

                                    if (isSessionActive(id)) {

                                        nextIndex = index + 1
                                        stopAtPause = true
                                    }

                                    break

                                } else {

                                    generator.startPause(
                                        block.durationMs
                                    )
                                }
                            }
                        }

                        useSpecial = block is TzxBlock.GeneralizedData
                        refreshDsp()
                        val selectedDsp = if (useSpecial) dsp19 else dsp
                        if (selectedDsp !== activeDsp) {
                            selectedDsp.resetFilters()
                            activeDsp = selectedDsp
                        }
                        while (
                            isSessionActive(id) &&
                            !generator.isFinished()
                        ) {

                            waitWhilePaused(id)

                            if (!isSessionActive(id)) break

                            refreshDsp()
                            val count =
                                generator.fillBuffer(buffer)

                            if (count <= 0) break
                            activeDsp.process(buffer, count)
                            publishStats()

                            var offset = 0

                            while (
                                offset < count &&
                                isSessionActive(id)
                            ) {

                                waitWhilePaused(id)

                                if (!isSessionActive(id)) break

                                val written =
                                    localTrack.write(
                                        buffer,
                                        offset,
                                        count - offset,
                                        AudioTrack.WRITE_NON_BLOCKING
                                    )

                                if (written < 0) {

                                    throw IllegalStateException(
                                        "Audio error: $written"
                                    )
                                }

                                if (written == 0) {

                                    Thread.sleep(5)

                                } else {

                                    offset += written
                                    framesWritten += written
                                }
                            }
                        }

                        if (!isSessionActive(id)) break

                        nextIndex = index + 1
                    }

                    if (isSessionActive(id)) {

                        if (stopAtPause) {

                            finalStatus =
                                "Tape paused. " +
                                        "Press PLAY"

                        } else {

                            // Añadir 2 segundos de silencio digital al final de la cinta.
                            // No modificar las pausas internas ni el estado del generador.
                            generator.startFinalSilence()
                            while (isSessionActive(id) && !generator.isFinished()) {
                                waitWhilePaused(id)
                                if (!isSessionActive(id)) break
                                refreshDsp()
                                val count = generator.fillBuffer(buffer)
                                if (count <= 0) break
                                activeDsp.process(buffer, count)
                                publishStats()
                                var offset = 0
                                while (offset < count && isSessionActive(id)) {
                                    waitWhilePaused(id)
                                    if (!isSessionActive(id)) break
                                    val written = localTrack.write(
                                        buffer, offset, count - offset,
                                        AudioTrack.WRITE_NON_BLOCKING
                                    )
                                    if (written < 0) {
                                        throw IllegalStateException("Audio error: $written")
                                    }
                                    if (written == 0) Thread.sleep(5)
                                    else {
                                        offset += written
                                        framesWritten += written
                                    }
                                }
                            }

                            waitForPlayback(
                                localTrack,
                                framesWritten,
                                id
                            )

                            if (isSessionActive(id)) {

                                finalStatus =
                                    "End of tape"

                                nextIndex = 0
                            }
                        }
                    }
                }

            } catch (_: InterruptedException) {

                // Detención solicitada.

            } catch (e: Exception) {

                finalStatus =
                    "Playback error: ${e.message}"

            } finally {
                publishStats(true)

                // Capturar el último punto reproducido
                // antes de liberar AudioTrack.

                val finishedNormally =
                    isSessionActive(id) &&
                            finalStatus == "End of tape"

                track?.let { localTrack ->

                    try {
                        localTrack.pause()
                    } catch (_: Exception) {
                    }

                    if (isSessionActive(id)) {

                        val framesPlayed =
                            localTrack.playbackHeadPosition
                                .toLong() and 0xFFFFFFFFL

                        val position =
                            sessionStartSample + framesPlayed

                        runOnUiThread {

                            if (sessionId == id) {

                                if (finishedNormally) {

                                    updateProgress(
                                        totalSamples
                                    )

                                } else {

                                    updateProgress(position)
                                }
                            }
                        }
                    }

                    try {
                        localTrack.flush()
                    } catch (_: Exception) {
                    }

                    try {
                        localTrack.release()
                    } catch (_: Exception) {
                    }

                    if (audioTrack === localTrack) {
                        audioTrack = null
                    }
                }

                runOnUiThread {

                    if (sessionId == id) {

                        releaseAudioFocus()
                        playing = false
                        paused = false

                        currentPlaybackIndex = nextIndex
                        currentBlockIndex = if (nextIndex in playbackOrder.indices) playbackOrder[nextIndex] else 0
                        status = finalStatus

                        audioThread = null
                    }
                }
            }
        }
    }

    // -----------------------------------------
    // NOMBRE DEL ARCHIVO
    // -----------------------------------------

    private fun getFileName(uri: Uri): String {

        var name = "Tape file"

        contentResolver.query(
            uri,
            null,
            null,
            null,
            null
        )?.use { cursor ->

            val index =
                cursor.getColumnIndex(
                    OpenableColumns.DISPLAY_NAME
                )

            if (
                index >= 0 &&
                cursor.moveToFirst()
            ) {

                name =
                    cursor.getString(index) ?: name
            }
        }

        return name
    }

    // -----------------------------------------
    // INTERFAZ
    // -----------------------------------------

    @Composable
    private fun SpectrumTransportControls(dark: Boolean) {
        val playbackStatus = status
        val ready = !loading && loadedTzx != null && playbackOrder.isNotEmpty()
        val activePlay = playing && !paused
        val activePause = (playing && paused) || playbackStatus.startsWith("Tape paused.")
        Box(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .background(if (dark) Color(0xFF111111) else Color.White).padding(horizontal = 5.dp, vertical = 5.dp)
        ) {
            Canvas(Modifier.matchParentSize()) {
                val stripeWidth = size.width * 0.043f
                val slant = size.width * 0.095f
                val cornerX = size.width - 20.dp.toPx()
                val cornerY = 72.dp.toPx()
                val bottom = cornerY + 22.dp.toPx()
                val top = cornerY - 22.dp.toPx()
                val x = cornerX - 3.5f * stripeWidth - slant / 2f
                listOf(Color(0xFFFF3038), Color(0xFFFFDF00), Color(0xFF50CE37), Color(0xFF22C8EE))
                    .forEachIndexed { i, color ->
                        val left = x + i * stripeWidth
                        drawPath(Path().apply {
                            moveTo(left, bottom)
                            lineTo(left + slant, top)
                            lineTo(left + slant + stripeWidth, top)
                            lineTo(left + stripeWidth, bottom)
                            close()
                        }, color)
                    }
            }
            Row(Modifier.fillMaxWidth().padding(end = 20.dp, bottom = 26.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                SpectrumKey("PREV", Color(0xFFEEEEEE), ready, false, Modifier.weight(1f), dark) { skipBlock(-1) }
                SpectrumKey("STOP", Color(0xFFFF4C42), !loading, false, Modifier.weight(1f), dark) {
                    stopAudio()
                    status = "Stopped - Start of tape"
                }
                SpectrumKey("PLAY", Color(0xFF50CE37), ready, activePlay, Modifier.weight(1f), dark) { playTzx() }
                SpectrumKey("PAUSE", Color(0xFFFFCF35), playing && !paused, activePause, Modifier.weight(1f), dark) { pauseAudio() }
                SpectrumKey("NEXT", Color(0xFF45C6F2), ready, false, Modifier.weight(1f), dark) { skipBlock(1) }
            }
        }
    }

    @Composable
    private fun SpectrumKey(label: String, accent: Color, enabled: Boolean, active: Boolean,
                            modifier: Modifier = Modifier, dark: Boolean, onClick: () -> Unit) {
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val down = pressed || active
        val shape = RoundedCornerShape(6.dp)
        val keyAccent = if (dark) accent else when (label) {
            "PREV" -> Color(0xFF333333)
            "STOP" -> Color(0xFFD32F2F)
            "PLAY" -> Color(0xFF388E18)
            "PAUSE" -> Color(0xFF987000)
            else -> Color(0xFF007B9D)
        }
        val ink = keyAccent.copy(alpha = if (enabled || active) 1f else 0.35f)
        Box(modifier.height(72.dp).clip(shape).background(if (dark) Color(0xFF050505) else Color(0xFFAAAAAA))
            .clickable(interactionSource = interaction, indication = null, enabled = enabled,
                role = Role.Button, onClick = onClick)) {
            Column(
                Modifier.fillMaxWidth().offset(y = if (down) 4.dp else 0.dp).height(68.dp)
                    .clip(shape).background(Brush.verticalGradient(listOf(
                        if (dark) {
                            if (active) accent.copy(alpha = 0.22f) else Color(0xFF343434)
                        } else if (active) { if (label == "PAUSE") Color(0xFFFFF4C2) else Color(0xFFE1F2D9) } else Color(0xFFFAFAFA),
                        if (dark) {
                            if (active) accent.copy(alpha = 0.10f) else Color(0xFF242424)
                        } else if (active) { if (label == "PAUSE") Color(0xFFF4DC83) else Color(0xFFBBDDAA) } else Color(0xFFDADADA))))
                    .border(1.dp, if (active) keyAccent else if (dark) Color(0xFF505050) else Color(0xFFB5B5B5), shape),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Canvas(Modifier.size(27.dp)) {
                    val w = size.width
                    val h = size.height
                    val symbol = if (label == "NEXT") (if (dark) Color(0xFFEEEEEE) else Color(0xFF333333)).copy(alpha = ink.alpha) else ink
                    fun triangle(left: Float, right: Float) {
                        drawPath(Path().apply {
                            moveTo(w * left, h * 0.08f)
                            lineTo(w * right, h * 0.5f)
                            lineTo(w * left, h * 0.92f)
                            close()
                        }, symbol)
                    }
                    when (label) {
                        "PREV" -> {
                            drawRect(symbol, Offset(w * .08f, h * .12f), Size(w * .15f, h * .76f))
                            triangle(.92f, .29f)
                        }
                        "NEXT" -> {
                            triangle(.08f, .71f)
                            drawRect(symbol, Offset(w * .77f, h * .12f), Size(w * .15f, h * .76f))
                        }
                        "PLAY" -> triangle(.18f, .9f)
                        "STOP" -> drawRect(symbol, Offset(w * .16f, h * .16f), Size(w * .68f, h * .68f))
                        "PAUSE" -> {
                            drawRect(symbol, Offset(w * .18f, h * .08f), Size(w * .24f, h * .84f))
                            drawRect(symbol, Offset(w * .58f, h * .08f), Size(w * .24f, h * .84f))
                        }
                    }
                }
                Spacer(Modifier.height(5.dp))
                Text(label, color = ink, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, softWrap = false)
            }
        }
    }

    @Composable
    private fun AudioSettingsDialog(onClose: () -> Unit) {
        val tape = loadedTzx
        val hasBlock19 = remember(tape) {
            tape?.blocks?.any { it is TzxBlock.GeneralizedData } == true
        }
        // Never edit the special profile when the current tape has no 0x19 blocks.
        var requestedEdit19 by remember(tape) { mutableStateOf(false) }
        val edit19 = hasBlock19 && requestedEdit19
        var profilesExpanded by remember { mutableStateOf(false) }
        var showSaveProfile by remember { mutableStateOf(false) }
        var profileName by remember { mutableStateOf("") }
        var deleteProfileName by remember { mutableStateOf<String?>(null) }
        val editable = !playing || paused
        val activeName = selectedDspProfileName
        val savedSnapshot = activeName?.let { savedDspProfiles[it] }
        val namedProfileModified = savedSnapshot != null && savedSnapshot != currentDspSnapshot()
        val profile = if (edit19) specialDsp else generalDsp
        val stats = if (edit19) specialStats else generalStats
        val customEditable = editable && selectedPreset == "Custom"
        fun update(value: DspProfile) {
            if (!customEditable) return
            val custom = value.copy(mode = "Custom")
            if (edit19) { customSpecial = custom; specialDsp = customSpecial }
            else { customGeneral = custom; generalDsp = customGeneral }
            publishDspConfig()
            persistDsp()
        }
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text("Audio DSP") },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            OutlinedButton(
                                onClick = { profilesExpanded = true },
                                enabled = editable && savedDspProfiles.isNotEmpty(),
                                shape = RoundedCornerShape(6.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(activeName?.let { if (namedProfileModified) "$it *" else it } ?: "Saved profiles",
                                    fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f))
                                Text("▾", modifier = Modifier.padding(start = 4.dp))
                            }
                            DropdownMenu(expanded = profilesExpanded, onDismissRequest = { profilesExpanded = false }) {
                                for (name in savedDspProfiles.keys.sortedWith(String.CASE_INSENSITIVE_ORDER)) {
                                    DropdownMenuItem(
                                        text = { Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                            fontWeight = if (name == activeName) FontWeight.Bold else FontWeight.Normal) },
                                        enabled = editable,
                                        onClick = { profilesExpanded = false; loadNamedDspProfile(name) }
                                    )
                                }
                                if (activeName != null) {
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("Delete selected profile", color = MaterialTheme.colorScheme.error) },
                                        enabled = editable,
                                        onClick = { profilesExpanded = false; deleteProfileName = activeName }
                                    )
                                }
                            }
                        }
                        Button(onClick = {
                            profileName = activeName.orEmpty()
                            showSaveProfile = true
                        }, enabled = editable, shape = RoundedCornerShape(6.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                            Text("SAVE", fontSize = 12.sp)
                        }
                    }
                    if (namedProfileModified) {
                        Text("* Unsaved changes", style = MaterialTheme.typography.bodySmall)
                    }
                    Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                        if (hasBlock19) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                FilterChip(selected = !edit19, onClick = { requestedEdit19 = false }, label = { Text("General") })
                                FilterChip(selected = edit19, onClick = { requestedEdit19 = true }, label = { Text("Block 0x19") })
                            }
                        }
                        if (!editable) Text("Pause or stop playback to change settings.")
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Equalizer", modifier = Modifier.weight(1f))
                            Text(if (dspEnabled) "ON" else "OFF", modifier = Modifier.padding(end = 8.dp))
                            Switch(checked = dspEnabled, enabled = editable, onCheckedChange = {
                                dspEnabled = it
                                publishDspConfig()
                                persistDsp()
                            }, modifier = Modifier.semantics { contentDescription = "Equalizer" })
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            for (mode in listOf("Low", "Medium", "High", "Custom")) {
                                val selected = selectedPreset == mode
                                Button(onClick = { selectPreset(mode) }, enabled = editable,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 1.dp, vertical = 4.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )) {
                                    Text(mode, fontSize = 10.sp, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                        if (!dspEnabled) Text("DSP bypassed. Profile settings are retained.")
                        if (selectedPreset != "Custom") Text("Select Custom to edit DSP values.")
                        Text("Preamp: ${profile.preamp} dB")
                        Slider(value = profile.preamp.toFloat(), valueRange = -12f..12f, steps = 23,
                            enabled = customEditable, onValueChange = { update(profile.copy(preamp = it.roundToInt())) })
                        Text("Band gains (individual, approximate combined response)")
                        AudioDsp.frequencies.forEachIndexed { index, hz ->
                            val db = if (profile.mode == "Off") 0 else profile.bands[index]
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("$hz Hz", style = MaterialTheme.typography.bodySmall)
                                Text("$db dB", style = MaterialTheme.typography.bodySmall)
                            }
                            Slider(value = db.toFloat(), valueRange = -12f..12f, steps = 23,
                                enabled = customEditable, onValueChange = { value ->
                                    update(profile.copy(mode = "Custom", bands = profile.bands.toMutableList().apply { set(index, value.roundToInt()) }))
                                })
                        }
                        Text("Filter Q: %.3f".format(profile.q))
                        Slider(value = profile.q.toFloat(), valueRange = 0.5f..5f, enabled = customEditable,
                            onValueChange = { update(profile.copy(q = it.toDouble())) })
                        for (values in listOf(listOf(kotlin.math.sqrt(2.0), 2.0, 2.5), listOf(3.0, 4.0))) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (q in values) FilterChip(selected = profile.q.toFloat() == q.toFloat(), enabled = customEditable,
                                    onClick = { update(profile.copy(q = q)) }, label = { Text("%.3f".format(q)) })
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = profile.limiter, enabled = customEditable, onCheckedChange = { update(profile.copy(limiter = it)) })
                            Text("Soft peak limiter")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = profile.silence, enabled = customEditable, onCheckedChange = { update(profile.copy(silence = it)) })
                            Text("Preserve digital silence")
                        }
                        HorizontalDivider()
                        Text("Signal monitoring (session, before limiter)")
                        Text("Peak: ${stats.dbfs} dBFS")
                        Text("Over full scale: %.2f%% (%d / %d)".format(stats.percent, stats.clipped, stats.samples))
                        LinearProgressIndicator(progress = { (stats.percent / 100).toFloat() }, modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            dismissButton = { TextButton(enabled = customEditable, onClick = { update(presetProfile("Low", edit19).copy(mode = "Custom")) }) { Text("RESET") } },
            confirmButton = { TextButton(onClick = onClose) { Text("CLOSE") } }
        )

        if (showSaveProfile) {
            val cleanName = profileName.trim()
            val validName = DspSavedProfiles.validName(cleanName)
            val existing = existingDspProfileName(cleanName)
            AlertDialog(
                onDismissRequest = { showSaveProfile = false },
                title = { Text("Save DSP profile") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = profileName,
                            onValueChange = { profileName = it },
                            label = { Text("Profile name") },
                            placeholder = { Text("e.g. Knight Lore") },
                            singleLine = true,
                            isError = profileName.isNotBlank() && !validName,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (profileName.isNotBlank() && !validName) {
                            Text("Enter a name of up to 64 characters.", color = MaterialTheme.colorScheme.error)
                        }
                        Text(if (hasBlock19) {
                            "Saves General and Block 0x19 settings. Enter a new name to create another profile."
                        } else {
                            "Saves the current DSP configuration. Enter a new name to create another profile."
                        })
                        if (existing != null) {
                            Text("A profile named ‘$existing’ already exists. Replace its saved settings?",
                                color = MaterialTheme.colorScheme.error)
                        }
                    }
                },
                dismissButton = { TextButton(onClick = { showSaveProfile = false }) { Text("CANCEL") } },
                confirmButton = {
                    TextButton(enabled = editable && validName, onClick = {
                        if (saveNamedDspProfile(cleanName, overwrite = existing != null)) showSaveProfile = false
                    }) { Text(if (existing == null) "SAVE" else "REPLACE") }
                }
            )
        }

        deleteProfileName?.let { name ->
            AlertDialog(
                onDismissRequest = { deleteProfileName = null },
                title = { Text("Delete DSP profile?") },
                text = { Text("Delete ‘$name’? The current EQ settings will not change.") },
                dismissButton = { TextButton(onClick = { deleteProfileName = null }) { Text("CANCEL") } },
                confirmButton = {
                    TextButton(enabled = editable, onClick = {
                        if (deleteNamedDspProfile(name)) deleteProfileName = null
                    }) { Text("DELETE", color = MaterialTheme.colorScheme.error) }
                }
            )
        }
    }

    private fun openHelpLink(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            Toast.makeText(this, "No browser available", Toast.LENGTH_SHORT).show()
        }
    }

    @Composable
    private fun HelpDialog(onClose: () -> Unit) {
        var tab by remember { mutableIntStateOf(0) }
        val tabs = listOf("README", "About", "GitHub")
        val repository = "https://github.com/juanpuertolla/TZX-Tape-Player"
        val version = remember {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "Unknown"
        }
        val readme = remember {
            runCatching {
                assets.open("README.md").bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrElse { "README.md could not be loaded." }
        }
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text("Help") },
            text = {
                Column {
                    TabRow(selectedTabIndex = tab) {
                        tabs.forEachIndexed { index, label ->
                            Tab(selected = tab == index, onClick = { tab = index },
                                text = { Text(label, maxLines = 1, fontSize = 12.sp) })
                        }
                    }
                    key(tab) {
                        Column(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)
                                .verticalScroll(rememberScrollState()).padding(top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            when (tab) {
                                0 -> ReadmeContent(readme)
                                1 -> {
                                    Text("ZX Spectrum Tape Player", style = MaterialTheme.typography.titleLarge)
                                    Text("Version $version")
                                    Text("An Android TAP and TZX tape player designed for real ZX Spectrum computers.")
                                    Text("Project: juanpuertolla")
                                    Text("Kotlin · Jetpack Compose")
                                    Text("PCM Mono · $sampleRate Hz · 16 bits")
                                    Text("Thanks to the authors of the TZX specification, Gerton Lunter for WinZ80, ZXInfo, ZXDB, Spectrum Computing, and the ZX Spectrum preservation community.")
                                    Text("Free for personal, non-commercial use only. Modified versions may not be distributed without prior written permission. Third-party content retains its own rights.")
                                    TextButton(onClick = { openHelpLink("$repository/blob/master/LICENSE") }) { Text("Personal Use License") }
                                }
                                2 -> {
                                    TextButton(onClick = { openHelpLink(repository) }) { Text("Project repository") }
                                    TextButton(onClick = { openHelpLink("$repository/releases") }) { Text("Latest releases") }
                                    TextButton(onClick = { openHelpLink("$repository/issues") }) { Text("Report an issue") }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onClose) { Text("CLOSE") } }
        )
    }

    // Lightweight rendering for the Markdown used in the bundled README.
    @Composable
    private fun ReadmeContent(markdown: String) {
        val lines = remember(markdown) { markdown.lines() }
        var inCode = false
        for (raw in lines) {
            val line = raw.trim()
            if (line.startsWith("```")) {
                inCode = !inCode
                continue
            }
            if (line.isBlank() || line.startsWith("![")) continue
            if (inCode) {
                Text(raw, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall)
                continue
            }
            val plain = line.replace("**", "").replace("`", "")
            when {
                line.startsWith("# ") -> Text(plain.removePrefix("# "), style = MaterialTheme.typography.titleLarge)
                line.startsWith("## ") -> Text(plain.removePrefix("## "), style = MaterialTheme.typography.titleMedium)
                line.startsWith("|") -> {
                    val cells = plain.trim('|').split('|').map { it.trim() }
                    if (!cells.all { cell -> cell.all { it == '-' || it == ':' || it == ' ' } }) {
                        Text(cells.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    }
                }
                else -> {
                    val linkPattern = Regex("\\[([^\\]]+)\\]\\((https?://[^)]+)\\)")
                    val readable = linkPattern.replace(plain) { it.groupValues[1] }
                    Text(if (readable.startsWith("- ")) "• " + readable.drop(2) else readable,
                        style = MaterialTheme.typography.bodyMedium)
                    linkPattern.findAll(plain).forEach { match ->
                        val url = match.groupValues[2]
                        TextButton(onClick = { openHelpLink(url) }) { Text(match.groupValues[1]) }
                    }
                }
            }
        }
    }

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {

        super.onCreate(savedInstanceState)
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else {
            @Suppress("DEPRECATION")
            registerReceiver(noisyReceiver, filter)
        }
        receiverRegistered = true

        loadDspPreferences()

        setContent {

            val systemDark = isSystemInDarkTheme()
            var darkOverride by remember { mutableStateOf<Boolean?>(null) }
            val dark = darkOverride ?: systemDark

            val sinclairScheme = if (dark) darkColorScheme(
                primary = Color(0xFFE48689), onPrimary = Color(0xFF481015),
                primaryContainer = Color(0xFF642329), onPrimaryContainer = Color(0xFFFFDADB),
                secondary = Color(0xFFE4B5B6), onSecondary = Color(0xFF4A2023),
                secondaryContainer = Color(0xFF50272A), onSecondaryContainer = Color(0xFFF5DCDD),
                tertiary = Color(0xFFDCA4A8), onTertiary = Color(0xFF482024),
                tertiaryContainer = Color(0xFF5A292D), onTertiaryContainer = Color(0xFFF8D9DB),
                surfaceTint = Color(0xFFE48689), inversePrimary = Color(0xFF8C2026),
                surfaceVariant = Color(0xFF4D3D3E), onSurfaceVariant = Color(0xFFDEC4C5)
            ) else lightColorScheme(
                primary = Color(0xFF8C2026), onPrimary = Color.White,
                primaryContainer = Color(0xFFFFDADB), onPrimaryContainer = Color(0xFF481015),
                secondary = Color(0xFF85464A), onSecondary = Color.White,
                secondaryContainer = Color(0xFFF1D9DA), onSecondaryContainer = Color(0xFF4A2023),
                tertiary = Color(0xFF88484D), onTertiary = Color.White,
                tertiaryContainer = Color(0xFFF4DADB), onTertiaryContainer = Color(0xFF482024),
                surfaceTint = Color(0xFF8C2026), inversePrimary = Color(0xFFE48689),
                surfaceVariant = Color(0xFFF0E2E2), onSurfaceVariant = Color(0xFF4D3D3E),
                background = Color.White, surface = Color.White
            )
            MaterialTheme(colorScheme = sinclairScheme) {
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {

                    var showLibrary by remember { mutableStateOf(false) }
                    var favoritesOnly by remember { mutableStateOf(false) }
                    val favorites = remember { ZxFavorites(this@MainActivity) }
                    val libraryCache = remember { ZxLibraryCache() }
                    var showHelp by remember { mutableStateOf(false) }
                    if (showHelp) HelpDialog(onClose = { showHelp = false })
                    var showAudioSettings by remember { mutableStateOf(false) }
                    if (showAudioSettings) AudioSettingsDialog { showAudioSettings = false }

                    val filePicker =
                        rememberLauncherForActivityResult(
                            contract =
                                ActivityResultContracts.OpenDocument()
                        ) { uri ->

                            if (uri != null) {

                                loadTape(uri)
                            }
                        }

                    unsupportedTapeMessage?.let { message ->
                        AlertDialog(
                            onDismissRequest = { unsupportedTapeMessage = null },
                            title = { Text("Unsupported TZX file") },
                            text = { Text(message) },
                            confirmButton = {
                                TextButton(onClick = {
                                    unsupportedTapeMessage = null
                                    filePicker.launch(arrayOf("*/*"))
                                }) { Text("CHOOSE ANOTHER FILE") }
                            },
                            dismissButton = {
                                TextButton(onClick = { unsupportedTapeMessage = null }) { Text("CLOSE") }
                            }
                        )
                    }

                    customInfoDialog?.let { info ->
                        var hex by remember(info) { mutableStateOf(false) }
                        val content = remember(info, hex) {
                            if (hex) info.data.joinToString(" ") { "%02X".format(it.toInt() and 255) }
                            else normalizeTzxText(info.data.joinToString("") {
                                val c = (it.toInt() and 255).toChar()
                                if (c == '\n' || c == '\r' || c == '\t' || !c.isISOControl()) c.toString()
                                else "·"
                            })
                        }
                        AlertDialog(
                            onDismissRequest = { customInfoDialog = null },
                            title = { Text(info.identifier.trimEnd(' ', '\u0000')) },
                            text = {
                                Column {
                                    Text("${info.data.size} bytes")
                                    Row {
                                        TextButton(onClick = { hex = false }) { Text("TEXT") }
                                        TextButton(onClick = { hex = true }) { Text("HEX") }
                                    }
                                    androidx.compose.foundation.text.selection.SelectionContainer {
                                        Text(content.ifEmpty { "(no data)" },
                                            modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                                    }
                                }
                            },
                            confirmButton = { TextButton(onClick = { customInfoDialog = null }) { Text("CLOSE") } }
                        )
                    }

                    // Diálogo TZX 0x31. Los mensajes temporizados no bloquean el audio.
                    messageText?.let { message ->
                        AlertDialog(
                            onDismissRequest = {
                                if (!waitingForMessageConfirmation) clearMessage()
                            },
                            title = { Text("TZX tape message") },
                            text = { Text(message) },
                            confirmButton = {
                                TextButton(onClick = { clearMessage() }) { Text("OK") }
                            }
                        )
                    }

                    // Mostrar las opciones TZX 0x28 antes de calcular el recorrido.
                    val selectionIndex = pendingSelectIndices.getOrNull(pendingSelectPosition)
                    val selectionBlock = selectionIndex?.let { idx ->
                        pendingTape?.blocks?.getOrNull(idx) as? TzxBlock.SelectBlock
                    }
                    if (selectionIndex != null && selectionBlock != null) {
                        AlertDialog(
                            onDismissRequest = ::cancelLoad,
                            title = { Text("TZX selection · block ${selectionIndex + 1}") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    selectionBlock.options.forEachIndexed { optionIndex, option ->
                                        TextButton(
                                            onClick = {
                                                selectChoices[selectionIndex] = optionIndex
                                                if (pendingSelectPosition + 1 < pendingSelectIndices.size) {
                                                    pendingSelectPosition++
                                                } else {
                                                    pendingSelectIndices = emptyList()
                                                    pendingSelectPosition = 0
                                                    pendingTape?.let { prepareSelectedTape(it) }
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(option.description.ifBlank { "Option ${optionIndex + 1}" })
                                        }
                                    }
                                }
                            },
                            confirmButton = {},
                            dismissButton = { TextButton(onClick = ::cancelLoad) { Text("CANCEL") } }
                        )
                    }

                    Box(
                        modifier = Modifier.fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .safeDrawingPadding()
                    ) {
                    if (showLibrary) {
                        ZxLibraryScreen(favorites = favorites, favoritesOnly = favoritesOnly, cache = libraryCache, onClose = { showLibrary = false }, onCancelLoad = ::cancelLoad, onLoad = ::loadLibraryTape)
                    } else
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .verticalScroll(rememberScrollState())
                            .padding(24.dp),
                        horizontalAlignment =
                            Alignment.CenterHorizontally,
                        verticalArrangement =
                            Arrangement.Center
                    ) {

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { darkOverride = !dark },
                                modifier = Modifier.size(48.dp)
                                    .semantics { contentDescription = if (dark) "Switch to light mode" else "Switch to dark mode" }
                            ) {
                                Box(
                                    modifier = Modifier.size(32.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(Color.Black),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (dark) {
                                        Canvas(modifier = Modifier.size(23.dp)) {
                                            val yellow = Color(0xFFFFD600)
                                            val r = size.minDimension / 2f
                                            drawCircle(yellow, radius = r * 0.48f)
                                            repeat(8) { i ->
                                                val angle = i * Math.PI / 4.0
                                                val x = kotlin.math.cos(angle).toFloat()
                                                val y = kotlin.math.sin(angle).toFloat()
                                                drawLine(yellow,
                                                    center + Offset(x * r * 0.66f, y * r * 0.66f),
                                                    center + Offset(x * r * 0.92f, y * r * 0.92f),
                                                    strokeWidth = r * 0.13f,
                                                    cap = androidx.compose.ui.graphics.StrokeCap.Round)
                                            }
                                        }
                                    } else {
                                        Canvas(modifier = Modifier.size(26.dp)) {
                                            val r = size.minDimension / 2f
                                            drawCircle(Color.White, radius = r * 0.88f)
                                            drawCircle(Color.Black, radius = r * 0.79f,
                                                center = center + Offset(r * 0.42f, -r * 0.40f))
                                        }
                                    }
                                }
                            }
                            IconButton(
                                onClick = { showAudioSettings = true },
                                modifier = Modifier.size(48.dp)
                                    .semantics { contentDescription = "Audio settings" }
                            ) {
                                val iconColor = LocalContentColor.current
                                Canvas(modifier = Modifier.size(26.dp)) {
                                    val radius = size.width * 0.105f
                                    val stroke = 1.8.dp.toPx()
                                    val top = size.height * 0.08f
                                    val bottom = size.height * 0.92f
                                    val positions = listOf(0.18f, 0.50f, 0.82f)
                                    val knobs = listOf(0.32f, 0.70f, 0.43f)
                                    positions.forEachIndexed { index, position ->
                                        val x = size.width * position
                                        val y = size.height * knobs[index]
                                        drawLine(iconColor, Offset(x, top), Offset(x, y - radius),
                                            strokeWidth = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                                        drawLine(iconColor, Offset(x, y + radius), Offset(x, bottom),
                                            strokeWidth = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                                        drawCircle(iconColor, radius = radius, center = Offset(x, y),
                                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke))
                                    }
                                }
                            }
                            IconButton(
                                onClick = { showHelp = true },
                                modifier = Modifier.size(48.dp)
                                    .semantics { contentDescription = "Help" }
                            ) {
                                Text("?", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        Spacer(
                            Modifier.height(12.dp)
                        )

                        Text(
                            "ZX Spectrum Tape Player",
                            style = MaterialTheme.typography.titleLarge,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(
                            Modifier.height(20.dp)
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("Spectrum: ${if (mode48K) "48K" else "128K"}")
                            Switch(
                                checked = mode48K,
                                colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFFB52B32), checkedThumbColor = Color.White, uncheckedThumbColor = Color(0xFFB52B32), uncheckedBorderColor = Color(0xFFB52B32)),
                                onCheckedChange = { mode48K = it },
                                enabled = !playing
                            )
                        }

                        Spacer(Modifier.height(12.dp))

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Button(modifier = Modifier.weight(1f), contentPadding = PaddingValues(2.dp), shape = RoundedCornerShape(6.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB52B32), contentColor = Color.White), enabled = !loading, onClick = { filePicker.launch(arrayOf("*/*")) }) {
                                Text(if (loading) "LOADING..." else "OPEN TAPE", style = MaterialTheme.typography.labelSmall)
                            }
                            Button(shape = RoundedCornerShape(6.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB52B32), contentColor = Color.White), enabled = !loading && !playing && !paused, modifier = Modifier.weight(1f), contentPadding = PaddingValues(2.dp), onClick = { favoritesOnly = false; showLibrary = true }) {
                                Text("ZX LIBRARY", style = MaterialTheme.typography.labelSmall)
                            }
                            Button(modifier = Modifier.weight(1f), contentPadding = PaddingValues(2.dp), shape = RoundedCornerShape(6.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB52B32), contentColor = Color.White), enabled = !loading && !playing && !paused, onClick = { favoritesOnly = true; showLibrary = true }) {
                                Text("FAVORITES", style = MaterialTheme.typography.labelSmall)
                            }
                        }

                        if (loading) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            TextButton(onClick = ::cancelLoad) { Text("CANCEL") }
                        }
                        Spacer(
                            Modifier.height(8.dp)
                        )

                        Text(
                            fileName,
                            style =
                                MaterialTheme.typography.bodyMedium
                        )

                        Spacer(
                            Modifier.height(20.dp)
                        )

                        // -----------------------------
                        // PROGRESO TOTAL
                        // -----------------------------

                        Text(
                            "TAPE PROGRESS",
                            style =
                                MaterialTheme.typography.labelMedium
                        )

                        Spacer(
                            Modifier.height(6.dp)
                        )

                        LinearProgressIndicator(
                            progress = { tapeProgress },
                            color = Color(0xFFB52B32),
                            trackColor = if (dark) Color(0xFF50272A) else Color(0xFFF1D9DA),
                            modifier = Modifier.fillMaxWidth()
                        )


                        Spacer(
                            Modifier.height(12.dp)
                        )

                        // -----------------------------
                        // PROGRESO DEL BLOQUE
                        // -----------------------------

                        val blockCount =
                            loadedTzx?.blocks?.size ?: 0

                        Text(
                            "BLOCK $displayedBlock OF $blockCount",
                            style =
                                MaterialTheme.typography.labelMedium
                        )

                        Spacer(
                            Modifier.height(6.dp)
                        )

                        LinearProgressIndicator(
                            progress = { blockProgress },
                            color = Color(0xFFB52B32),
                            trackColor = if (dark) Color(0xFF50272A) else Color(0xFFF1D9DA),
                            modifier = Modifier.fillMaxWidth()
                        )


                        Spacer(
                            Modifier.height(12.dp)
                        )

                        // -----------------------------
                        // TIEMPO
                        // -----------------------------

                        Text(
                            "TIME: " +
                                    "${formatTime(elapsedSamples)} / " +
                                    formatTime(totalSamples),
                            style =
                                MaterialTheme.typography.bodyMedium
                        )

                        Spacer(
                            Modifier.height(20.dp)
                        )

                        // -----------------------------
                        // CONTROLES
                        // -----------------------------

                        SpectrumTransportControls(dark)

                        Text(
                            describeBlock(displayedBlock - 1),
                            modifier = Modifier.fillMaxWidth(),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        val archiveBlocks = remember(loadedTzx) {
                            loadedTzx?.blocks.orEmpty().filterIsInstance<TzxBlock.ArchiveInfo>()
                        }
                        val hardwareBlocks = remember(loadedTzx) {
                            loadedTzx?.blocks.orEmpty().filterIsInstance<TzxBlock.HardwareInfo>()
                        }
                        if (archiveBlocks.isNotEmpty() || hardwareBlocks.isNotEmpty()) {
                            ElevatedCard(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer)) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                                    Text("Game Info", style = MaterialTheme.typography.titleSmall)
                                    val scroll = key(loadedTzx) { rememberScrollState() }
                                    val thumbColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    Box(modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp)) {
                                        Column(modifier = Modifier.fillMaxWidth().padding(end = 12.dp).verticalScroll(scroll),
                                            verticalArrangement = Arrangement.spacedBy(0.dp)) {
                                            archiveBlocks.forEachIndexed { index, archive ->
                                                if (index > 0) HorizontalDivider(modifier = Modifier.padding(vertical = 3.dp))
                                                archive.entries.forEach { entry ->
                                                    val label = when (entry.type) {
                                                        0 -> "Title"
                                                        1 -> "Publisher"
                                                        2 -> "Author"
                                                        3 -> "Year"
                                                        4 -> "Language"
                                                        5 -> "Type"
                                                        6 -> "Price"
                                                        7 -> "Protection / loader"
                                                        8 -> "Origin"
                                                        255 -> "Comments"
                                                        else -> "Type 0x%02X".format(entry.type)
                                                    }
                                                    Text("$label: ${entry.text}", style = MaterialTheme.typography.bodySmall,
                                                        lineHeight = 15.sp)
                                                }
                                            }
                                            hardwareBlocks.forEachIndexed { index, hardware ->
                                                if (archiveBlocks.isNotEmpty() || index > 0) {
                                                    HorizontalDivider(modifier = Modifier.padding(vertical = 3.dp))
                                                }
                                                Text("Hardware", style = MaterialTheme.typography.labelMedium)
                                                hardware.entries.forEach { entry ->
                                                    Text("${entry.category}: ${entry.device} - ${entry.status}",
                                                        style = MaterialTheme.typography.bodySmall, lineHeight = 15.sp)
                                                }
                                            }
                                        }
                                        Canvas(modifier = Modifier.matchParentSize()) {
                                            val max = scroll.maxValue
                                            if (max > 0 && max != Int.MAX_VALUE && size.height > 0f) {
                                                val thumb = (size.height * size.height / (size.height + max)).coerceIn(minOf(12.dp.toPx(), size.height), size.height)
                                                val y = (size.height - thumb) * scroll.value.toFloat() / max
                                                val w = 4.dp.toPx()
                                                drawRect(thumbColor.copy(alpha = 0.18f), Offset(size.width - w, 0f), Size(w, size.height))
                                                drawRect(thumbColor, Offset(size.width - w, y), Size(w, thumb))
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(
                            Modifier.height(20.dp)
                        )

                        Text(
                            "Status: $status",
                            style =
                                MaterialTheme.typography.bodySmall
                        )
                    }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        destroyed = true
        loadToken++
        loadFuture?.cancel(true)
        loadExecutor.shutdownNow()
        if (receiverRegistered) {
            unregisterReceiver(noisyReceiver)
            receiverRegistered = false
        }
        stopAudio()

        super.onDestroy()
    }
}
