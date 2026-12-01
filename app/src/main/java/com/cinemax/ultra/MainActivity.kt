package com.cinemax.ultra

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val deep = mutableStateOf<String?>(null)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(applicationContext)
        handle(intent)
        setContent { Theme { App(deep) } }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }
    private fun handle(i: Intent?) {
        i?.data?.getQueryParameter("id")?.takeIf { it.isNotBlank() }?.let { deep.value = it }
    }
}

@Composable
fun Theme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFFE50914), background = Color.Black, surface = Color(0xFF0D0D10),
            onBackground = Color.White, onSurface = Color.White, surfaceVariant = Color(0xFF1A1A20)),
        content = content)
}

fun play(c: Context, id: String, title: String, url: String) =
    c.startActivity(Intent(c, PlayerActivity::class.java).putExtra("id", id).putExtra("title", title).putExtra("url", url))

fun playList(c: Context, id: String, title: String, eps: List<Episode>, start: Int) =
    c.startActivity(Intent(c, PlayerActivity::class.java).putExtra("id", id).putExtra("title", title)
        .putExtra("url", eps[start].url).putExtra("urls", eps.map { it.url }.toTypedArray())
        .putExtra("names", eps.map { it.name }.toTypedArray()).putExtra("start", start))

fun shareLink(i: Item) = "${BuildConfig.SHARE_BASE}?p=archive&id=${Uri.encode(i.id)}"

fun share(c: Context, title: String, link: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, "$title\n$link")
    c.startActivity(Intent.createChooser(send, "Share via"))
}

fun norm(s: String): String {
    val t = s.trim()
    return when {
        t.startsWith("http://") || t.startsWith("https://") -> t
        t.contains(".") && !t.contains(" ") -> "https://$t"
        else -> "https://duckduckgo.com/?q=" + Uri.encode(t)
    }
}

@Composable
fun App(deep: MutableState<String?>) {
    val nav = rememberNavController()
    val back by nav.currentBackStackEntryAsState()
    val route = back?.destination?.route
    LaunchedEffect(deep.value) {
        deep.value?.let { nav.navigate("detail/" + Uri.encode(it)); deep.value = null }
    }
    Scaffold(containerColor = Color.Black, bottomBar = {
        if (route == "home" || route == "library" || route == "browser") NavigationBar {
            listOf("home" to Icons.Default.Home, "library" to Icons.Default.Favorite, "browser" to Icons.Default.Search)
                .forEach { (r, ic) ->
                    NavigationBarItem(
                        selected = route == r,
                        onClick = { nav.navigate(r) { popUpTo("home"); launchSingleTop = true } },
                        icon = { Icon(ic, r) },
                        label = { Text(r.replaceFirstChar { it.uppercase() }) })
                }
        }
    }) { pad ->
        NavHost(nav, "home", Modifier.padding(pad)) {
            composable("home") { HomeScreen { nav.navigate("detail/" + Uri.encode(it.id)) } }
            composable("library") { LibraryScreen { nav.navigate("detail/" + Uri.encode(it.id)) } }
            composable("browser") { BrowserScreen() }
            composable("detail/{id}") { DetailScreen(it.arguments?.getString("id") ?: "") { nav.popBackStack() } }
        }
    }
}

val chips = listOf(
    "All" to "", "Hindi" to "language:(Hindi OR hin)", "English" to "language:(English OR eng)",
    "Discover (TMDB)" to "tmdb", "Animated" to "subject:(animation OR cartoon)", "Classic" to "year:[1920 TO 1959]",
    "Horror" to "subject:horror", "Sci-Fi" to "subject:(\"science fiction\")")

@Composable
fun Poster(i: Item, onOpen: (Item) -> Unit) {
    Column(Modifier.clickable { onOpen(i) }) {
        AsyncImage(i.poster, i.title,
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)).background(Color(0xFF1A1A20)),
            contentScale = ContentScale.Crop)
        Text(i.title, color = Color.White, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun HomeScreen(onOpen: (Item) -> Unit) {
    var q by remember { mutableStateOf("") }
    var chip by remember { mutableIntStateOf(0) }
    var list by remember { mutableStateOf(emptyList<Item>()) }
    var busy by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableIntStateOf(1) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(q, chip) {
        delay(350); busy = true; err = null; page = 1
        try { list = Catalog.search(q, chips[chip].second) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { err = "Couldn't load: ${e.message}"; list = emptyList() }
        busy = false
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Text("CINEMAX ULTRA", color = MaterialTheme.colorScheme.primary, fontSize = 22.sp,
            fontWeight = FontWeight.Black, modifier = Modifier.padding(vertical = 10.dp))
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text("Search movies & series") })
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            itemsIndexed(chips) { i, c -> FilterChip(chip == i, { chip = i }, { Text(c.first) }) }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        err?.let { Text(it, color = Color(0xFFFF6B6B)) }
        if (!busy && err == null && list.isEmpty()) Text("No results from the connected providers.", color = Color.Gray)
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(list, key = { it.id }) { Poster(it, onOpen) }
            if (list.size >= 30) item(span = { GridItemSpan(maxLineSpan) }) {
                OutlinedButton({
                    scope.launch {
                        try { list = (list + Catalog.search(q, chips[chip].second, page + 1)).distinctBy { it.id }; page++ }
                        catch (e: CancellationException) { throw e }
                        catch (e: Exception) { err = "Couldn't load more: ${e.message}" }
                    }
                }, Modifier.fillMaxWidth()) { Text("Load more") }
            }
        }
    }
}

@Composable
fun DetailScreen(id: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var item by remember { mutableStateOf(Mem.get(id)) }
    var src by remember { mutableStateOf<List<Src>?>(null) }
    var fav by remember { mutableStateOf(Store.isFav(id)) }
    var err by remember { mutableStateOf<String?>(null) }
    var eps by remember { mutableStateOf(emptyList<Episode>()) }
    var ex by remember { mutableStateOf<Tmdb.Extras?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(id) {
        try {
            val i = item ?: Catalog.item(id)
            item = i
            if (i != null) {
                try { if (i.provider == "TMDB") ex = Tmdb.extras(i) } catch (e: CancellationException) { throw e } catch (e: Exception) { }
                src = Catalog.sources(i)
                try { eps = Catalog.episodes(i) } catch (e: CancellationException) { throw e } catch (e: Exception) { }
            } else err = "Title not found"
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { err = "Couldn't load: ${e.message}"; src = emptyList() }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
        IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        val m = item
        if (m == null) {
            if (err != null) Text(err ?: "", color = Color(0xFFFF6B6B)) else CircularProgressIndicator()
        } else {
            val link = shareLink(m)
            AsyncImage(m.poster, m.title, Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(12.dp)),
                contentScale = ContentScale.Crop)
            Text(m.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
            Text("${m.year} · Metadata language: ${m.lang.ifEmpty { "not stated" }} · ${m.provider}",
                color = Color.Gray, fontSize = 12.sp)
            val aud = Store.audio(id)
            val hindi = aud.split(",").any { it.startsWith("hi") }
            Text(if (aud.isEmpty()) "Audio languages: verified when playback starts"
                 else "Audio tracks seen: $aud" + if (hindi) " ✓ Hindi audio confirmed" else "",
                color = Color.Gray, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            val s = src
            val anyOk = s?.any { it.ok } == true
            Text(when { s == null -> "Checking sources…"; anyOk -> "Full movie available"; else -> "Not currently playable" },
                color = if (anyOk) Color(0xFF4CAF50) else Color(0xFFFFB74D), fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 8.dp))
            s?.forEach { x ->
                Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(x.label, fontSize = 13.sp)
                        Text(x.note, fontSize = 11.sp, color = if (x.ok) Color.Gray else Color(0xFFFF6B6B))
                    }
                    if (x.ok) Button({ play(ctx, id, m.title, x.url) }) { Text("Play") }
                }
            }
            ex?.let { ev ->
                Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ev.trailer?.let { k ->
                        Button({ ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$k"))) }) { Text("Trailer") }
                    }
                    ev.link?.let { lk ->
                        OutlinedButton({ ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(lk))) }) { Text("Kahan dekhein") }
                    }
                }
                Text(if (ev.where.isEmpty()) "Official streaming info abhi nahi mili" else "Streaming (" + ev.region + "): " + ev.where.joinToString(", "),
                    color = Color.Gray, fontSize = 12.sp)
            }
            if (eps.isNotEmpty()) {
                Text("Episodes (${eps.size}) · each is checked live when you tap Play; audio language is verified once playback starts",
                    color = Color.Gray, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                eps.forEachIndexed { idx, e ->
                    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.name, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val pos = Store.pos("$id#$idx") / 1000
                            Text((if (e.secs > 0) "${e.secs / 60} min" else "duration unknown") +
                                (if (pos > 30) " · resume at ${pos / 60}:${"%02d".format(pos % 60)}" else ""),
                                fontSize = 11.sp, color = Color.Gray)
                        }
                        Button({
                            scope.launch {
                                val r = Checker.check(e.url, e.name)
                                if (r.ok) playList(ctx, id, m.title, eps, idx)
                                else Toast.makeText(ctx, r.note, Toast.LENGTH_LONG).show()
                            }
                        }) { Text("Play") }
                    }
                }
            }
            Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ fav = Store.toggleFav(m) }) {
                    Icon(if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favorite")
                }
                OutlinedButton({ share(ctx, m.title, link) }) { Icon(Icons.Default.Share, "Share") }
                OutlinedButton({
                    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                        .setPrimaryClip(ClipData.newPlainText("link", link))
                    Toast.makeText(ctx, "Link copied", Toast.LENGTH_SHORT).show()
                }) { Text("Copy link") }
            }
            Text(m.desc.ifEmpty { "No description from the provider." }, color = Color.LightGray, fontSize = 14.sp)
        }
    }
}

@Composable
fun Section(title: String, list: List<Item>, onOpen: (Item) -> Unit) {
    Column {
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 6.dp))
        if (list.isEmpty()) Text("Nothing here yet", color = Color.Gray)
        else LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(list, key = { it.id }) { Box(Modifier.width(110.dp)) { Poster(it, onOpen) } }
        }
    }
}

@Composable
fun LibraryScreen(onOpen: (Item) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    val hist = remember { Store.history() }
    val favs = remember { Store.favs() }
    LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Text("My library", fontSize = 22.sp, fontWeight = FontWeight.Black) }
        item {
            Column {
                OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Play a video URL you're authorized to use") })
                Button({
                    scope.launch {
                        msg = "Checking…"
                        val r = Checker.check(url.trim(), "URL")
                        msg = r.note
                        if (r.ok) play(ctx, "", "Video", r.url)
                    }
                }, Modifier.padding(top = 6.dp)) { Text("Check & play") }
                Text(msg, color = Color.Gray, fontSize = 12.sp)
            }
        }
        item { Section("Continue watching / history", hist, onOpen) }
        item { Section("Favorites", favs, onOpen) }
    }
}

@Composable
fun BrowserScreen() {
    val ctx = LocalContext.current
    var input by remember { mutableStateOf("https://archive.org/details/feature_films") }
    var cur by remember { mutableStateOf("") }
    var canBack by remember { mutableStateOf(false) }
    var canFwd by remember { mutableStateOf(false) }
    var web by remember { mutableStateOf<WebView?>(null) }
    BackHandler(canBack) { web?.goBack() }
    DisposableEffect(Unit) { onDispose { web?.destroy() } }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ web?.goBack() }, enabled = canBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            IconButton({ web?.goForward() }, enabled = canFwd) { Icon(Icons.AutoMirrored.Filled.ArrowForward, "Forward") }
            IconButton({ web?.reload() }) { Icon(Icons.Default.Refresh, "Refresh") }
            OutlinedTextField(input, { input = it }, Modifier.weight(1f), singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { web?.loadUrl(norm(input)) }))
            IconButton({ if (cur.isNotEmpty()) share(ctx, "Link", cur) }) { Icon(Icons.Default.Share, "Share") }
        }
        if (VIDEO_EXT.containsMatchIn(cur))
            Button({ play(ctx, "", "Web video", cur) }, Modifier.fillMaxWidth()) { Text("Play in CINEMAX player") }
        AndroidView(factory = { c ->
            WebView(c).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean =
                        r.url.scheme != "http" && r.url.scheme != "https"
                    override fun doUpdateVisitedHistory(v: WebView, u: String, isReload: Boolean) {
                        cur = u; input = u; canBack = v.canGoBack(); canFwd = v.canGoForward()
                    }
                }
                web = this
                loadUrl(norm(input))
            }
        }, modifier = Modifier.weight(1f).fillMaxWidth())
    }
}
