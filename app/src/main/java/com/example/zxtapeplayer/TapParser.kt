package com.example.zxtapeplayer

/** Local TAP files: little-endian length followed by raw ROM tape bytes. */
object TapParser {
    fun parse(bytes: ByteArray): TzxFile {
        if (bytes.isEmpty()) throw TzxFormatException("Empty TAP file")
        if (bytes.size > TzxParser.MAX_FILE_BYTES) throw TzxFormatException("TAP file exceeds 32 MiB limit")
        val blocks = mutableListOf<TzxBlock>()
        var offset = 0
        var budget = 0L
        while (offset < bytes.size) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            if (blocks.size >= 500_000) throw TzxFormatException("Too many TAP blocks")
            val start = offset
            if (bytes.size - offset < 2) throw TzxFormatException("Incomplete TAP length at offset $start")
            val length = (bytes[offset].toInt() and 255) or ((bytes[offset + 1].toInt() and 255) shl 8)
            offset += 2
            if (length < 2 || length > bytes.size - offset) throw TzxFormatException("Invalid TAP block length at offset $start")
            budget += 128L + length
            if (budget > 96L * 1024 * 1024) throw TzxFormatException("TAP exceeds parser memory budget (96 MiB)")
            val data = bytes.copyOfRange(offset, offset + length)
            val pilot = if ((data[0].toInt() and 255) < 128) 8063 else 3223
            blocks.add(TzxBlock.StandardSpeedData(1000, data, pilot))
            offset += length
        }
        // Internal representation only; TAP itself has no version header.
        return TzxFile(1, 20, blocks)
    }
}
