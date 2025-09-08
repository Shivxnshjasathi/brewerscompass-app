package com.example.brewerscompass

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.nio.channels.UnresolvedAddressException
import java.util.UUID

// ----------------------------------------------------------------------------------
// IMPORTANT: Add these dependencies to your app's build.gradle.kts file
// ----------------------------------------------------------------------------------
/*
// Kotlinx Serialization
implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.0")

// OkHttp for networking
implementation(platform("com.squareup.okhttp3:okhttp-bom:4.10.0"))
implementation("com.squareup.okhttp3:okhttp")

// ViewModel for Jetpack Compose
implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.6.2")
*/

// ----------------------------------------------------------------------------------
// NOTE: How to Keep App Size Low
// ----------------------------------------------------------------------------------
/*
1.  Enable Code Shrinking (R8/ProGuard): In your app's build.gradle.kts, ensure `isMinifyEnabled = true`
    for release builds. This removes unused code and resources.

2.  Analyze Dependencies: Use Android Studio's "Analyze APK" feature to inspect what's contributing
    to your app's size. Avoid large libraries if smaller alternatives exist.

3.  Use Vector Graphics: The app currently uses Material Icons, which are vector-based and very
    small. Prefer vectors (SVGs) over raster images (PNGs, JPGs) where possible.

4.  Optimize Resources: Compress any necessary image assets using tools like TinyPNG and place
    different resolutions in the appropriate `drawable-` folders.
*/
// ----------------------------------------------------------------------------------
// 1. DATA MODELS (for deserializing JSON from Punk API)
// ----------------------------------------------------------------------------------

@Serializable
data class Beer(
    val id: Int,
    val name: String,
    val tagline: String,
    val description: String,
    val abv: Double?,
    val ibu: Double?,
    val ebc: Double?,
    @SerialName("first_brewed") val firstBrewed: String,
    val ingredients: Ingredients,
    val method: Method,
    @SerialName("food_pairing") val foodPairing: List<String>,
    @SerialName("brewers_tips") val brewersTips: String
)

@Serializable
data class Ingredients(
    val malt: List<Malt>,
    val hops: List<Hop>,
    val yeast: String
)

@Serializable
data class Malt(
    val name: String,
    val amount: Amount
)

@Serializable
data class Hop(
    val name: String,
    val amount: Amount,
    val add: String,
    val attribute: String
)

@Serializable
data class Method(
    @SerialName("mash_temp") val mashTemp: List<MashTemp>,
    val fermentation: Fermentation,
    val twist: String?
)

@Serializable
data class MashTemp(
    val temp: Amount,
    val duration: Int?
)

@Serializable
data class Fermentation(
    val temp: Amount
)

@Serializable
data class Amount(
    val value: Double?,
    val unit: String
)

data class ChatMessage(
    val id: UUID = UUID.randomUUID(),
    val text: String,
    val isFromUser: Boolean
)


// ----------------------------------------------------------------------------------
// 2. NETWORKING CLIENT (using OkHttp)
// ----------------------------------------------------------------------------------

object ApiClient {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    private val client = OkHttpClient()

    private const val BEER_BASE_URL = "https://punkapi.online/v3/beers"
    private const val CHAT_BASE_URL = "https://text.pollinations.ai"

    suspend fun getBeers(page: Int, perPage: Int = 20): List<Beer> {
        val requestUrl = "$BEER_BASE_URL?page=$page&per_page=$perPage"
        Log.d("ApiClient", "Requesting beers from URL: $requestUrl")
        val request = Request.Builder().url(requestUrl).build()

        return withContext(Dispatchers.IO) {
            val response = client.newCall(request).execute()
            val responseBody = response.body?.string()

            if (response.isSuccessful && responseBody != null) {
                json.decodeFromString<List<Beer>>(responseBody)
            } else {
                throw Exception("API call failed with response code: ${response.code}")
            }
        }
    }

    suspend fun getChatbotResponse(prompt: String): String {
        val requestUrl = "$CHAT_BASE_URL/$prompt"
        Log.d("ApiClient", "Requesting chat response from URL: $requestUrl")
        val request = Request.Builder().url(requestUrl).build()

        return withContext(Dispatchers.IO) {
            val response = client.newCall(request).execute()
            val responseBody = response.body?.string()

            if (response.isSuccessful && responseBody != null) {
                responseBody
            } else {
                throw Exception("Chat API call failed with response code: ${response.code}")
            }
        }
    }
}

// ----------------------------------------------------------------------------------
// 3. UI STATE & VIEWMODEL
// ----------------------------------------------------------------------------------
enum class AppScreen { List, Detail, Chat }

data class BeerUiState(
    // Beer List State
    val beers: List<Beer> = emptyList(),
    val currentPage: Int = 1,
    val isLoading: Boolean = true,
    val error: String? = null,
    val canLoadNextPage: Boolean = true,

    // Navigation State
    val selectedBeer: Beer? = null,
    val currentScreen: AppScreen = AppScreen.List,

    // Chat State
    val chatMessages: List<ChatMessage> = emptyList(),
    val isChatLoading: Boolean = false
)

class BeerViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(BeerUiState())
    val uiState: StateFlow<BeerUiState> = _uiState.asStateFlow()

    init {
        loadBeers()
        // Add an initial welcome message to the chat
        _uiState.update {
            it.copy(
                chatMessages = listOf(
                    ChatMessage(
                        text = "Hello! I'm BrewBot. Ask me anything about beer, recipes, or brewing!",
                        isFromUser = false
                    )
                )
            )
        }
    }

    private fun loadBeers(page: Int = 1) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }

            try {
                val newBeers = ApiClient.getBeers(page = page)
                _uiState.update {
                    it.copy(
                        beers = newBeers,
                        isLoading = false,
                        currentPage = page,
                        canLoadNextPage = newBeers.isNotEmpty()
                    )
                }
            } catch (e: UnresolvedAddressException) {
                _uiState.update { it.copy(isLoading = false, error = "Could not connect. Please check your internet connection.") }
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = "An unexpected error occurred. Please try again.") }
            }
        }
    }

    fun nextPage() {
        if (_uiState.value.canLoadNextPage && !_uiState.value.isLoading) {
            loadBeers(_uiState.value.currentPage + 1)
        }
    }

    fun previousPage() {
        if (_uiState.value.currentPage > 1 && !_uiState.value.isLoading) {
            loadBeers(_uiState.value.currentPage - 1)
        }
    }

    fun selectBeer(beer: Beer) {
        _uiState.update { it.copy(selectedBeer = beer, currentScreen = AppScreen.Detail) }
    }

    fun dismissBeer() {
        _uiState.update { it.copy(selectedBeer = null, currentScreen = AppScreen.List) }
    }

    fun showChat() {
        _uiState.update { it.copy(currentScreen = AppScreen.Chat) }
    }

    fun hideChat() {
        _uiState.update { it.copy(currentScreen = AppScreen.List) }
    }

    fun sendMessage(prompt: String) {
        if (prompt.isBlank()) return

        val userMessage = ChatMessage(text = prompt, isFromUser = true)
        _uiState.update {
            it.copy(
                chatMessages = it.chatMessages + userMessage,
                isChatLoading = true
            )
        }

        viewModelScope.launch {
            try {
                val response = ApiClient.getChatbotResponse(prompt)
                val botMessage = ChatMessage(text = response, isFromUser = false)
                _uiState.update {
                    it.copy(
                        chatMessages = it.chatMessages + botMessage,
                        isChatLoading = false
                    )
                }
            } catch (e: Exception) {
                Log.e("BeerViewModel", "Error fetching chat response", e)
                val errorMessage = ChatMessage(text = "Sorry, I couldn't get a response. Please check your connection and try again.", isFromUser = false)
                _uiState.update {
                    it.copy(
                        chatMessages = it.chatMessages + errorMessage,
                        isChatLoading = false
                    )
                }
            }
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return BeerViewModel() as T
            }
        }
    }
}

// ----------------------------------------------------------------------------------
// 4. MAIN ACTIVITY & THEME
// ----------------------------------------------------------------------------------

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PunkApiBeerBrowserTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    BeerApp()
                }
            }
        }
    }
}

@Composable
fun PunkApiBeerBrowserTheme(content: @Composable () -> Unit) {
    val lightColorScheme = lightColorScheme(
        primary = Color(0xFF006590),
        onPrimary = Color.White,
        secondary = Color(0xFF4A626F),
        tertiary = Color(0xFFE65100),
        background = Color(0xFFF4F8FA),
        surface = Color.White,
        onBackground = Color(0xFF191C1E),
        onSurface = Color(0xFF191C1E),
        error = Color(0xFFB00020)
    )

    MaterialTheme(
        colorScheme = lightColorScheme,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        content = content
    )
}

// ----------------------------------------------------------------------------------
// 5. COMPOSABLE UI SCREENS
// ----------------------------------------------------------------------------------

@Composable
fun BeerApp(viewModel: BeerViewModel = androidx.lifecycle.viewmodel.compose.viewModel(factory = BeerViewModel.Factory)) {
    val state by viewModel.uiState.collectAsState()

    AnimatedContent(
        targetState = state.currentScreen,
        transitionSpec = {
            if (targetState.ordinal > initialState.ordinal) {
                slideInHorizontally { width -> width } + fadeIn() togetherWith
                        slideOutHorizontally { width -> -width } + fadeOut()
            } else {
                slideInHorizontally { width -> -width } + fadeIn() togetherWith
                        slideOutHorizontally { width -> width } + fadeOut()
            }
        }, label = "navigation"
    ) { screen ->
        when (screen) {
            AppScreen.List -> BeerListScreen(
                state = state,
                onBeerClick = viewModel::selectBeer,
                onPrev = viewModel::previousPage,
                onNext = viewModel::nextPage,
                onChatClick = viewModel::showChat
            )
            AppScreen.Detail -> BeerDetailScreen(
                beer = state.selectedBeer!!, // Safe since we only navigate here when a beer is selected
                onBack = viewModel::dismissBeer
            )
            AppScreen.Chat -> ChatScreen(
                messages = state.chatMessages,
                isLoading = state.isChatLoading,
                onSendMessage = viewModel::sendMessage,
                onBack = viewModel::hideChat
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BeerListScreen(
    state: BeerUiState,
    onBeerClick: (Beer) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onChatClick: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Brewer's Compass") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.primary,
                )
            )
        },
        floatingActionButton = {
            if (state.error == null && !state.beers.isEmpty()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    FloatingActionButton(
                        onClick = onChatClick,
                        shape = CircleShape,
                        containerColor = MaterialTheme.colorScheme.secondary
                    ) {
                        Icon(Icons.Default.AccountCircle, contentDescription = "Open Chat", tint = Color.White)
                    }
                    PaginationFab(
                        currentPage = state.currentPage,
                        onPrev = onPrev,
                        onNext = onNext,
                        canLoadNext = state.canLoadNextPage,
                        canLoadPrev = state.currentPage > 1
                    )
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            when {
                state.isLoading && state.beers.isEmpty() -> LoadingIndicator()
                state.error != null -> ErrorMessage(message = state.error)
                else -> {
                    Box(Modifier.fillMaxSize()) {
                        BeerList(
                            beers = state.beers,
                            onBeerClick = onBeerClick
                        )
                        AnimatedVisibility(
                            visible = state.isLoading && !state.beers.isEmpty(),
                            enter = fadeIn(),
                            exit = fadeOut()
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator()
                                    Text("Loading next page...")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BeerDetailScreen(beer: Beer, onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(beer.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.primary
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp)
        ) {
            StaggeredAnimatedContent(delay = 0) {
                Text(
                    beer.tagline,
                    style = MaterialTheme.typography.titleMedium,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                )
            }
            StaggeredAnimatedContent(delay = 100) {
                Spacer(Modifier.height(20.dp))
                Text(beer.description, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground)
                Spacer(Modifier.height(24.dp))
            }
            StaggeredAnimatedContent(delay = 200) {
                StatsGrid(beer)
                Spacer(Modifier.height(24.dp))
            }
            StaggeredAnimatedContent(delay = 300) {
                DetailSection("Ingredients", MaterialTheme.colorScheme.primary) {
                    Text("Yeast: ${beer.ingredients.yeast}", style = MaterialTheme.typography.bodyMedium)
                    Text("Malt: ${beer.ingredients.malt.joinToString { it.name }}", style = MaterialTheme.typography.bodyMedium)
                    Text("Hops: ${beer.ingredients.hops.joinToString { it.name }}", style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(16.dp))
            }
            StaggeredAnimatedContent(delay = 400) {
                DetailSection("Food Pairing", MaterialTheme.colorScheme.secondary) {
                    beer.foodPairing.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                }
                Spacer(Modifier.height(16.dp))
            }
            StaggeredAnimatedContent(delay = 500) {
                DetailSection("Brewer's Tips", MaterialTheme.colorScheme.tertiary) {
                    Text("\"${beer.brewersTips}\"", fontStyle = FontStyle.Italic, style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BeerList(beers: List<Beer>, onBeerClick: (Beer) -> Unit) {
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items(beers, key = { it.id }) { beer ->
            BeerCard(
                beer = beer,
                onClick = { onBeerClick(beer) },
                //modifier = Modifier.animateItemPlacement(tween(durationMillis = 300, easing = FastOutSlowInEasing))
            )
        }
    }
}


@Composable
fun LoadingIndicator(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator(modifier = Modifier.size(52.dp), color = MaterialTheme.colorScheme.primary, strokeWidth = 4.dp)
        Spacer(Modifier.height(16.dp))
        Text("Tapping the kegs...", color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f), fontWeight = FontWeight.SemiBold)
    }
}


@Composable
fun ErrorMessage(message: String) {
    Text(message, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(16.dp))
}

// ----------------------------------------------------------------------------------
// 6. COMPOSABLE UI COMPONENTS (REVAMPED)
// ----------------------------------------------------------------------------------

@Composable
fun PaginationFab(currentPage: Int, onPrev: () -> Unit, onNext: () -> Unit, canLoadNext: Boolean, canLoadPrev: Boolean) {
    var isExpanded by remember { mutableStateOf(false) }
    val rotation by animateFloatAsState(if (isExpanded) 45f else 0f, label = "fab_rotation")
    val fabScale by animateFloatAsState(if (isExpanded) 1.1f else 1f, spring(stiffness = Spring.StiffnessMedium), )

    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AnimatedVisibility(
            visible = isExpanded,
            enter = fadeIn(tween(200)) + scaleIn(spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow), initialScale = 0.8f),
            exit = fadeOut(tween(200)) + scaleOut(tween(200))
        ) {
            Surface(shape = RoundedCornerShape(16.dp), shadowElevation = 4.dp, color = MaterialTheme.colorScheme.surface) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(onClick = onPrev, enabled = canLoadPrev) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Previous Page") }
                    Text("Page $currentPage", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    IconButton(onClick = onNext, enabled = canLoadNext) { Icon(Icons.AutoMirrored.Filled.ArrowForward, "Next Page") }
                }
            }
        }
        FloatingActionButton(onClick = { isExpanded = !isExpanded },
            containerColor = MaterialTheme.colorScheme.primary,
            shape = CircleShape, modifier = Modifier.scale(fabScale)) {
            Icon(Icons.Default.Search, "Toggle Pagination", modifier = Modifier.rotate(rotation))
        }
    }
}

@Composable
fun BeerCard(beer: Beer, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(if (isPressed) 0.97f else 1f, label = "press_scale")

    Card(
        modifier = modifier.fillMaxWidth().scale(scale).clickable(interactionSource, null, onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Row {
            Box(Modifier.width(5.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
            Column(Modifier.padding(16.dp).fillMaxSize()) {
                Text(beer.name, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(beer.tagline, color = MaterialTheme.colorScheme.secondary, fontSize = 12.sp, fontStyle = FontStyle.Italic, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Text(beer.description, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f), lineHeight = 18.sp, modifier = Modifier.weight(1f))
                    Column(horizontalAlignment = Alignment.End) {
                        InfoChip("ABV: ${beer.abv ?: "N/A"}%")
                        Spacer(Modifier.height(8.dp))
                        InfoChip("IBU: ${beer.ibu ?: "N/A"}")
                    }
                }
            }
        }
    }
}

@Composable
fun InfoChip(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.primary,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 6.dp)
    )
}

@Composable
fun StatsGrid(beer: Beer) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StatChip("ABV", "${beer.abv ?: "N/A"}%", Modifier.weight(1f))
        StatChip("IBU", "${beer.ibu ?: "N/A"}", Modifier.weight(1f))
        StatChip("EBC", "${beer.ebc ?: "N/A"}", Modifier.weight(1f))
        StatChip("First Brewed", beer.firstBrewed, Modifier.weight(1.2f), true)
    }
}

@Composable
fun StatChip(label: String, value: String, modifier: Modifier = Modifier, smallText: Boolean = false) {
    Column(
        modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.05f), RoundedCornerShape(12.dp)).padding(vertical = 12.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(4.dp))
        Text(value, fontSize = if (smallText) 13.sp else 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground, textAlign = TextAlign.Center)
    }
}

@Composable
fun DetailSection(title: String, titleColor: Color, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = titleColor, modifier = Modifier.padding(bottom = 8.dp))
        Divider(color = titleColor.copy(alpha = 0.5f), thickness = 1.dp, modifier = Modifier.fillMaxWidth(0.3f))
        Spacer(Modifier.height(12.dp))
        Column(content = content, modifier = Modifier.padding(start = 4.dp))
    }
}

@Composable
fun StaggeredAnimatedContent(delay: Int, content: @Composable () -> Unit) {
    var isVisible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(delay.toLong())
        isVisible = true
    }
    AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn(tween(400)) + slideInVertically(tween(400, easing = LinearOutSlowInEasing)) { 40 }
    ) {
        content()
    }
}

// ----------------------------------------------------------------------------------
// 7. CHAT SCREEN COMPOSABLES
// ----------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    messages: List<ChatMessage>,
    isLoading: Boolean,
    onSendMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    // Scroll to the bottom when a new message arrives
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("BrewBot Assistant") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.primary
                )
            )
        },
        bottomBar = {
            MessageInput(isLoading = isLoading, onSendMessage = onSendMessage)
        }
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 16.dp)
        ) {
            items(messages, key = { it.id }) { message ->
                ChatMessageBubble(message = message)
            }
            if (isLoading) {
                item {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }
        }
    }
}

@Composable
fun ChatMessageBubble(message: ChatMessage) {
    val alignment = if (message.isFromUser) Alignment.CenterEnd else Alignment.CenterStart
    val backgroundColor = if (message.isFromUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface
    val textColor = if (message.isFromUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val shape = if (message.isFromUser) {
        RoundedCornerShape(20.dp, 4.dp, 20.dp, 20.dp)
    } else {
        RoundedCornerShape(4.dp, 20.dp, 20.dp, 20.dp)
    }

    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = alignment) {
        Card(
            modifier = Modifier.widthIn(max = 300.dp),
            shape = shape,
            colors = CardDefaults.cardColors(containerColor = backgroundColor),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Text(
                text = message.text,
                color = textColor,
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageInput(isLoading: Boolean, onSendMessage: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val keyboardController = LocalSoftwareKeyboardController.current

    val onSend = {
        onSendMessage(text)
        text = ""
        keyboardController?.hide()
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shadowElevation = 8.dp
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .navigationBarsPadding(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Ask me anything...") },
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                shape = CircleShape,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                singleLine = true
            )
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = onSend as () -> Unit, enabled = text.isNotBlank() && !isLoading) {
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Send Message",
                    tint = if (text.isNotBlank() && !isLoading) MaterialTheme.colorScheme.primary else Color.Gray
                )
            }
        }
    }
}

