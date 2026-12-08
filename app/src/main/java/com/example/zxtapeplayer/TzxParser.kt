package com.example.zxtapeplayer

import java.nio.charset.StandardCharsets
import java.io.ByteArrayInputStream
import java.util.zip.InflaterInputStream

open class TzxFormatException(message: String) : Exception(message)

class UnsupportedTzxBlockException(
    val blockId: Int, val blockNumber: Int, val blockOffset: Int, description: String
) : TzxFormatException(
    "Block #$blockNumber (0x${blockId.toString(16).uppercase().padStart(2, '0')}) - $description " +
            "is not supported (file offset $blockOffset). Please choose another TZX file."
)

data class TzxFile(
    val majorVersion: Int,
    val minorVersion: Int,
    val blocks: List<TzxBlock>
)

sealed class TzxBlock {
    // Bloque sin audio: conserva el índice físico del fichero.
    data class IgnoredBlock(val blockId: Int) : TzxBlock()

    data class GlueBlock(val majorVersion: Int, val minorVersion: Int) : TzxBlock()

    data class StandardSpeedData(
        val pauseMs: Int,
        val data: ByteArray,
        val pilotCount: Int
    ) : TzxBlock() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is StandardSpeedData) return false
            return             pauseMs == other.pauseMs &&
                    data.contentEquals(other.data) &&
                    pilotCount == other.pilotCount
        }

        override fun hashCode(): Int {
            var result = pauseMs.hashCode()
            result = 31 * result + data.contentHashCode()
            result = 31 * result + pilotCount.hashCode()
            return result
        }
    }

    data class TurboSpeedData(
        val pilotPulseLength: Int,
        val syncFirstPulseLength: Int,
        val syncSecondPulseLength: Int,
        val zeroBitPulseLength: Int,
        val oneBitPulseLength: Int,
        val pilotPulseCount: Int,
        val usedBitsLastByte: Int,
        val pauseMs: Int,
        val data: ByteArray
    ) : TzxBlock() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is TurboSpeedData) return false
            return             pilotPulseLength == other.pilotPulseLength &&
                    syncFirstPulseLength == other.syncFirstPulseLength &&
                    syncSecondPulseLength == other.syncSecondPulseLength &&
                    zeroBitPulseLength == other.zeroBitPulseLength &&
                    oneBitPulseLength == other.oneBitPulseLength &&
                    pilotPulseCount == other.pilotPulseCount &&
                    usedBitsLastByte == other.usedBitsLastByte &&
                    pauseMs == other.pauseMs &&
                    data.contentEquals(other.data)
        }

        override fun hashCode(): Int {
            var result = pilotPulseLength.hashCode()
            result = 31 * result + syncFirstPulseLength.hashCode()
            result = 31 * result + syncSecondPulseLength.hashCode()
            result = 31 * result + zeroBitPulseLength.hashCode()
            result = 31 * result + oneBitPulseLength.hashCode()
            result = 31 * result + pilotPulseCount.hashCode()
            result = 31 * result + usedBitsLastByte.hashCode()
            result = 31 * result + pauseMs.hashCode()
            result = 31 * result + data.contentHashCode()
            return result
        }
    }

    // 0x12: tren de pulsos idénticos, medidos en T-states.
    data class PureTone(
        val pulseLength: Int,
        val pulseCount: Int
    ) : TzxBlock()

    // 0x13: secuencia de pulsos de duraciones individuales.
    data class PulseSequence(
        val pulseLengths: List<Int>
    ) : TzxBlock()

    // 0x14: datos sin piloto ni pulsos de sincronización.
    data class PureData(
        val zeroBitPulseLength: Int,
        val oneBitPulseLength: Int,
        val usedBitsLastByte: Int,
        val pauseMs: Int,
        val data: ByteArray
    ) : TzxBlock() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is PureData) return false
            return             zeroBitPulseLength == other.zeroBitPulseLength &&
                    oneBitPulseLength == other.oneBitPulseLength &&
                    usedBitsLastByte == other.usedBitsLastByte &&
                    pauseMs == other.pauseMs &&
                    data.contentEquals(other.data)
        }

        override fun hashCode(): Int {
            var result = zeroBitPulseLength.hashCode()
            result = 31 * result + oneBitPulseLength.hashCode()
            result = 31 * result + usedBitsLastByte.hashCode()
            result = 31 * result + pauseMs.hashCode()
            result = 31 * result + data.contentHashCode()
            return result
        }
    }

    // 0x15: grabación directa. Cada bit representa el nivel de la señal
    // durante tStatesPerSample T-states (MSB primero).
    data class DirectRecording(
        val tStatesPerSample: Int,
        val pauseMs: Int,
        val usedBitsLastByte: Int,
        val data: ByteArray
    ) : TzxBlock() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is DirectRecording) return false
            return             tStatesPerSample == other.tStatesPerSample &&
                    pauseMs == other.pauseMs &&
                    usedBitsLastByte == other.usedBitsLastByte &&
                    data.contentEquals(other.data)
        }

        override fun hashCode(): Int {
            var result = tStatesPerSample.hashCode()
            result = 31 * result + pauseMs.hashCode()
            result = 31 * result + usedBitsLastByte.hashCode()
            result = 31 * result + data.contentHashCode()
            return result
        }
    }

    // 0x21 / 0x22: marcadores de grupo, sin señal de audio.
    // 0x18: pulsos CSW ya descomprimidos (duración en muestras CSW).
    data class CswRecording(
        val pauseMs: Int,
        val cswSampleRate: Int,
        val pulseLengths: IntArray
    ) : TzxBlock() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is CswRecording) return false
            return             pauseMs == other.pauseMs &&
                    cswSampleRate == other.cswSampleRate &&
                    pulseLengths.contentEquals(other.pulseLengths)
        }

        override fun hashCode(): Int {
            var result = pauseMs.hashCode()
            result = 31 * result + cswSampleRate.hashCode()
            result = 31 * result + pulseLengths.contentHashCode()
            return result
        }
    }

    // 0x19: tablas de símbolos y secuencias piloto/datos.
    data class GeneralizedSymbol(val flags: Int, val pulseLengths: IntArray) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is GeneralizedSymbol) return false
            return             flags == other.flags &&
                    pulseLengths.contentEquals(other.pulseLengths)
        }

        override fun hashCode(): Int {
            var result = flags.hashCode()
            result = 31 * result + pulseLengths.contentHashCode()
            return result
        }
    }
    data class GeneralizedPilotRun(val symbolIndex: Int, val repetitions: Int)
    data class GeneralizedData(
        val pauseMs: Int,
        val pilotSymbols: List<GeneralizedSymbol>,
        val pilotRuns: List<GeneralizedPilotRun>,
        val dataSymbols: List<GeneralizedSymbol>,
        val dataSymbolCount: Int,
        val dataBitsPerSymbol: Int,
        val packedData: ByteArray
    ) : TzxBlock() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is GeneralizedData) return false
            return             pauseMs == other.pauseMs &&
                    pilotSymbols == other.pilotSymbols &&
                    pilotRuns == other.pilotRuns &&
                    dataSymbols == other.dataSymbols &&
                    dataSymbolCount == other.dataSymbolCount &&
                    dataBitsPerSymbol == other.dataBitsPerSymbol &&
                    packedData.contentEquals(other.packedData)
        }

        override fun hashCode(): Int {
            var result = pauseMs.hashCode()
            result = 31 * result + pilotSymbols.hashCode()
            result = 31 * result + pilotRuns.hashCode()
            result = 31 * result + dataSymbols.hashCode()
            result = 31 * result + dataSymbolCount.hashCode()
            result = 31 * result + dataBitsPerSymbol.hashCode()
            result = 31 * result + packedData.contentHashCode()
            return result
        }
    }

    data class GroupStart(val name: String) : TzxBlock()

    data object GroupEnd : TzxBlock()

    // 0x23: salto relativo desde la posición del bloque actual.
    data class JumpToBlock(val relativeOffset: Int) : TzxBlock()

    // 0x24 / 0x25: control de repetición; no producen audio directamente.
    data class LoopStart(val repetitions: Int) : TzxBlock()

    data object LoopEnd : TzxBlock()

    // 0x26: destinos relativos al índice del propio bloque Call Sequence.
    data class CallSequence(val relativeOffsets: List<Int>) : TzxBlock()

    // 0x27: devuelve el control a la siguiente llamada pendiente.
    data object ReturnFromSequence : TzxBlock()

    // 0x28: alternativas de reproducción, con desplazamientos relativos al bloque 0x28.
    data class SelectOption(val relativeOffset: Int, val description: String)
    data class SelectBlock(val options: List<SelectOption>) : TzxBlock()

    // 0x2A: parada condicional en modo 48K, sin muestras PCM.
    data object StopTape48K : TzxBlock()

    // 0x30: descripción textual de la cinta, sin audio.
    data class TextDescription(val text: String) : TzxBlock()

    // 0x31: mensaje informativo; 0 segundos requiere confirmación.
    data class MessageBlock(val durationSeconds: Int, val message: String) : TzxBlock()

    // 0x32: metadatos del archivo, sin señal PCM.
    data class ArchiveEntry(val type: Int, val text: String)
    data class ArchiveInfo(val entries: List<ArchiveEntry>) : TzxBlock()

    data class HardwareEntry(val type: Int, val id: Int, val compatibility: Int) {
        val category: String get() = HardwareCatalog.categories.getOrNull(type) ?: "Category ${HardwareCatalog.hex(type)}"
        val device: String get() = HardwareCatalog.devices.getOrNull(type)?.getOrNull(id) ?: "Device ${HardwareCatalog.hex(id)}"
        val status: String get() = when (compatibility) {
            0 -> "Compatible"
            1 -> "Used"
            2 -> "Compatible, not used"
            3 -> "Incompatible"
            else -> "Unknown (${HardwareCatalog.hex(compatibility)})"
        }
    }
    data class HardwareInfo(val entries: List<HardwareEntry>) : TzxBlock()

    // 0x35: identificador y contenido personalizado sin audio.
    data class CustomInfo(val identifier: String, val data: ByteArray) : TzxBlock() {
        override fun equals(other: Any?): Boolean =
            other is CustomInfo && identifier == other.identifier && data.contentEquals(other.data)

        override fun hashCode(): Int = 31 * identifier.hashCode() + data.contentHashCode()
    }

    // 0x2B: establece explícitamente el nivel lógico de la señal.
    data class SetSignalLevel(val level: Int) : TzxBlock()

    data class Pause(
        val durationMs: Int
    ) : TzxBlock()
}

// TZX uses CR for line breaks; also accept CRLF without doubling lines.
internal fun normalizeTzxText(text: String): String =
    text.replace("\r\n", "\n").replace('\r', '\n')

object TzxParser {
    private fun decodeText(bytes: ByteArray): String =
        normalizeTzxText(String(bytes, Charsets.ISO_8859_1))

    private val signature = "ZXTape!".toByteArray(StandardCharsets.US_ASCII)

    const val MAX_FILE_BYTES = 32 * 1024 * 1024
    private const val MAX_PARSE_BUDGET = 96L * 1024 * 1024
    private const val MAX_BLOCKS = 500_000

    // Conservative allocation accounting, not an exact JVM heap measurement.
    private class ParseBudget {
        private var used = 0L
        fun reserve(amount: Long) {
            if (amount < 0 || amount > MAX_PARSE_BUDGET - used) {
                throw TzxFormatException("TZX exceeds parser memory budget (96 MiB)")
            }
            used += amount
        }
    }

    fun readBounded(input: java.io.InputStream): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val count = input.read(buffer)
            if (count < 0) break
            if (count > MAX_FILE_BYTES - output.size()) {
                throw TzxFormatException("TZX file exceeds 32 MiB limit")
            }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    fun parse(bytes: ByteArray): TzxFile {
        if (bytes.size > MAX_FILE_BYTES) throw TzxFormatException("TZX file exceeds 32 MiB limit")
        val budget = ParseBudget()
        if (bytes.size < 10) {
            throw TzxFormatException("TZX file too short")
        }

        for (i in signature.indices) {
            if (bytes[i] != signature[i]) {
                throw TzxFormatException("Invalid TZX signature")
            }
        }

        if ((bytes[7].toInt() and 0xFF) != 0x1A) {
            throw TzxFormatException("Invalid TZX marker")
        }

        val majorVersion = bytes[8].toInt() and 0xFF
        val minorVersion = bytes[9].toInt() and 0xFF

        val reader = Reader(bytes, 10, budget)
        val blocks = mutableListOf<TzxBlock>()

        while (reader.remaining() > 0) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            if (blocks.size >= MAX_BLOCKS) throw TzxFormatException("Too many TZX blocks")
            budget.reserve(128)
            val blockOffset = reader.position
            when (val blockId = reader.readU8()) {
                // 0x10 - STANDARD SPEED DATA
                0x10 -> {
                    val pauseMs = reader.readU16()
                    val dataLength = reader.readU16()
                    val data = reader.readBytes(dataLength)
                    val firstByte = data.firstOrNull()?.toInt()?.and(0xFF)
                    val pilotCount = if (firstByte != null && firstByte < 0x80) 8063 else 3223
                    blocks.add(
                        TzxBlock.StandardSpeedData(
                            pauseMs = pauseMs,
                            data = data,
                            pilotCount = pilotCount
                        )
                    )
                }

                // 0x11 - TURBO SPEED DATA
                0x11 -> {
                    val pilotPulseLength = reader.readU16()
                    val syncFirstPulseLength = reader.readU16()
                    val syncSecondPulseLength = reader.readU16()
                    val zeroBitPulseLength = reader.readU16()
                    val oneBitPulseLength = reader.readU16()
                    val pilotPulseCount = reader.readU16()
                    val usedBitsLastByte = reader.readU8()
                    val pauseMs = reader.readU16()
                    val dataLength = reader.readU24()
                    if (usedBitsLastByte !in 1..8) {
                        throw TzxFormatException("Invalid last-byte bit count in 0x11 at $blockOffset")
                    }
                    if (pilotPulseLength <= 0 || syncFirstPulseLength <= 0 ||
                        syncSecondPulseLength <= 0 || zeroBitPulseLength <= 0 ||
                        oneBitPulseLength <= 0) {
                        throw TzxFormatException("Invalid pulse duration in 0x11 at $blockOffset")
                    }
                    val data = reader.readBytes(dataLength)

                    blocks.add(
                        TzxBlock.TurboSpeedData(
                            pilotPulseLength = pilotPulseLength,
                            syncFirstPulseLength = syncFirstPulseLength,
                            syncSecondPulseLength = syncSecondPulseLength,
                            zeroBitPulseLength = zeroBitPulseLength,
                            oneBitPulseLength = oneBitPulseLength,
                            pilotPulseCount = pilotPulseCount,
                            usedBitsLastByte = usedBitsLastByte,
                            pauseMs = pauseMs,
                            data = data
                        )
                    )
                }

                // 0x12 - PURE TONE
                0x12 -> {
                    val pulseLength = reader.readU16()
                    val pulseCount = reader.readU16()
                    if (pulseLength <= 0) {
                        throw TzxFormatException("Invalid pure tone pulse in 0x12 at $blockOffset")
                    }
                    blocks.add(
                        TzxBlock.PureTone(
                            pulseLength = pulseLength,
                            pulseCount = pulseCount
                        )
                    )
                }

                // 0x13 - PULSE SEQUENCE
                0x13 -> {
                    val pulseCount = reader.readU8()
                    val lengths = List(pulseCount) { reader.readU16() }
                    blocks.add(TzxBlock.PulseSequence(pulseLengths = lengths))
                }

                // 0x14 - PURE DATA
                0x14 -> {
                    val zeroBitPulseLength = reader.readU16()
                    val oneBitPulseLength = reader.readU16()
                    val usedBitsLastByte = reader.readU8()
                    val pauseMs = reader.readU16()
                    val dataLength = reader.readU24()
                    if (zeroBitPulseLength <= 0 || oneBitPulseLength <= 0) {
                        throw TzxFormatException("Invalid Pure Data pulse duration at $blockOffset")
                    }
                    if (usedBitsLastByte !in 1..8) {
                        throw TzxFormatException("Invalid last-byte bit count at $blockOffset")
                    }
                    val data = reader.readBytes(dataLength)
                    blocks.add(
                        TzxBlock.PureData(
                            zeroBitPulseLength = zeroBitPulseLength,
                            oneBitPulseLength = oneBitPulseLength,
                            usedBitsLastByte = usedBitsLastByte,
                            pauseMs = pauseMs,
                            data = data
                        )
                    )
                }

                // 0x15 - DIRECT RECORDING
                0x15 -> {
                    val tStatesPerSample = reader.readU16()
                    val pauseMs = reader.readU16()
                    val usedBitsLastByte = reader.readU8()
                    val dataLength = reader.readU24()

                    if (tStatesPerSample <= 0) {
                        throw TzxFormatException(
                            "Invalid T-states per sample at $blockOffset"
                        )
                    }
                    if (usedBitsLastByte !in 1..8) {
                        throw TzxFormatException(
                            "Invalid last-byte bit count at $blockOffset"
                        )
                    }

                    val data = reader.readBytes(dataLength)
                    blocks.add(
                        TzxBlock.DirectRecording(
                            tStatesPerSample = tStatesPerSample,
                            pauseMs = pauseMs,
                            usedBitsLastByte = usedBitsLastByte,
                            data = data
                        )
                    )
                }

                // 0x18 - CSW RECORDING (RLE o Z-RLE)
                0x18 -> {
                    val blockLength = reader.readU32()
                    if (blockLength < 10L || blockLength > reader.remaining().toLong()) {
                        throw TzxFormatException("Invalid CSW length at $blockOffset")
                    }
                    val pauseMs = reader.readU16()
                    val rate = reader.readU24()
                    val compression = reader.readU8()
                    val pulseCount = reader.readU32()
                    if (rate <= 0 || compression !in 1..2 || pulseCount > 10_000_000L) {
                        throw TzxFormatException("Invalid CSW parameters at $blockOffset")
                    }
                    val compressed = reader.readBytes((blockLength - 10L).toInt())
                    val raw = if (compression == 1) compressed else {
                        try {
                            InflaterInputStream(ByteArrayInputStream(compressed)).use { stream ->
                                val output = java.io.ByteArrayOutputStream()
                                val chunk = ByteArray(8192)
                                val maxBytes = pulseCount * 5L
                                while (true) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
                                    val count = stream.read(chunk)
                                    if (count < 0) break
                                    if (output.size().toLong() + count > maxBytes) {
                                        throw TzxFormatException("Decompressed CSW too large")
                                    }
                                    budget.reserve(count.toLong() * 3)
                                    output.write(chunk, 0, count)
                                }
                                output.toByteArray()
                            }
                        } catch (e: java.io.IOException) {
                            throw TzxFormatException("Invalid CSW zlib compression: ${e.message}")
                        }
                    }
                    if (pulseCount > raw.size.toLong()) {
                        throw TzxFormatException("Invalid CSW pulse count")
                    }
                    budget.reserve(pulseCount * 4 + 24)
                    val pulses = IntArray(pulseCount.toInt())
                    var cursor = 0
                    for (i in pulses.indices) {
                        if (i and 1023 == 0 && Thread.currentThread().isInterrupted) throw InterruptedException()
                        if (cursor >= raw.size) throw TzxFormatException("Incomplete CSW")
                        var duration = raw[cursor++].toInt() and 0xFF
                        if (duration == 0) {
                            if (cursor + 4 > raw.size) throw TzxFormatException("Incomplete CSW pulse")
                            val value = (raw[cursor].toLong() and 255) or
                                    ((raw[cursor + 1].toLong() and 255) shl 8) or
                                    ((raw[cursor + 2].toLong() and 255) shl 16) or
                                    ((raw[cursor + 3].toLong() and 255) shl 24)
                            if (value > Int.MAX_VALUE) throw TzxFormatException("CSW pulse too long")
                            duration = value.toInt()
                            cursor += 4
                        }
                        if (duration <= 0) throw TzxFormatException("Zero-duration CSW pulse")
                        pulses[i] = duration
                    }
                    if (cursor != raw.size) throw TzxFormatException("Extra CSW data")
                    blocks.add(TzxBlock.CswRecording(pauseMs, rate, pulses))
                }

                // 0x19 - GENERALIZED DATA BLOCK
                0x19 -> {
                    val blockLength = reader.readU32()
                    if (blockLength < 14L || blockLength > reader.remaining().toLong()) {
                        throw TzxFormatException("Invalid 0x19 length at $blockOffset")
                    }
                    val end = reader.position.toLong() + blockLength
                    val pauseMs = reader.readU16()
                    val pilotRunCount = reader.readU32()
                    val maxPilotPulses = reader.readU8()
                    val pilotAlphabetByte = reader.readU8()
                    val dataCount = reader.readU32()
                    val maxDataPulses = reader.readU8()
                    val dataAlphabetByte = reader.readU8()

                    // Limitar memoria y evitar bloques malformados o desproporcionados.
                    if (pilotRunCount > 2_000_000L || dataCount > 20_000_000L) {
                        throw TzxFormatException("0x19 block too large at $blockOffset")
                    }
                    val pilotAlphabetSize = if (pilotAlphabetByte == 0) 256 else pilotAlphabetByte
                    val dataAlphabetSize = if (dataAlphabetByte == 0) 256 else dataAlphabetByte
                    if ((pilotRunCount > 0 && maxPilotPulses == 0) ||
                        (dataCount > 0 && maxDataPulses == 0)) {
                        throw TzxFormatException("0x19 symbols without pulses at $blockOffset")
                    }

                    fun readSymbols(count: Int, maxPulses: Int): List<TzxBlock.GeneralizedSymbol> {
                        budget.reserve(count.toLong() * (96 + maxPulses * 24))
                        return List(count) {
                            val flags = reader.readU8()
                            if (flags and 0xFC != 0) {
                                throw TzxFormatException("Invalid 0x19 symbol flags at $blockOffset")
                            }
                            val lengths = IntArray(maxPulses) { reader.readU16() }
                            val firstZero = lengths.indexOfFirst { it == 0 }
                            if (firstZero >= 0 && lengths.drop(firstZero).any { it != 0 }) {
                                throw TzxFormatException("Pulse after 0x19 terminator")
                            }
                            TzxBlock.GeneralizedSymbol(flags, if (firstZero < 0) lengths else lengths.copyOf(firstZero))
                        }

                    }
                    budget.reserve(pilotRunCount * 48)
                    val pilotSymbols = if (pilotRunCount > 0)
                        readSymbols(pilotAlphabetSize, maxPilotPulses) else emptyList()
                    val pilotRuns = if (pilotRunCount > 0) List(pilotRunCount.toInt()) {
                        if (it and 1023 == 0 && Thread.currentThread().isInterrupted) throw InterruptedException()
                        val index = reader.readU8()
                        val repeats = reader.readU16()
                        if (index >= pilotAlphabetSize || repeats == 0) {
                            throw TzxFormatException("Invalid 0x19 PRLE at $blockOffset")
                        }
                        TzxBlock.GeneralizedPilotRun(index, repeats)
                    } else emptyList()
                    val dataSymbols = if (dataCount > 0)
                        readSymbols(dataAlphabetSize, maxDataPulses) else emptyList()
                    val bits = if (dataCount == 0L || dataAlphabetSize == 1) 0 else
                        32 - Integer.numberOfLeadingZeros(dataAlphabetSize - 1)
                    val dataBytes = (dataCount * bits + 7L) / 8L
                    if (dataBytes > Int.MAX_VALUE || reader.position.toLong() + dataBytes != end) {
                        throw TzxFormatException("Invalid 0x19 data length at $blockOffset")
                    }
                    val packedData = reader.readBytes(dataBytes.toInt())
                    if (reader.position.toLong() != end) {
                        throw TzxFormatException("Extra data in 0x19 block")
                    }
                    // Comprobar que todos los índices de datos son válidos.
                    if (bits > 0) {
                        for (i in 0 until dataCount.toInt()) {
                            if (i and 1023 == 0 && Thread.currentThread().isInterrupted) throw InterruptedException()
                            var index = 0
                            val startBit = i.toLong() * bits
                            for (j in 0 until bits) {
                                val bitPos = startBit + j
                                val b = packedData[(bitPos / 8).toInt()].toInt() and 255
                                index = (index shl 1) or ((b ushr (7 - (bitPos % 8).toInt())) and 1)
                            }
                            if (index >= dataAlphabetSize) {
                                throw TzxFormatException("Invalid 0x19 symbol index")
                            }
                        }
                    }
                    blocks.add(TzxBlock.GeneralizedData(
                        pauseMs, pilotSymbols, pilotRuns, dataSymbols,
                        dataCount.toInt(), bits, packedData
                    ))
                }

                // 0x20 - PAUSE / STOP TAPE
                0x20 -> {
                    val durationMs = reader.readU16()
                    blocks.add(TzxBlock.Pause(durationMs = durationMs))
                }

                // 0x21 - GROUP START: longitud (U8) + nombre.
                0x21 -> {
                    val nameLength = reader.readU8()
                    val name = decodeText(reader.readBytes(nameLength))
                    blocks.add(TzxBlock.GroupStart(name))
                }

                // 0x22 - GROUP END: sin campos adicionales.
                0x22 -> {
                    blocks.add(TzxBlock.GroupEnd)
                }

                // 0x23 - JUMP TO BLOCK: desplazamiento con signo de 16 bits.
                0x23 -> {
                    val rawOffset = reader.readU16()
                    val relativeOffset = if (rawOffset >= 0x8000) rawOffset - 0x10000 else rawOffset
                    blocks.add(TzxBlock.JumpToBlock(relativeOffset))
                }

                // 0x24 - LOOP START: número de repeticiones (U16, little-endian).
                0x24 -> {
                    val repetitions = reader.readU16()
                    if (repetitions == 0) {
                        throw TzxFormatException(
                            "TZX loop with zero repetitions at $blockOffset"
                        )
                    }
                    blocks.add(TzxBlock.LoopStart(repetitions))
                }

                // 0x25 - LOOP END: no contiene campos adicionales.
                0x25 -> {
                    blocks.add(TzxBlock.LoopEnd)
                }

                // 0x26 - CALL SEQUENCE: U16 número de llamadas + offsets S16.
                0x26 -> {
                    val count = reader.readU16()
                    budget.reserve(count.toLong() * 24)
                    val offsets = List(count) {
                        val raw = reader.readU16()
                        if (raw >= 0x8000) raw - 0x10000 else raw
                    }
                    blocks.add(TzxBlock.CallSequence(offsets))
                }

                // 0x27 - RETURN FROM SEQUENCE: sin datos adicionales.
                0x27 -> {
                    blocks.add(TzxBlock.ReturnFromSequence)
                }

                // 0x28 - SELECT BLOCK: U16 longitud del cuerpo, U8 opciones,
                // seguido de (S16 offset, U8 longitud de texto, texto) por opción.
                0x28 -> {
                    val length = reader.readU16()
                    val end = reader.position.toLong() + length
                    if (length < 1 || length > reader.remaining()) {
                        throw TzxFormatException("Invalid Select Block length at $blockOffset")
                    }
                    val count = reader.readU8()
                    if (count == 0) {
                        throw TzxFormatException("Select Block without options at $blockOffset")
                    }
                    val options = List(count) {
                        val rawOffset = reader.readU16()
                        val relativeOffset = if (rawOffset >= 0x8000) rawOffset - 0x10000 else rawOffset
                        val textLength = reader.readU8()
                        val description = decodeText(reader.readBytes(textLength))
                        if (reader.position.toLong() > end) {
                            throw TzxFormatException("0x28 options exceed block length at $blockOffset")
                        }
                        TzxBlock.SelectOption(relativeOffset, description)
                    }
                    if (reader.position.toLong() != end) {
                        throw TzxFormatException("Inconsistent Select Block length at $blockOffset")
                    }
                    blocks.add(TzxBlock.SelectBlock(options))
                }

                // 0x2A - STOP THE TAPE IF IN 48K MODE: longitud U32 (=0).
                0x2A -> {
                    val length = reader.readU32()
                    if (length != 0L) {
                        throw TzxFormatException("Invalid Stop Tape 48K length at $blockOffset: $length")
                    }
                    blocks.add(TzxBlock.StopTape48K)
                }

                // 0x2B - SET SIGNAL LEVEL: longitud U32 (=1), nivel U8.
                0x2B -> {
                    val length = reader.readU32()
                    if (length != 1L) {
                        throw TzxFormatException(
                            "Invalid Set Signal Level length at $blockOffset: $length"
                        )
                    }
                    val level = reader.readU8()
                    if (level !in 0..1) {
                        throw TzxFormatException(
                            "Invalid signal level at $blockOffset: $level"
                        )
                    }
                    blocks.add(TzxBlock.SetSignalLevel(level))
                }

                // 0x31 - MESSAGE BLOCK: tiempo U8, longitud U8 y texto.
                0x31 -> {
                    val durationSeconds = reader.readU8()
                    val textLength = reader.readU8()
                    val message = decodeText(reader.readBytes(textLength))
                    blocks.add(TzxBlock.MessageBlock(durationSeconds, message))
                }

                // 0x30 - TEXT DESCRIPTION: longitud U8 seguida del texto.
                0x30 -> {
                    val textLength = reader.readU8()
                    val description = decodeText(reader.readBytes(textLength))
                    blocks.add(TzxBlock.TextDescription(description))
                }

                // 0x32 - ARCHIVE INFO: U16 longitud, U8 número de entradas,
                // y por cada entrada U8 tipo, U8 longitud, texto.
                0x32 -> {
                    val infoLength = reader.readU16()
                    val payload = Reader(reader.readBytes(infoLength), 0, budget)
                    val count = payload.readU8()
                    val entries = List(count) {
                        val type = payload.readU8()
                        val textLength = payload.readU8()
                        val text = decodeText(payload.readBytes(textLength))
                        TzxBlock.ArchiveEntry(type, text)
                    }
                    if (payload.remaining() != 0) {
                        throw TzxFormatException("Extra Archive Info 0x32 data at $blockOffset")
                    }
                    blocks.add(TzxBlock.ArchiveInfo(entries))
                }

                // 0x33 - HARDWARE TYPE: U8 número de entradas, 3 bytes por entrada.
                // Se conserva el índice físico y la información de hardware.
                0x33 -> {
                    val count = reader.readU8()
                    blocks.add(TzxBlock.HardwareInfo(List(count) {
                        TzxBlock.HardwareEntry(reader.readU8(), reader.readU8(), reader.readU8())
                    }))
                }

                // 0x35 - CUSTOM INFO: identificador de 16 bytes, longitud U32 y datos.
                0x35 -> {
                    val identifier = String(reader.readBytes(16), Charsets.ISO_8859_1)
                    val length = reader.readU32()
                    if (length > reader.remaining().toLong()) {
                        throw TzxFormatException("Invalid Custom Info length at $blockOffset")
                    }
                    blocks.add(TzxBlock.CustomInfo(identifier, reader.readBytes(length.toInt())))
                }

                // 0x4B - KANSAS CITY STANDARD: longitud U32 y cuerpo del bloque.
                // Por decisión del usuario, no se genera audio para este formato.
                0x4B -> {
                    val length = reader.readU32()
                    if (length > reader.remaining().toLong()) {
                        throw TzxFormatException("Invalid Kansas City length at $blockOffset")
                    }
                    reader.skip(length.toInt())
                    blocks.add(TzxBlock.IgnoredBlock(blockId))
                }

                // 0x5A - GLUE BLOCK: 9 bytes de firma/versión.
                0x5A -> {
                    val glueSignature = reader.readBytes(7)
                    if (!glueSignature.contentEquals(byteArrayOf(0x58, 0x54, 0x61, 0x70, 0x65, 0x21, 0x1A))) {
                        throw TzxFormatException("Invalid Glue Block signature at $blockOffset")
                    }
                    blocks.add(TzxBlock.GlueBlock(reader.readU8(), reader.readU8()))
                }

                else -> {
                    // Política conservadora: solo IDs posteriores al Glue Block,
                    // en archivos TZX 1.20 o posteriores de la misma versión mayor.
                    // No se presupone el formato DWORD para IDs históricos/reservados.
                    if (majorVersion != 1 || minorVersion < 20 || blockId < 0x5B) {
                        throw UnsupportedTzxBlockException(
                            blockId, blocks.size + 1, blockOffset,
                            when (blockId) {
                                0x16 -> "C64 ROM Type Data"
                                0x17 -> "C64 Turbo Tape Data"
                                0x34 -> "Emulation Info"
                                0x40 -> "Snapshot"
                                else -> "Unknown or unsupported block type"
                            }
                        )
                    }
                    val length = reader.readU32()
                    if (length > reader.remaining().toLong()) {
                        throw TzxFormatException(
                            "Invalid TZX extension length at $blockOffset"
                        )
                    }
                    reader.skip(length.toInt())
                    blocks.add(TzxBlock.IgnoredBlock(blockId))
                }
            }
        }

        return TzxFile(
            majorVersion = majorVersion,
            minorVersion = minorVersion,
            blocks = blocks
        )
    }

    private class Reader(
        private val bytes: ByteArray,
        var position: Int,
        private val budget: ParseBudget
    ) {
        fun remaining(): Int = bytes.size - position

        private fun requireBytes(count: Int) {
            if (count < 0 || count > remaining()) {
                throw TzxFormatException(
                    "Incomplete TZX file at offset $position"
                )
            }
        }

        fun readU8(): Int {
            requireBytes(1)
            return bytes[position++].toInt() and 0xFF
        }

        fun readU16(): Int {
            val low = readU8()
            val high = readU8()
            return low or (high shl 8)
        }

        fun readU24(): Int {
            val b0 = readU8()
            val b1 = readU8()
            val b2 = readU8()
            return b0 or (b1 shl 8) or (b2 shl 16)
        }

        fun readU32(): Long {
            val low = readU16().toLong()
            val high = readU16().toLong()
            return low or (high shl 16)
        }

        fun readBytes(count: Int): ByteArray {
            requireBytes(count)
            budget.reserve(count.toLong() + 24)
            val result = bytes.copyOfRange(position, position + count)
            position += count
            return result
        }

        fun skip(count: Int) {
            requireBytes(count)
            position += count
        }
    }
}

/** Información extraída de una cabecera estándar de ZX Spectrum. */
data class SpectrumHeaderInfo(
    val type: Int,
    val typeName: String,
    val name: String,
    val dataLength: Int,
    val parameter1: Int,
    val parameter2: Int
)

/** Analiza los 19 bytes de una cabecera estándar de ZX Spectrum. */
fun parseSpectrumHeader(data: ByteArray): SpectrumHeaderInfo? {
    if (data.size != 19) return null

    val flag = data[0].toInt() and 0xFF
    if (flag != 0x00) return null

    val type = data[1].toInt() and 0xFF
    if (type !in 0..3) return null

    val typeName = when (type) {
        0 -> "BASIC program"
        1 -> "Numeric array"
        2 -> "Character array"
        3 -> "CODE block"
        else -> "Unknown"
    }

    val nameBytes = data.copyOfRange(2, 12)
    val name = nameBytes.toString(Charsets.ISO_8859_1).trimEnd()

    fun readWord(offset: Int): Int {
        val low = data[offset].toInt() and 0xFF
        val high = data[offset + 1].toInt() and 0xFF
        return low or (high shl 8)
    }

    return SpectrumHeaderInfo(
        type = type,
        typeName = typeName,
        name = name,
        dataLength = readWord(12),
        parameter1 = readWord(14),
        parameter2 = readWord(16)
    )
}

private object HardwareCatalog {
    fun hex(value: Int) = "0x" + value.toString(16).uppercase().padStart(2, '0')
    val categories = "Computer|Storage|ROM/RAM|Sound|Joystick|Mouse|Other controllers|Serial port|Parallel port|Printer|Modem|Digitizer|Network|Keyboard|AD/DA converter|EPROM programmer|Graphics".split('|')
    val devices = listOf(
        "ZX Spectrum 16K|ZX Spectrum 48K / Plus|ZX Spectrum 48K Issue 1|ZX Spectrum 128K Sinclair|ZX Spectrum +2 grey|ZX Spectrum +2A / +3|Timex TC-2048|Timex TS-2068|Pentagon 128|Sam Coupe|Didaktik M|Didaktik Gama|ZX80|ZX81|ZX Spectrum 128K Spanish|ZX Spectrum Arabic|TK90X|TK95|Byte|Elwro 800-3|ZS Scorpion 256|Amstrad CPC 464|Amstrad CPC 664|Amstrad CPC 6128|Amstrad CPC 464+|Amstrad CPC 6128+|Jupiter ACE|Enterprise|Commodore 64 (obsolete)|Commodore 128 (obsolete)|Inves Spectrum+|Profi|GrandRomMax|Kay 1024|Ice Felix HC 91|Ice Felix HC 2000|Amaterske RADIO Mistrum|Quorum 128|MicroART ATM|MicroART ATM Turbo 2|Chrome|ZX Badaloc|TS-1500|Lambda|TK-65|ZX-97".split('|'),
        "ZX Microdrive|Opus Discovery|MGT Disciple|MGT Plus-D|Rotronics Wafadrive|TR-DOS (BetaDisk)|Byte Drive|Watsford|FIZ|Radofin|Didaktik|BS-DOS (MB-02)|Spectrum +3|JLO (Oliger)|Timex FDD3000|Zebra|Ramex Millenia|Larken|Kempston|Sandy|Spectrum +3e|ZXATASP|DivIDE|ZXCF".split('|'),
        "Sam Ram|Multiface ONE|Multiface 128K|Multiface +3|MultiPrint|MB-02|SoftROM|1K|16K|48K|8–16K memory".split('|'),
        "Classic AY (128K)|Fuller Box AY|Currah microSpeech|SpecDrum|AY ACB / Melodik|AY ABC|RAM Music Machine|Covox|General Sound|Intec B8001|Zon-X AY|QuickSilva AY|Jupiter ACE".split('|'),
        "Kempston|Cursor / Protek / AGF|Sinclair 2 (12345)|Sinclair 1 (67890)|Fuller".split('|'),
        "AMX|Kempston".split('|'),
        "Trickstick|ZX Light Gun|Zebra Graphics Tablet|Defender Light Gun".split('|'),
        "ZX Interface 1|ZX Spectrum 128K".split('|'),
        "Kempston S|Kempston E|ZX Spectrum +3|Tasman|DK’Tronics|Hilderbay|INES Printerface|ZX LPrint Interface 3|MultiPrint|Opus Discovery|8255 (31, 63, 95)".split('|'),
        "ZX Printer / Alphacom 32|Generic|EPSON compatible".split('|'),
        "Prism VTX 5000|T/S 2050 / Westridge 2050".split('|'),
        "RD Digital Tracer|DK’Tronics Light Pen|British MicroGraph Pad|Romantic Robot Videoface".split('|'),
        "ZX Interface 1".split('|'),
        "Spectrum 128K numeric keypad".split('|'),
        "Harley Systems ADC 8.2|Blackboard Electronics".split('|'),
        "Orme Electronics".split('|'),
        "WRX Hi-Res|G007|Memotech|Lambda Colour".split('|')
    )
}
