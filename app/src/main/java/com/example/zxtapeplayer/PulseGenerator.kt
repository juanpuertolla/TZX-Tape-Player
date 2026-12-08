package com.example.zxtapeplayer

class PulseGenerator(
    private val sampleRate: Int = DEFAULT_SAMPLE_RATE,
    private val cpuClock: Double = 3500000.0
) {


    companion object {

        const val DEFAULT_SAMPLE_RATE = 48000
        const val CHUNK_SIZE = 4096
        // Effective playback only: close the last data pulse before STOP or EOF.
        // Inspect the expanded playback order, not the physical file order.
        fun effectivePlaybackBlock(blocks: List<TzxBlock>, order: IntArray, step: Int): TzxBlock {
            val block = blocks[order[step]]
            val needsPause = when (block) {
                is TzxBlock.StandardSpeedData -> block.pauseMs == 0 && block.data.isNotEmpty()
                is TzxBlock.TurboSpeedData -> block.pauseMs == 0 && block.data.isNotEmpty()
                is TzxBlock.PureData -> block.pauseMs == 0 && block.data.isNotEmpty()
                is TzxBlock.GeneralizedData -> block.pauseMs == 0 && block.dataSymbolCount > 0
                else -> false
            }
            if (!needsPause) return block
            var next = step + 1
            while (next < order.size) {
                when (val following = blocks[order[next]]) {
                    is TzxBlock.GroupStart, is TzxBlock.GroupEnd,
                    is TzxBlock.LoopStart, is TzxBlock.LoopEnd,
                    is TzxBlock.JumpToBlock, is TzxBlock.CallSequence,
                    is TzxBlock.ReturnFromSequence, is TzxBlock.SelectBlock,
                    is TzxBlock.ArchiveInfo, is TzxBlock.TextDescription,
                    is TzxBlock.CustomInfo, is TzxBlock.HardwareInfo,
                    is TzxBlock.GlueBlock, is TzxBlock.IgnoredBlock,
                    is TzxBlock.MessageBlock -> next++
                    is TzxBlock.Pause -> {
                        if (following.durationMs != 0) return block
                        break
                    }
                    else -> return block
                }
            }
            return when (block) {
                is TzxBlock.StandardSpeedData -> block.copy(pauseMs = 1000)
                is TzxBlock.TurboSpeedData -> block.copy(pauseMs = 1000)
                is TzxBlock.PureData -> block.copy(pauseMs = 1000)
                is TzxBlock.GeneralizedData -> block.copy(pauseMs = 1000)
                else -> block
            }
        }

        private const val AMPLITUDE = 12000

        // -----------------------------------------
        // DURACIÓN DE UN BLOQUE TZX EN MUESTRAS
        // -----------------------------------------

        fun calculateBlockSamples(
            block: TzxBlock,
            sampleRate: Int = DEFAULT_SAMPLE_RATE,
            cpuClock: Double = 3500000.0
        ): Long {

            require(sampleRate > 0)
            require(cpuClock > 0.0)

            return when (block) {

                is TzxBlock.StandardSpeedData -> {

                    calculateDataSamples(
                        data = block.data,
                        pilotPulseLength = 2168,
                        pilotPulseCount = block.pilotCount,
                        syncFirstPulseLength = 667,
                        syncSecondPulseLength = 735,
                        zeroBitPulseLength = 855,
                        oneBitPulseLength = 1710,
                        usedBitsLastByte = 8,
                        pauseMs = block.pauseMs,
                        sampleRate = sampleRate,
                        cpuClock = cpuClock
                    )
                }

                is TzxBlock.TurboSpeedData -> {

                    calculateDataSamples(
                        data = block.data,
                        pilotPulseLength = block.pilotPulseLength,
                        pilotPulseCount = block.pilotPulseCount,
                        syncFirstPulseLength = block.syncFirstPulseLength,
                        syncSecondPulseLength = block.syncSecondPulseLength,
                        zeroBitPulseLength = block.zeroBitPulseLength,
                        oneBitPulseLength = block.oneBitPulseLength,
                        usedBitsLastByte = block.usedBitsLastByte,
                        pauseMs = block.pauseMs,
                        sampleRate = sampleRate,
                        cpuClock = cpuClock
                    )
                }

                is TzxBlock.PureData -> {
                    calculateDataSamples(
                        data = block.data,
                        pilotPulseLength = 0,
                        pilotPulseCount = 0,
                        syncFirstPulseLength = 0,
                        syncSecondPulseLength = 0,
                        zeroBitPulseLength = block.zeroBitPulseLength,
                        oneBitPulseLength = block.oneBitPulseLength,
                        usedBitsLastByte = block.usedBitsLastByte,
                        pauseMs = block.pauseMs,
                        sampleRate = sampleRate,
                        cpuClock = cpuClock
                    )
                }

                is TzxBlock.DirectRecording -> {
                    require(block.tStatesPerSample > 0)
                    require(block.usedBitsLastByte in 1..8)
                    require(block.pauseMs >= 0)
                    val bitCount = if (block.data.isEmpty()) 0L else
                        (block.data.size - 1L) * 8L + block.usedBitsLastByte
                    val audioSamples =
                        (bitCount.toDouble() * block.tStatesPerSample *
                                sampleRate / cpuClock).toLong()
                    val pauseSamples = sampleRate.toLong() * block.pauseMs / 1000L
                    audioSamples + pauseSamples
                }

                is TzxBlock.GeneralizedData -> {
                    var total = 0L
                    for ((symbolIndex, repetitions) in block.pilotRuns) {
                        if (Thread.currentThread().isInterrupted) throw InterruptedException()
                        total += block.pilotSymbols[symbolIndex].pulseLengths.sumOf { it.toLong() } * repetitions
                    }
                    for (i in 0 until block.dataSymbolCount) {
                        if (i and 1023 == 0 && Thread.currentThread().isInterrupted) throw InterruptedException()
                        val symbol = decodeGeneralizedSymbolIndex(block.packedData, block.dataBitsPerSymbol, i)
                        total += block.dataSymbols[symbol].pulseLengths.sumOf { it.toLong() }
                    }
                    (total.toDouble() * sampleRate / cpuClock).toLong() +
                            sampleRate.toLong() * block.pauseMs / 1000L
                }

                is TzxBlock.CswRecording -> {
                    val pulseSamples = block.pulseLengths.sumOf { it.toLong() }
                    (pulseSamples.toDouble() * sampleRate / block.cswSampleRate).toLong() +
                            sampleRate.toLong() * block.pauseMs / 1000L
                }

                is TzxBlock.PureTone -> {
                    require(block.pulseLength > 0)
                    require(block.pulseCount >= 0)
                    (block.pulseLength.toLong() * block.pulseCount *
                            sampleRate / cpuClock).toLong()
                }

                is TzxBlock.PulseSequence -> {
                    val totalTStates = block.pulseLengths.sumOf { it.toLong() }
                    (totalTStates.toDouble() * sampleRate / cpuClock).toLong()
                }

                is TzxBlock.GroupStart, TzxBlock.GroupEnd,
                is TzxBlock.LoopStart, TzxBlock.LoopEnd,
                is TzxBlock.SetSignalLevel, is TzxBlock.JumpToBlock,
                is TzxBlock.CallSequence, is TzxBlock.ReturnFromSequence,
                is TzxBlock.SelectBlock, is TzxBlock.StopTape48K,
                is TzxBlock.MessageBlock, is TzxBlock.ArchiveInfo,
                is TzxBlock.TextDescription, is TzxBlock.CustomInfo,
                is TzxBlock.HardwareInfo, is TzxBlock.GlueBlock, is TzxBlock.IgnoredBlock -> 0L

                is TzxBlock.Pause -> {

                    sampleRate.toLong() *
                            block.durationMs / 1000L
                }
            }
        }

        private fun decodeGeneralizedSymbolIndex(bytes: ByteArray, bits: Int, position: Int): Int {
            if (bits == 0) return 0
            var result = 0
            val offset = position.toLong() * bits
            for (j in 0 until bits) {
                val pos = offset + j
                val value = bytes[(pos / 8).toInt()].toInt() and 255
                result = (result shl 1) or ((value ushr (7 - (pos % 8).toInt())) and 1)
            }
            return result
        }

        // -----------------------------------------
        // CÁLCULO SIN GENERAR AUDIO
        // -----------------------------------------

        private fun calculateDataSamples(
            data: ByteArray,
            pilotPulseLength: Int,
            pilotPulseCount: Int,
            syncFirstPulseLength: Int,
            syncSecondPulseLength: Int,
            zeroBitPulseLength: Int,
            oneBitPulseLength: Int,
            usedBitsLastByte: Int,
            pauseMs: Int,
            sampleRate: Int,
            cpuClock: Double
        ): Long {

            require(usedBitsLastByte in 1..8)
            require(pilotPulseCount >= 0)
            require(pauseMs >= 0)

            // La suma de T-states es exacta.
            // El generador conserva las fracciones
            // entre pulsos, por lo que el total
            // equivale a truncar esta conversión.

            var totalTStates =
                pilotPulseLength.toLong() *
                        pilotPulseCount

            totalTStates += syncFirstPulseLength
            totalTStates += syncSecondPulseLength

            var zeroBits = 0L
            var oneBits = 0L

            for (index in data.indices) {
                        if (index and 1023 == 0 && Thread.currentThread().isInterrupted) throw InterruptedException()

                val value = data[index].toInt() and 0xFF

                val bitsToProcess =
                    if (index == data.lastIndex) {
                        usedBitsLastByte
                    } else {
                        8
                    }

                for (bit in 7 downTo (8 - bitsToProcess)) {

                    if ((value and (1 shl bit)) != 0) {
                        oneBits++
                    } else {
                        zeroBits++
                    }
                }
            }

            totalTStates +=
                zeroBits * zeroBitPulseLength * 2L

            totalTStates +=
                oneBits * oneBitPulseLength * 2L

            val audioSamples =
                (totalTStates.toDouble() *
                        sampleRate / cpuClock).toLong()

            val pauseSamples =
                sampleRate.toLong() *
                        pauseMs / 1000L

            return audioSamples + pauseSamples
        }
    }


    // 0x2B: fija la polaridad sin generar audio ni reiniciar el acumulador.
    fun setSignalLevel(level: Int) {
        require(level in 0..1) { "Invalid logical signal level" }
        signalLevel = if (level == 1) AMPLITUDE else -AMPLITUDE
        lastPulseLevel = signalLevel
    }

    private var signalLevel = -AMPLITUDE
    private var lastPulseLevel = -AMPLITUDE
    private var pauseLeadLevel = AMPLITUDE
    private var pauseEndsLow = false
    private var sampleRemainder = 0.0

    private var pulseSamplesRemaining = 0
    private var silenceSamplesRemaining = 0
    private var pauseLeadSamplesRemaining = 0

    private var generalizedBlock: TzxBlock.GeneralizedData? = null
    private var generalizedRunIndex = 0
    private var generalizedRunRemaining = 0
    private var generalizedDataIndex = 0
    private var generalizedCurrentSymbol: TzxBlock.GeneralizedSymbol? = null
    private var generalizedPulseIndex = 0

    private var cswLengths = intArrayOf()
    private var cswIndex = 0
    private var cswRate = sampleRate

    private var sequenceLengths: List<Int> = emptyList()
    private var sequenceIndex = 0

    private var pureToneLength = 0
    private var pureToneRemaining = 0

    private var pilotLength = 2168
    private var pilotRemaining = 0

    private var sync1Length = 667
    private var sync2Length = 735

    private var zeroLength = 855
    private var oneLength = 1710

    private var data = byteArrayOf()
    private var usedBitsLastByte = 8

    private var byteIndex = 0
    private var bitIndex = 7
    private var halfPulse = 0

    // 0x15: cada bit fija el nivel, sin invertirlo al terminar la muestra.
    private var directTStatesPerSample = 0
    private var directSampleActive = false

    private var pauseMs = 0

    private var phase = Phase.FINISHED

    private enum class Phase {
        GENERALIZED,
        CSW,
        PURE_TONE,
        PULSE_SEQUENCE,
        PILOT,
        SYNC1,
        SYNC2,
        DATA,
        DIRECT_RECORDING,
        SILENCE,
        FINISHED
    }

    // 0x19: interpretar símbolos de forma incremental, sin expandir la señal en memoria.
    fun startGeneralizedData(block: TzxBlock.GeneralizedData) {
        generalizedBlock = block
        generalizedRunIndex = 0
        generalizedRunRemaining = 0
        generalizedDataIndex = 0
        generalizedCurrentSymbol = null
        generalizedPulseIndex = 0
        pauseMs = block.pauseMs
        pulseSamplesRemaining = 0
        silenceSamplesRemaining = 0
        pauseLeadSamplesRemaining = 0
        directSampleActive = false
        phase = Phase.GENERALIZED
    }

    private fun nextGeneralizedSymbol(block: TzxBlock.GeneralizedData): TzxBlock.GeneralizedSymbol? {
        if (generalizedRunRemaining == 0 && generalizedRunIndex < block.pilotRuns.size) {
            generalizedRunRemaining = block.pilotRuns[generalizedRunIndex].repetitions
        }
        if (generalizedRunRemaining > 0) {
            val symbol = block.pilotSymbols[block.pilotRuns[generalizedRunIndex].symbolIndex]
            generalizedRunRemaining--
            if (generalizedRunRemaining == 0) generalizedRunIndex++
            return symbol
        }
        if (generalizedDataIndex < block.dataSymbolCount) {
            val symbolIndex = decodeGeneralizedSymbolIndex(block.packedData, block.dataBitsPerSymbol, generalizedDataIndex)
            generalizedDataIndex++
            return block.dataSymbols[symbolIndex]
        }
        return null
    }

    // 0x18: mantener el nivel y el acumulador temporal entre bloques.
    fun startCswRecording(block: TzxBlock.CswRecording) {
        require(block.cswSampleRate > 0)
        cswLengths = block.pulseLengths
        cswRate = block.cswSampleRate
        cswIndex = 0
        pauseMs = block.pauseMs
        pulseSamplesRemaining = 0
        silenceSamplesRemaining = 0
        pauseLeadSamplesRemaining = 0
        phase = Phase.CSW
    }

    // -----------------------------------------
    // INICIAR BLOQUE PURE TONE (0x12)
    // -----------------------------------------

    fun startPureTone(block: TzxBlock.PureTone) {
        require(block.pulseLength > 0) { "Invalid pulse duration" }
        require(block.pulseCount >= 0) { "Invalid pulse count" }

        pureToneLength = block.pulseLength
        pureToneRemaining = block.pulseCount
        pulseSamplesRemaining = 0
        silenceSamplesRemaining = 0
        pauseLeadSamplesRemaining = 0
        // No reiniciar signalLevel: conservar la polaridad del bloque anterior.
        phase = if (pureToneRemaining > 0) Phase.PURE_TONE else Phase.FINISHED
    }

    // -----------------------------------------
    // INICIAR PULSE SEQUENCE (0x13)
    // -----------------------------------------

    fun startPulseSequence(block: TzxBlock.PulseSequence) {
        require(block.pulseLengths.all { it > 0 }) {
            "Invalid pulse duration"
        }
        sequenceLengths = block.pulseLengths
        sequenceIndex = 0
        pulseSamplesRemaining = 0
        silenceSamplesRemaining = 0
        pauseLeadSamplesRemaining = 0
        // Mantener signalLevel: los pulsos siguen la señal anterior.
        phase = if (sequenceLengths.isEmpty()) Phase.FINISHED else Phase.PULSE_SEQUENCE
    }

    // -----------------------------------------
    // INICIAR PURE DATA (0x14)
    // -----------------------------------------

    fun startPureData(block: TzxBlock.PureData) {
        require(block.zeroBitPulseLength > 0 && block.oneBitPulseLength > 0)
        require(block.usedBitsLastByte in 1..8)
        require(block.pauseMs >= 0)

        data = block.data
        zeroLength = block.zeroBitPulseLength
        oneLength = block.oneBitPulseLength
        usedBitsLastByte = block.usedBitsLastByte
        pauseMs = block.pauseMs

        byteIndex = 0
        bitIndex = 7
        halfPulse = 0
        pulseSamplesRemaining = 0
        silenceSamplesRemaining = 0
        pauseLeadSamplesRemaining = 0
        // Sin piloto ni sincronización: continuar con la polaridad actual.
        phase = Phase.DATA
    }

    // -----------------------------------------
    // INICIAR DIRECT RECORDING (0x15)
    // -----------------------------------------

    fun startDirectRecording(block: TzxBlock.DirectRecording) {
        require(block.tStatesPerSample > 0)
        require(block.usedBitsLastByte in 1..8)
        require(block.pauseMs >= 0)

        data = block.data
        directTStatesPerSample = block.tStatesPerSample
        usedBitsLastByte = block.usedBitsLastByte
        pauseMs = block.pauseMs

        byteIndex = 0
        bitIndex = 7
        pulseSamplesRemaining = 0
        silenceSamplesRemaining = 0
        pauseLeadSamplesRemaining = 0
        directSampleActive = false
        // No se reinicia el acumulador temporal ni se invierte la polaridad.
        phase = Phase.DIRECT_RECORDING
    }

    // -----------------------------------------
    // INICIAR BLOQUE ESTÁNDAR
    // -----------------------------------------

    fun startStandardBlock(
        data: ByteArray,
        pilotCount: Int,
        pauseMs: Int = 0
    ) {

        startBlock(
            data = data,
            pilotPulseLength = 2168,
            pilotPulseCount = pilotCount,
            syncFirstPulseLength = 667,
            syncSecondPulseLength = 735,
            zeroBitPulseLength = 855,
            oneBitPulseLength = 1710,
            usedBitsLastByte = 8,
            pauseMs = pauseMs
        )
    }

    // -----------------------------------------
    // INICIAR BLOQUE TURBO
    // -----------------------------------------

    fun startTurboBlock(
        block: TzxBlock.TurboSpeedData
    ) {

        startBlock(
            data = block.data,
            pilotPulseLength = block.pilotPulseLength,
            pilotPulseCount = block.pilotPulseCount,
            syncFirstPulseLength = block.syncFirstPulseLength,
            syncSecondPulseLength = block.syncSecondPulseLength,
            zeroBitPulseLength = block.zeroBitPulseLength,
            oneBitPulseLength = block.oneBitPulseLength,
            usedBitsLastByte = block.usedBitsLastByte,
            pauseMs = block.pauseMs
        )
    }

    private fun startBlock(
        data: ByteArray,
        pilotPulseLength: Int,
        pilotPulseCount: Int,
        syncFirstPulseLength: Int,
        syncSecondPulseLength: Int,
        zeroBitPulseLength: Int,
        oneBitPulseLength: Int,
        usedBitsLastByte: Int,
        pauseMs: Int
    ) {

        require(usedBitsLastByte in 1..8) {
            "Invalid final bit count"
        }

        require(
            pilotPulseLength > 0 &&
                    syncFirstPulseLength > 0 &&
                    syncSecondPulseLength > 0 &&
                    zeroBitPulseLength > 0 &&
                    oneBitPulseLength > 0
        ) {
            "Invalid pulse duration"
        }

        this.data = data
        this.pilotLength = pilotPulseLength
        this.pilotRemaining = pilotPulseCount

        this.sync1Length = syncFirstPulseLength
        this.sync2Length = syncSecondPulseLength

        this.zeroLength = zeroBitPulseLength
        this.oneLength = oneBitPulseLength

        this.usedBitsLastByte = usedBitsLastByte
        this.pauseMs = pauseMs

        byteIndex = 0
        bitIndex = 7
        halfPulse = 0

        pulseSamplesRemaining = 0
        silenceSamplesRemaining = 0
        pauseLeadSamplesRemaining = 0

        // PRUEBA: conservar la polaridad al iniciar bloques estandar/turbo.
        // No modificar la polaridad en los bloques 0x12, 0x13 y 0x14.

        phase = when {
            pilotRemaining > 0 -> Phase.PILOT
            else -> Phase.SYNC1
        }
    }

    // Permite reutilizar un mismo buffer.
    // Devuelve el número de muestras generadas.

    fun fillBuffer(buffer: ShortArray): Int {

        var offset = 0

        while (offset < buffer.size) {

            if (pulseSamplesRemaining > 0) {

                val count = minOf(
                    pulseSamplesRemaining,
                    buffer.size - offset
                )

                buffer.fill(
                    signalLevel.toShort(),
                    offset,
                    offset + count
                )

                lastPulseLevel = signalLevel
                offset += count
                pulseSamplesRemaining -= count

                if (pulseSamplesRemaining == 0 && !directSampleActive) {
                    signalLevel = -signalLevel
                }

                continue
            }

            // Primer milisegundo: nivel opuesto al último pulso emitido.
            if (pauseLeadSamplesRemaining > 0) {
                val count = minOf(pauseLeadSamplesRemaining, buffer.size - offset)
                buffer.fill(pauseLeadLevel.toShort(), offset, offset + count)
                offset += count
                pauseLeadSamplesRemaining -= count
                continue
            }

            if (silenceSamplesRemaining > 0) {

                val count = minOf(
                    silenceSamplesRemaining,
                    buffer.size - offset
                )

                buffer.fill(
                    0,
                    offset,
                    offset + count
                )

                offset += count
                silenceSamplesRemaining -= count

                continue
            }

            when (phase) {

                Phase.GENERALIZED -> {
                    val block = generalizedBlock ?: error("0x19 block not started")
                    if (generalizedCurrentSymbol == null) {
                        val symbol = nextGeneralizedSymbol(block)
                        if (symbol == null) {
                            finishData()
                            continue
                        }
                        generalizedCurrentSymbol = symbol
                        generalizedPulseIndex = 0
                        // signalLevel guarda el nivel del siguiente pulso,
                        // que normalmente ya es opuesto al último pulso emitido.
                        signalLevel = when (symbol.flags and 3) {
                            0 -> signalLevel      // Create edge
                            1 -> -signalLevel     // Extend previous pulse
                            2 -> -AMPLITUDE       // Force low level
                            else -> AMPLITUDE     // Force high level
                        }
                    }
                    val symbol = generalizedCurrentSymbol!!
                    if (generalizedPulseIndex < symbol.pulseLengths.size) {
                        schedulePulse(symbol.pulseLengths[generalizedPulseIndex++])
                    } else {
                        generalizedCurrentSymbol = null
                    }
                }

                Phase.CSW -> {
                    if (cswIndex < cswLengths.size) {
                        // Los pulsos CSW se miden en muestras a cswRate.
                        val exact = cswLengths[cswIndex++].toDouble() * sampleRate /
                                cswRate + sampleRemainder
                        pulseSamplesRemaining = exact.toInt()
                        sampleRemainder = exact - pulseSamplesRemaining
                        // Alternar entre pulsos CSW, pero conservar el último nivel.
                        directSampleActive = cswIndex == cswLengths.size
                        if (pulseSamplesRemaining == 0 && !directSampleActive) signalLevel = -signalLevel
                    } else {
                        finishData()
                    }
                }

                Phase.PULSE_SEQUENCE -> {
                    if (sequenceIndex < sequenceLengths.size) {
                        schedulePulse(sequenceLengths[sequenceIndex])
                        sequenceIndex++
                    } else {
                        phase = Phase.FINISHED
                    }
                }

                Phase.PURE_TONE -> {
                    if (pureToneRemaining > 0) {
                        schedulePulse(pureToneLength)
                        pureToneRemaining--
                    } else {
                        phase = Phase.FINISHED
                    }
                }

                Phase.PILOT -> {

                    if (pilotRemaining > 0) {

                        schedulePulse(pilotLength)
                        pilotRemaining--

                    } else {
                        phase = Phase.SYNC1
                    }
                }

                Phase.SYNC1 -> {

                    schedulePulse(sync1Length)
                    phase = Phase.SYNC2
                }

                Phase.SYNC2 -> {

                    schedulePulse(sync2Length)
                    phase = Phase.DATA
                }

                Phase.DIRECT_RECORDING -> {
                    if (byteIndex >= data.size) {
                        finishData()
                    } else {
                        val value = data[byteIndex].toInt() and 0xFF
                        val bit = (value shr bitIndex) and 1
                        signalLevel = if (bit == 1) AMPLITUDE else -AMPLITUDE

                        // Cada bit es un nivel constante durante N T-states.
                        // No hay inversión automática al terminar la muestra.
                        directSampleActive = true
                        val exactSamples = directTStatesPerSample.toDouble() *
                                sampleRate / cpuClock + sampleRemainder
                        pulseSamplesRemaining = exactSamples.toInt()
                        sampleRemainder = exactSamples - pulseSamplesRemaining

                        bitIndex--
                        val finalBit = if (byteIndex == data.lastIndex)
                            8 - usedBitsLastByte else 0
                        if (bitIndex < finalBit) {
                            byteIndex++
                            bitIndex = 7
                        }
                        // Si dura menos de una muestra PCM, avanzamos al
                        // siguiente bit conservando el error de redondeo.
                    }
                }

                Phase.DATA -> {

                    if (byteIndex >= data.size) {

                        finishData()

                    } else {

                        val value =
                            data[byteIndex].toInt() and 0xFF

                        val bit =
                            (value shr bitIndex) and 1

                        val length =
                            if (bit == 1) {
                                oneLength
                            } else {
                                zeroLength
                            }

                        schedulePulse(length)

                        halfPulse++

                        if (halfPulse == 2) {

                            halfPulse = 0
                            bitIndex--

                            val lastByte =
                                byteIndex == data.lastIndex

                            val finalBit =
                                if (lastByte) {
                                    8 - usedBitsLastByte
                                } else {
                                    0
                                }

                            if (bitIndex < finalBit) {

                                byteIndex++
                                bitIndex = 7
                            }
                        }
                    }
                }

                Phase.SILENCE -> {
                    if (pauseEndsLow) {
                        signalLevel = -AMPLITUDE
                        lastPulseLevel = -AMPLITUDE
                    }
                    pauseEndsLow = false
                    phase = Phase.FINISHED
                }

                Phase.FINISHED -> {
                    break
                }
            }
        }

        return offset
    }

    // -----------------------------------------
    // CONVERSIÓN T-STATES → MUESTRAS
    // -----------------------------------------

    private fun schedulePulse(tStates: Int) {

        directSampleActive = false
        val exactSamples =
            tStates.toDouble() * sampleRate /
                    cpuClock + sampleRemainder

        pulseSamplesRemaining =
            exactSamples.toInt()

        sampleRemainder =
            exactSamples - pulseSamplesRemaining

        // A 44100 y 48000 Hz los pulsos estándar
        // siempre producen varias muestras.
        // Se mantiene el acumulador para
        // conservar el tiempo total.
        if (pulseSamplesRemaining == 0) {
            signalLevel = -signalLevel
        }
    }

    // -----------------------------------------
    // FIN DE DATOS Y PAUSA
    // -----------------------------------------

    private fun finishData() {
        if (pauseMs > 0) startPause(pauseMs)
        else phase = Phase.FINISHED
    }

    // Silencio adicional: no es un bloque TZX y no añade un flanco.
    fun startFinalSilence() {
        pulseSamplesRemaining = 0
        pauseLeadSamplesRemaining = 0
        silenceSamplesRemaining = sampleRate * 2
        pauseEndsLow = false
        phase = Phase.SILENCE
    }

    fun startPause(milliseconds: Int) {
        require(milliseconds >= 0)
        if (milliseconds == 0) return
        pulseSamplesRemaining = 0
        val total = (sampleRate.toLong() * milliseconds / 1000L).toInt()
        pauseLeadLevel = -lastPulseLevel
        pauseLeadSamplesRemaining = minOf(sampleRate / 1000, total)
        silenceSamplesRemaining = total - pauseLeadSamplesRemaining
        pauseEndsLow = true
        phase = Phase.SILENCE
    }

    // -----------------------------------------
    // CONSULTAR FIN DE BLOQUE
    // -----------------------------------------

    fun isFinished(): Boolean {

        return phase == Phase.FINISHED &&
                pulseSamplesRemaining == 0 &&
                pauseLeadSamplesRemaining == 0 &&
                silenceSamplesRemaining == 0
    }

}
