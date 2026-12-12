package com.example.zxtapeplayer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException

@Composable
fun ZxLibraryScreen(favorites: ZxFavorites, favoritesOnly: Boolean, cache: ZxLibraryCache, onClose: () -> Unit, onCancelLoad: () -> Unit, onLoad: (ByteArray, String, (String?) -> Unit) -> Unit, credit: Pair<String, Boolean>? = null, onExitLibrary: () -> Unit = onClose) {
    var nextCredit by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var query by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var request by remember { mutableStateOf<ZxRequest?>(null) }
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var letter by remember { mutableStateOf<Char?>(null) }
    var games by remember { mutableStateOf(emptyList<ZxGame>()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<ZxGame?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var downloadError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var choices by remember { mutableStateOf<List<Pair<ByteArray, String>>>(emptyList()) }
    var choice by remember { mutableIntStateOf(-1) }
    fun cancelDownload() { if (request == null && downloading && choices.isEmpty()) onCancelLoad(); request?.cancel(); request = null; job?.cancel(); choices = emptyList(); downloading = false; downloadError = null }
    DisposableEffect(Unit) { onDispose { request?.cancel() } }
    fun loadEntry(entry: Pair<ByteArray, String>) {
        choices = emptyList()
        downloading = true
        onLoad(entry.first, entry.second) { failure ->
            downloading = false
            if (failure == null) onExitLibrary() else downloadError = failure
        }
    }
    if (choices.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { choices = emptyList(); downloading = false },
            title = { Text("Select tape file") },
            text = {
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    item { Text("This archive contains multiple tape files (TAP/TZX).") }
                    items(choices.size) { index ->
                        val entry = choices[index]
                        Row(Modifier.fillMaxWidth().clickable { choice = index }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = choice == index, onClick = { choice = index })
                            Column(Modifier.weight(1f)) {
                                Text(entry.second)
                                Text("${entry.first.size} bytes", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = { Button(shape = RoundedCornerShape(6.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB52B32), contentColor = Color.White), enabled = choice in choices.indices, onClick = { choices.getOrNull(choice)?.let { loadEntry(it) } }) { Text("LOAD TAPE") } },
            dismissButton = { TextButton(onClick = { choices = emptyList(); downloading = false }) { Text("CANCEL") } }
        )
    }
    BackHandler { if (!downloading) { if (selected != null) selected = null else onClose() } }
    val listingRequest = remember(letter, search, retry) { ZxRequest(120) }
    DisposableEffect(listingRequest) { onDispose { listingRequest.cancel() } }
    LaunchedEffect(letter, search, retry) {
        if (favoritesOnly && credit == null) { listingRequest.close(); return@LaunchedEffect }
        val current = letter
        if (credit == null && current == null && search.isBlank()) { listingRequest.close(); return@LaunchedEffect }
        error = null
        games = emptyList()
        busy = true
        try {
            games = if (credit != null) withContext(Dispatchers.IO) { ZxInfoClient.byCredit(credit.first, credit.second, listingRequest) } else if (search.isNotBlank()) withContext(Dispatchers.IO) { ZxInfoClient.search(search, listingRequest) } else cache[current!!] ?: withContext(Dispatchers.IO) { ZxInfoClient.byLetter(current!!, listingRequest) }.also { cache.put(current!!, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]?.isActive == true) error = e.message ?: "Connection failed"
        } finally { listingRequest.close(); if (kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]?.isActive == true) busy = false }
    }
    val listState = key(letter, search) { rememberLazyListState() }
    nextCredit?.let { target ->
        key(target) {
            ZxLibraryScreen(favorites, false, cache, onClose = { nextCredit = null }, onCancelLoad = onCancelLoad, onLoad = onLoad, credit = target, onExitLibrary = onExitLibrary)
        }
        return
    }
    selected?.let { game ->
        ZxGameDetail(game, onCredit = { name, author -> nextCredit = name to author }, favorite = favorites.contains(game.id), onFavorite = { favorites.toggle(game) }, canCancel = downloading && choices.isEmpty(), onCancel = { cancelDownload() }, onBack = { selected = null; downloadError = null }, downloading = downloading, error = downloadError, onLoad = load@{ tape ->
            if (!game.canLoad || tape !in game.tapes) return@load
            downloading = true
            downloadError = null
            val active = ZxRequest()
            request = active
            job = scope.launch {
                try {
                    val entries = withContext(Dispatchers.IO) { active.use {
                        val verified = ZxInfoClient.currentTape(game, tape, it)
                        TzxDownloader.download(verified, it)
                    } }
                    if (request !== active) return@launch
                    request = null
                    if (entries.size == 1) loadEntry(entries.single())
                    else { choice = -1; choices = entries }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (request !== active) return@launch
                    request = null
                    downloading = false
                    downloadError = TzxDownloader.errorMessage(e)
                }
            }
        })
        return
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onClose) { Text("‹ Back") }
            Text(if (credit != null) (if (credit.second) "AUTHOR" else "PUBLISHER") else if (favoritesOnly) "FAVORITES" else "ZX LIBRARY", style = MaterialTheme.typography.titleLarge)
        }
        if (!favoritesOnly && credit == null) {
        Row(verticalAlignment = Alignment.CenterVertically) {

            OutlinedTextField(query, { query = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("Search games") })
            TextButton(onClick = { search = query.trim(); letter = null; retry++ }, enabled = query.isNotBlank()) { Text("SEARCH") }
        }
        Spacer(Modifier.height(8.dp))
        HorizontalDivider()
        Spacer(Modifier.height(8.dp))
        "#ABCDEFGHIJKLMNOPQRSTUVWXYZ".chunked(7).forEach { group ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                group.forEach { ch ->
                    FilledTonalButton(shape = RoundedCornerShape(6.dp), onClick = { search = ""; query = ""; letter = ch }, modifier = Modifier.weight(1f).height(42.dp),
                        contentPadding = PaddingValues(0.dp), colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (letter == ch) Color(0xFFB52B32) else Color(0xFFB52B32).copy(alpha = 0.18f),
                            contentColor = if (letter == ch) Color.White else MaterialTheme.colorScheme.onSurface)) { Text(ch.toString()) }
                }
                repeat(7 - group.length) { Spacer(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(3.dp))
        }
        }
        HorizontalDivider()
        val visibleGames = if (favoritesOnly) favorites.games else games
        when {
            credit == null && !favoritesOnly && letter == null && search.isBlank() -> Text("Select a letter", Modifier.padding(12.dp))
            busy -> { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("Scanning ZXInfo…", Modifier.padding(12.dp)) }
            error != null -> { Text(error.orEmpty(), Modifier.padding(12.dp)); Button(onClick = { retry++ }) { Text("Retry") } }
            else -> {
                Text("${if (credit != null) credit.first else if (favoritesOnly) "Favorites" else if (search.isNotBlank()) search else letter} — ${visibleGames.size} games", Modifier.padding(vertical = 10.dp))
                key(letter, search) {
                    LazyColumn(Modifier.weight(1f), state = listState) {
                        items(visibleGames, key = { it.id }) { game ->
                            Row(Modifier.fillMaxWidth().clickable { selected = game }.padding(vertical = 10.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("▣", Modifier.padding(end = 12.dp), color = MaterialTheme.colorScheme.secondary)
                                Column(Modifier.weight(1f)) {
                                    Text(game.title, style = MaterialTheme.typography.titleMedium)
                                    Text("${game.publisher ?: "Unknown publisher"} · ${game.year?.toString() ?: "Unknown year"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                Text("›", Modifier.padding(start = 8.dp))
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}
