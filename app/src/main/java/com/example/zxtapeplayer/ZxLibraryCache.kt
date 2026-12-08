package com.example.zxtapeplayer

// Accessed only from the UI thread. Bound retained entries and expire old listings.
class ZxLibraryCache {
    private data class Entry(val games: List<ZxGame>, val created: Long, val weight: Long)
    private val entries = LinkedHashMap<Char, Entry>(16, 0.75f, true)
    private val ttl = 15L * 60 * 1000000000
    private val budget = 8L * 1024 * 1024
    private fun weight(g: ZxGame): Long = 512L + 2L * listOf(g.id, g.title, g.machine, g.publisher, g.authors, g.genre, g.runningScreen).sumOf { (it?.length ?: 0).toLong() } + g.tapes.sumOf { 128L + 2L * (it.path.length.toLong() + (it.comments?.length ?: 0)) }
    operator fun get(letter: Char): List<ZxGame>? {
        val entry = entries[letter] ?: return null
        if (System.nanoTime() - entry.created >= ttl) { entries.remove(letter); return null }
        return entry.games
    }
    fun put(letter: Char, games: List<ZxGame>) {
        val now = System.nanoTime()
        entries.entries.removeAll { now - it.value.created >= ttl }
        entries.remove(letter)
        val size = games.sumOf { weight(it) }
        if (size > budget) return
        while (entries.isNotEmpty() && (entries.size >= 8 || entries.values.sumOf { it.weight } + size > budget)) entries.remove(entries.keys.first())
        entries[letter] = Entry(games, now, size)
    }
}
