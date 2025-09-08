package com.example.brewerscompass

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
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

// ----------------------------------------------------------------------------------
// 2. NETWORKING CLIENT (using OkHttp)
// ----------------------------------------------------------------------------------

object ApiClient {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    private val client = OkHttpClient()

    private const val BASE_URL = "https://punkapi.online/v3/beers"

    suspend fun getBeers(page: Int, perPage: Int = 20): List<Beer> {
        val requestUrl = "$BASE_URL?page=$page&per_page=$perPage"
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
}

// ----------------------------------------------------------------------------------
// 3. UI STATE & VIEWMODEL
// ----------------------------------------------------------------------------------

data class BeerUiState(
    val beers: List<Beer> = emptyList(),
    val currentPage: Int = 1,
    val isLoading: Boolean = true,
    val error: String? = null,
    val selectedBeer: Beer? = null,
    val canLoadNextPage: Boolean = true,
    val backgroundBlur: Float = 0f // State for background blur
)

class BeerViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(BeerUiState())
    val uiState: StateFlow<BeerUiState> = _uiState.asStateFlow()

    init {
        loadBeers()
    }

    private fun loadBeers(page: Int = 1) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val newBeers = ApiClient.getBeers(page = page)
                Log.d("BeerViewModel", "Successfully loaded ${newBeers.size} beers for page $page.")
                _uiState.update {
                    it.copy(
                        // Replace the list with new beers for the current page
                        beers = newBeers,
                        isLoading = false,
                        currentPage = page,
                        canLoadNextPage = newBeers.isNotEmpty()
                    )
                }
            } catch (e: UnresolvedAddressException) {
                Log.e("BeerViewModel", "DNS resolution failed. Check internet connection.", e)
                _uiState.update { it.copy(isLoading = false, error = "Could not connect. Please check your internet connection.") }
            } catch (e: Exception) {
                Log.e("BeerViewModel", "An unexpected error occurred while fetching beers", e)
                _uiState.update { it.copy(isLoading = false, error = "An unexpected error occurred. Please try again.") }
            }
        }
    }

    fun nextPage() {
        if (_uiState.value.canLoadNextPage && !_uiState.value.isLoading) {
            val next = _uiState.value.currentPage + 1
            loadBeers(next)
        }
    }

    fun previousPage() {
        if (_uiState.value.currentPage > 1 && !_uiState.value.isLoading) {
            val prev = (_uiState.value.currentPage - 1)
            loadBeers(prev)
        }
    }

    fun selectBeer(beer: Beer) {
        _uiState.update { it.copy(selectedBeer = beer, backgroundBlur = 12f) }
    }

    fun dismissBeer() {
        _uiState.update { it.copy(selectedBeer = null, backgroundBlur = 0f) }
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
    // REVAMPED: Modern, vibrant color scheme
    val darkColorScheme = darkColorScheme(
        primary = Color(0xFF6A82FB), // Vibrant Blue/Purple
        onPrimary = Color.White,
        secondary = Color(0xFF03DAC6), // Bright Teal
        background = Color(0xFF121212), // True dark background
        surface = Color(0xFF1E1E1E), // Slightly lighter surface for cards
        onBackground = Color(0xFFE0E0E0), // Light gray for text
        onSurface = Color(0xFFE0E0E0),
        error = Color(0xFFCF6679)
    )

    MaterialTheme(
        colorScheme = darkColorScheme,
        content = content
    )
}

// ----------------------------------------------------------------------------------
// 5. COMPOSABLE UI SCREENS
// ----------------------------------------------------------------------------------

@Composable
fun BeerApp(viewModel: BeerViewModel = androidx.lifecycle.viewmodel.compose.viewModel(factory = BeerViewModel.Factory)) {
    val state by viewModel.uiState.collectAsState()
    val animatedBlur by animateFloatAsState(targetValue = state.backgroundBlur, animationSpec = tween(500), label = "blurAnimation")

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF1E1E1E), Color(0xFF121212))
                )
            )
    ) {
        // Main content that will be blurred
        Column(
            modifier = Modifier
                .fillMaxSize()
                .blur(radius = animatedBlur.dp)
        ) {
            Scaffold(
                topBar = { AppHeader() },
                bottomBar = {
                    AnimatedVisibility(
                        visible = state.error == null && !state.isLoading,
                        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
                    ) {
                        PaginationControls(
                            currentPage = state.currentPage,
                            onPrev = viewModel::previousPage,
                            onNext = viewModel::nextPage,
                            canLoadNext = state.canLoadNextPage
                        )
                    }
                },
                containerColor = Color.Transparent
            ) { padding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        state.isLoading -> LoadingIndicator()
                        state.error != null -> ErrorMessage(message = state.error!!)
                        else -> BeerGrid(
                            beers = state.beers,
                            onBeerClick = { viewModel.selectBeer(it) }
                        )
                    }
                }
            }
        }

        // Dialog is outside the blurred content
        AnimatedVisibility(
            visible = state.selectedBeer != null,
            enter = fadeIn(animationSpec = tween(400)),
            exit = fadeOut(animationSpec = tween(400))
        ) {
            state.selectedBeer?.let {
                BeerDetailDialog(beer = it, onDismiss = viewModel::dismissBeer)
            }
        }
    }
}


@Composable
fun AppHeader() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 48.dp, bottom = 24.dp, start = 20.dp, end = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "Brewer's Compass",
            style = MaterialTheme.typography.headlineLarge,
            color = Color.White
        )
        Text(
            "Crafted Recipes for the Modern Brewer",
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
fun BeerGrid(beers: List<Beer>, onBeerClick: (Beer) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(170.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        items(beers, key = { it.id }) { beer ->
            BeerCard(beer = beer, onClick = { onBeerClick(beer) })
        }
    }
}


@Composable
fun LoadingIndicator(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(52.dp),
            color = MaterialTheme.colorScheme.primary,
            strokeWidth = 4.dp
        )
        Spacer(Modifier.height(16.dp))
        Text(
            "Tapping the kegs...",
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
            fontWeight = FontWeight.SemiBold
        )
    }
}


@Composable
fun ErrorMessage(message: String) {
    Text(
        text = message,
        color = MaterialTheme.colorScheme.error,
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(16.dp)
    )
}

// ----------------------------------------------------------------------------------
// 6. COMPOSABLE UI COMPONENTS (REVAMPED)
// ----------------------------------------------------------------------------------

@Composable
fun PaginationControls(currentPage: Int, onPrev: () -> Unit, onNext: () -> Unit, canLoadNext: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 20.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        PaginationButton(onClick = onPrev, enabled = currentPage > 1, text = "Previous")
        Text(
            text = "Page $currentPage",
            modifier = Modifier.padding(horizontal = 24.dp),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
        PaginationButton(onClick = onNext, enabled = canLoadNext, text = "Next")
    }
}

@Composable
fun PaginationButton(onClick: () -> Unit, enabled: Boolean, text: String) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color.White),
        contentPadding = PaddingValues(),
        modifier = Modifier
            .alpha(if (enabled) 1f else 0.5f)
    ) {
        Box(
            modifier = Modifier
                .background(
                    color = if (enabled) MaterialTheme.colorScheme.primary else Color.DarkGray,
                    shape = RoundedCornerShape(50)
                )
                .padding(horizontal = 24.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(text = text, color = if (enabled) MaterialTheme.colorScheme.onPrimary else Color.LightGray, fontWeight = FontWeight.Bold)
        }
    }
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
fun BeerCard(beer: Beer, onClick: () -> Unit) {
    val cardShape = RoundedCornerShape(16.dp)
    var isVisible by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        isVisible = true
    }

    AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn(animationSpec = tween(durationMillis = 500)) + scaleIn(
            initialScale = 0.8f,
            animationSpec = tween(500)
        )
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
                .clickable(onClick = onClick),
            shape = cardShape,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF2A2A2A),
                                MaterialTheme.colorScheme.surface
                            )
                        )
                    )
                    .padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = beer.name,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = beer.tagline,
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 13.sp,
                        fontStyle = FontStyle.Italic,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = beer.description,
                        fontSize = 14.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                        lineHeight = 20.sp
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    InfoChip("ABV: ${beer.abv ?: "N/A"}%")
                    InfoChip("IBU: ${beer.ibu ?: "N/A"}")
                }
            }
        }
    }
}

@Composable
fun InfoChip(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .background(
                color = Color.Black.copy(alpha = 0.3f),
                shape = RoundedCornerShape(8.dp)
            )
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}

@Composable
fun BeerDetailDialog(beer: Beer, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.Center
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth(0.9f)
                    .fillMaxHeight(0.85f)
                    .clickable(enabled = false, onClick = {}),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF181818))
            ) {
                Column {
                    // Header with Close Button
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
                            )
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(beer.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterEnd)) {
                            Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                        }
                    }

                    Column(modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 16.dp)
                        .padding(bottom = 24.dp)) {
                        Text(beer.tagline, style = MaterialTheme.typography.titleMedium, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(20.dp))
                        Text(beer.description, style = MaterialTheme.typography.bodyLarge, color = Color.LightGray)
                        Spacer(Modifier.height(24.dp))
                        StatsGrid(beer)
                        Spacer(Modifier.height(24.dp))
                        DetailSection("Ingredients", MaterialTheme.colorScheme.primary) {
                            Text("Yeast: ${beer.ingredients.yeast}", style = MaterialTheme.typography.bodyMedium)
                            Text("Malt: ${beer.ingredients.malt.joinToString { it.name }}", style = MaterialTheme.typography.bodyMedium)
                            Text("Hops: ${beer.ingredients.hops.joinToString { it.name }}", style = MaterialTheme.typography.bodyMedium)
                        }
                        Spacer(Modifier.height(16.dp))
                        DetailSection("Food Pairing", MaterialTheme.colorScheme.secondary) {
                            beer.foodPairing.forEach {
                                Text("• $it", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        DetailSection("Brewer's Tips", Color(0xFFFBBF24)) { // Amber color for tips
                            Text("\"${beer.brewersTips}\"", fontStyle = FontStyle.Italic, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}


@Composable
fun StatsGrid(beer: Beer) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StatChip(label = "ABV", value = "${beer.abv ?: "N/A"}%", modifier = Modifier.weight(1f))
        StatChip(label = "IBU", value = "${beer.ibu ?: "N/A"}", modifier = Modifier.weight(1f))
        StatChip(label = "EBC", value = "${beer.ebc ?: "N/A"}", modifier = Modifier.weight(1f))
        StatChip(label = "First Brewed", value = beer.firstBrewed, modifier = Modifier.weight(1.2f), smallText = true)
    }
}

@Composable
fun StatChip(label: String, value: String, modifier: Modifier = Modifier, smallText: Boolean = false) {
    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .padding(vertical = 12.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(4.dp))
        Text(value, fontSize = if (smallText) 14.sp else 18.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center)
    }
}

@Composable
fun DetailSection(title: String, titleColor: Color, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = titleColor,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        Divider(
            color = titleColor,
            thickness = 1.dp,
            modifier = Modifier
                .fillMaxWidth(0.4f)
                .alpha(0.6f)
        )
        Spacer(Modifier.height(12.dp))
        Column(content = content, modifier = Modifier.padding(start = 4.dp))
    }
}

