package id.adesu.anilist

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import id.adesu.anilist.data.Anime
import id.adesu.anilist.data.AniListApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.URLEncoder

private val Ink = Color(0xFF0B1622)
private val Panel = Color(0xFF151F2E)
private val PanelRaised = Color(0xFF1C2A3A)
private val Blue = Color(0xFF3DB4F2)
private val Muted = Color(0xFF9FADBD)

class MainActivity : ComponentActivity() {
    private val model by viewModels<AppModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleOAuth(intent)
        getSharedPreferences("adesu", MODE_PRIVATE).getString("token", null)?.let(model::setToken)
        setContent {
            AniTheme {
                Surface(Modifier.fillMaxSize(), color = Ink) {
                    AniApp(model, onLogin = { clientId ->
                        val prefs = getSharedPreferences("adesu", MODE_PRIVATE)
                        prefs.edit().putString("client_id", clientId).apply()
                        val uri = Uri.parse("https://anilist.co/api/v2/oauth/authorize?client_id=${URLEncoder.encode(clientId, "UTF-8")}&response_type=token")
                        startActivity(Intent(Intent.ACTION_VIEW, uri))
                    }, onLogout = {
                        getSharedPreferences("adesu", MODE_PRIVATE).edit().remove("token").apply()
                        model.setToken(null)
                    })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOAuth(intent)
    }

    private fun handleOAuth(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme != "adesu" || uri.host != "oauth") return
        val token = uri.fragment?.split("&")?.firstOrNull { it.startsWith("access_token=") }
            ?.substringAfter("=")
        if (!token.isNullOrBlank()) {
            getSharedPreferences("adesu", MODE_PRIVATE).edit().putString("token", token).apply()
            model.setToken(token)
        }
    }
}

class AppModel : ViewModel() {
    private val api = AniListApi()
    var tab by mutableStateOf("Home")
        private set
    var items by mutableStateOf<List<Anime>>(emptyList())
        private set
    var selected by mutableStateOf<Anime?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var token by mutableStateOf<String?>(null)
        private set
    var viewer by mutableStateOf<JSONObject?>(null)
        private set
    private var searchJob: Job? = null
        private set

    init { loadHome() }

    fun setTab(value: String) {
        selected = null
        tab = value
        if (value == "Home") loadHome()
        if (value == "List") loadList()
        if (value == "Profile") loadProfile()
    }

    fun setToken(value: String?) {
        token = value
        if (value != null) { loadProfile(); loadList() }
        else { viewer = null; items = emptyList() }
    }

    fun loadHome() = runLoad { items = api.home() }
    fun search(term: String) {
        searchJob?.cancel()
        if (term.isBlank()) {
            items = emptyList()
            loading = false
            return
        }
        searchJob = viewModelScope.launch {
            delay(350)
            loading = true
            error = null
            runCatching { items = api.search(term) }
                .onFailure { error = it.message ?: "Pencarian gagal." }
            loading = false
        }
    }
    fun loadList() = runLoad { if (token != null) items = api.viewerList(token!!) else items = emptyList() }
    fun loadProfile() = runLoad { if (token != null) viewer = api.viewer(token!!) }
    fun open(anime: Anime) {
        selected = anime
        viewModelScope.launch {
            runCatching { api.detail(anime.id) }.onSuccess { selected = it }
        }
    }
    fun updateStatus(status: String) {
        val anime = selected ?: return
        val auth = token ?: return
        viewModelScope.launch {
            runCatching { api.saveList(auth, anime.id, status) }
                .onSuccess { error = "Daftar berhasil diperbarui." }
                .onFailure { error = it.message ?: "Gagal memperbarui daftar." }
        }
    }
    fun dismissMessage() { error = null }

    private fun runLoad(block: suspend () -> Unit) {
        viewModelScope.launch {
            loading = true
            error = null
            runCatching { block() }.onFailure { error = it.message ?: "Tidak dapat memuat AniList." }
            loading = false
        }
    }
}

@Composable
private fun AniTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Blue,
            background = Ink,
            surface = Panel,
            onPrimary = Color.White,
            onBackground = Color.White,
            onSurface = Color.White,
            secondary = Muted
        ),
        content = content
    )
}

@Composable
private fun AniApp(model: AppModel, onLogin: (String) -> Unit, onLogout: () -> Unit) {
    var search by remember { mutableStateOf("") }
    var showLogin by remember { mutableStateOf(false) }
    var clientId by remember { mutableStateOf("") }
    val tabs = listOf("Home", "Search", "List", "Profile")
    Scaffold(
        containerColor = Ink,
        bottomBar = {
            if (model.selected == null) NavigationBar(containerColor = Panel) {
                tabs.forEach { tab ->
                    val icon = when (tab) {
                        "Home" -> Icons.Default.Home
                        "Search" -> Icons.Default.Search
                        "List" -> Icons.Default.Bookmarks
                        else -> Icons.Default.Person
                    }
                    NavigationBarItem(
                        selected = model.tab == tab,
                        onClick = { model.setTab(tab) },
                        icon = { Icon(icon, null) },
                        label = { Text(tab) },
                        colors = NavigationBarItemDefaults.colors(selectedIconColor = Blue, indicatorColor = PanelRaised)
                    )
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("AniList", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Blue)
                IconButton(onClick = { showLogin = true }) { Icon(Icons.Default.Settings, "Settings", tint = Muted) }
            }
            if (model.selected != null) {
                DetailScreen(model.selected!!, model.token != null, onBack = { model.setTab(model.tab) }, onStatus = model::updateStatus)
            } else {
                when (model.tab) {
                    "Home" -> MediaFeed("Trending Now", model.items, model.loading, model.error, model::open, onRetry = model::loadHome)
                    "Search" -> {
                        OutlinedTextField(
                            value = search, onValueChange = { search = it; model.search(it) },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            placeholder = { Text("Search anime") },
                            leadingIcon = { Icon(Icons.Default.Search, null) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Blue, unfocusedBorderColor = PanelRaised)
                        )
                        MediaFeed("Search results", model.items, model.loading, model.error, model::open, onRetry = { model.search(search) })
                    }
                    "List" -> if (model.token == null) LoginPrompt { showLogin = true }
                        else MediaFeed("My anime list", model.items, model.loading, model.error, model::open, onRetry = model::loadList)
                    "Profile" -> ProfileScreen(model.viewer, model.token != null) { showLogin = true }
                }
            }
        }
    }
    if (showLogin) {
        AlertDialog(
            onDismissRequest = { showLogin = false },
            title = { Text("Connect AniList") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Masukkan Client ID aplikasi AniList kamu. Redirect URL pada AniList Developer Settings harus: adesu://oauth")
                    OutlinedTextField(value = clientId, onValueChange = { clientId = it }, label = { Text("AniList Client ID") }, singleLine = true)
                }
            },
            confirmButton = { TextButton(onClick = { if (clientId.isNotBlank()) { onLogin(clientId.trim()); showLogin = false } }) { Text("Login", color = Blue) } },
            dismissButton = { TextButton(onClick = { showLogin = false }) { Text("Batal") } },
            containerColor = Panel
        )
    }
}

@Composable
private fun MediaFeed(title: String, items: List<Anime>, loading: Boolean, error: String?, onOpen: (Anime) -> Unit, onRetry: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Text(title, Modifier.padding(start = 18.dp, top = 10.dp, bottom = 12.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        when {
            loading && items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Blue) }
            error != null && items.isEmpty() -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(error, color = Muted)
                TextButton(onClick = onRetry) { Text("Coba lagi") }
            }
            items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Cari anime favoritmu.", color = Muted) }
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(items, key = { it.id }) { anime ->
                    Column(Modifier.clickable { onOpen(anime) }) {
                        AsyncImage(
                            model = anime.cover,
                            contentDescription = anime.title,
                            modifier = Modifier.fillMaxWidth().aspectRatio(0.69f).clip(RoundedCornerShape(5.dp)).background(PanelRaised),
                            contentScale = ContentScale.Crop
                        )
                        Text(anime.title, Modifier.padding(top = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        anime.score?.let { Text("★ ${it}%", color = Blue, style = MaterialTheme.typography.labelSmall) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailScreen(anime: Anime, loggedIn: Boolean, onBack: () -> Unit, onStatus: (String) -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Box(Modifier.fillMaxWidth().height(190.dp).background(PanelRaised)) {
                AsyncImage(anime.banner ?: anime.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Color(0x990B1622)))
                IconButton(onClick = onBack, modifier = Modifier.align(Alignment.TopStart)) { Icon(Icons.Default.ArrowBack, null, tint = Color.White) }
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                AsyncImage(anime.cover, null, Modifier.width(112.dp).height(160.dp).clip(RoundedCornerShape(5.dp)).background(PanelRaised), contentScale = ContentScale.Crop)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(anime.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    anime.english?.let { Text(it, color = Muted, style = MaterialTheme.typography.bodySmall) }
                    Text(listOfNotNull(anime.format, anime.seasonYear?.toString(), anime.episodes?.let { "${it} eps" }).joinToString(" • "), color = Muted, style = MaterialTheme.typography.bodySmall)
                    anime.score?.let { Text("Score  ${it}%", color = Blue, fontWeight = FontWeight.Bold) }
                    if (loggedIn) {
                        var expanded by remember { mutableStateOf(false) }
                        Box {
                            OutlinedButton(onClick = { expanded = true }) { Text("Add to list") }
                            DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                                listOf("CURRENT", "PLANNING", "COMPLETED", "PAUSED", "DROPPED").forEach { status ->
                                    DropdownMenuItem(text = { Text(status.lowercase().replaceFirstChar { it.uppercase() }) }, onClick = { onStatus(status); expanded = false })
                                }
                            }
                        }
                    }
                }
            }
            if (anime.genres.isNotEmpty()) Text(anime.genres.joinToString("  •  "), Modifier.padding(horizontal = 16.dp), color = Blue, style = MaterialTheme.typography.bodySmall)
            Text("Description", Modifier.padding(start = 16.dp, top = 18.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(anime.description?.replace(Regex("<[^>]*>"), "") ?: "No description available.", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = Muted, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun LoginPrompt(onLogin: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Icons.Default.Bookmarks, null, tint = Blue, modifier = Modifier.size(48.dp))
        Text("Your AniList", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Login untuk melihat dan mengelola daftar anime kamu.", color = Muted)
        Button(onClick = onLogin, modifier = Modifier.padding(top = 16.dp)) { Text("Login with AniList") }
    }
}

@Composable
private fun ProfileScreen(viewer: JSONObject?, loggedIn: Boolean, onLogin: () -> Unit) {
    if (!loggedIn || viewer == null) {
        LoginPrompt(onLogin)
    } else {
        Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(viewer.optString("name"), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            val stats = viewer.optJSONObject("statistics")?.optJSONObject("anime")
            Text("Anime completati: ${stats?.optInt("count") ?: 0}", color = Muted)
            Text("Episode watched: ${stats?.optInt("episodesWatched") ?: 0}", color = Muted)
            Text("Minutes watched: ${stats?.optInt("minutesWatched") ?: 0}", color = Muted)
        }
    }
}
