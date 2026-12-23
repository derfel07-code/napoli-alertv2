package com.kurdt89.napoli.alert

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().userAgentValue = packageName
        NotificationHelper.createChannels(this)

        val workRequest = PeriodicWorkRequestBuilder<AlertsWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "nta_alerts_check",
            ExistingPeriodicWorkPolicy.KEEP,
            workRequest
        )

        setContent {
            MaterialTheme {
                NapoliAlertApp()
            }
        }
    }
}

private const val BUSONE_CLIENT = "Napoli Trasporti Alert; personal-android-app"
private const val PREFS_SETTINGS = "nta_settings_prefs"
private const val KEY_GPS_ENABLED = "gps_enabled"
private const val KEY_REFRESH_SECONDS = "refresh_seconds"

private enum class StationKind {
    METRO_L1,
    METRO_L2,
    METRO_L6,
    FUNICULAR
}

private data class FixedStation(
    val name: String,
    val info: String,
    val lat: Double,
    val lon: Double,
    val kind: StationKind
)

private val NAPLES_STATIONS = listOf(
    // Metro Linea 1 (principali)
    FixedStation("Metro Garibaldi", "Linea 1 · orari live non disponibili via API", 40.8528, 14.2722, StationKind.METRO_L1),
    FixedStation("Metro Duomo", "Linea 1 · orari live non disponibili via API", 40.8469, 14.2602, StationKind.METRO_L1),
    FixedStation("Metro Università", "Linea 1 · orari live non disponibili via API", 40.8439, 14.2547, StationKind.METRO_L1),
    FixedStation("Metro Municipio", "Linea 1 / 6 · orari live non disponibili via API", 40.8404, 14.2520, StationKind.METRO_L1),
    FixedStation("Metro Toledo", "Linea 1 · orari live non disponibili via API", 40.8415, 14.2491, StationKind.METRO_L1),
    FixedStation("Metro Dante", "Linea 1 · orari live non disponibili via API", 40.8489, 14.2504, StationKind.METRO_L1),
    FixedStation("Metro Museo", "Linea 1 · orari live non disponibili via API", 40.8535, 14.2512, StationKind.METRO_L1),
    FixedStation("Metro Materdei", "Linea 1 · orari live non disponibili via API", 40.8594, 14.2463, StationKind.METRO_L1),
    FixedStation("Metro Vanvitelli", "Linea 1 · orari live non disponibili via API", 40.8442, 14.2314, StationKind.METRO_L1),
    FixedStation("Metro Medaglie d'Oro", "Linea 1 · orari live non disponibili via API", 40.8473, 14.2281, StationKind.METRO_L1),
    // Metro Linea 2 (Trenitalia)
    FixedStation("Pozzuoli Solfatara", "Linea 2 · orari live non disponibili via API", 40.8318, 14.1243, StationKind.METRO_L2),
    FixedStation("Bagnoli - Agnano Terme", "Linea 2 · orari live non disponibili via API", 40.8169, 14.1656, StationKind.METRO_L2),
    FixedStation("Cavalleggeri Aosta", "Linea 2 · orari live non disponibili via API", 40.8185, 14.1818, StationKind.METRO_L2),
    FixedStation("Napoli Campi Flegrei", "Linea 2 · orari live non disponibili via API", 40.8256, 14.1912, StationKind.METRO_L2),
    FixedStation("Napoli Piazza Leopardi", "Linea 2 · orari live non disponibili via API", 40.8253, 14.2051, StationKind.METRO_L2),
    FixedStation("Napoli Mergellina (L2)", "Linea 2 · orari live non disponibili via API", 40.8294, 14.2179, StationKind.METRO_L2),
    FixedStation("Napoli Piazza Amedeo", "Linea 2 · orari live non disponibili via API", 40.8364, 14.2323, StationKind.METRO_L2),
    FixedStation("Napoli Montesanto (L2)", "Linea 2 · orari live non disponibili via API", 40.8473, 14.2448, StationKind.METRO_L2),
    FixedStation("Napoli Piazza Cavour", "Linea 2 · orari live non disponibili via API", 40.8551, 14.2546, StationKind.METRO_L2),
    FixedStation("Napoli Piazza Garibaldi (L2)", "Linea 2 · orari live non disponibili via API", 40.8529, 14.2720, StationKind.METRO_L2),
    FixedStation("Napoli Gianturco", "Linea 2 · orari live non disponibili via API", 40.8562, 14.2932, StationKind.METRO_L2),
    FixedStation("Napoli San Giovanni - Barra", "Linea 2 · orari live non disponibili via API", 40.8336, 14.3168, StationKind.METRO_L2),
    // Metro Linea 6
    FixedStation("Metro Chiaia", "Linea 6 · orari live non disponibili via API", 40.8358, 14.2454, StationKind.METRO_L6),
    FixedStation("Metro Mergellina (L6)", "Linea 6 · orari live non disponibili via API", 40.8294, 14.2189, StationKind.METRO_L6),
    FixedStation("Metro Mostra", "Linea 6 · orari live non disponibili via API", 40.8256, 14.1872, StationKind.METRO_L6),
    // Funicolari
    FixedStation("Funicolare Centrale", "Augusteo / Vanvitelli · orari live non disponibili", 40.8384, 14.2484, StationKind.FUNICULAR),
    FixedStation("Funicolare Chiaia", "Parco Margherita / Cimarosa · orari live non disponibili", 40.8371, 14.2367, StationKind.FUNICULAR),
    FixedStation("Funicolare Montesanto", "Montesanto / Morghen · orari live non disponibili", 40.8469, 14.2448, StationKind.FUNICULAR),
    FixedStation("Funicolare Mergellina", "Mergellina / Manzoni · orari live non disponibili", 40.8277, 14.2179, StationKind.FUNICULAR)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NapoliAlertApp() {
    val context = LocalContext.current
    val storage = remember { FavoritesStorage(context) }
    val settingsPrefs = remember { context.getSharedPreferences(PREFS_SETTINGS, Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    // Tab: 0 = Mappa, 1 = Avvisi, 2 = Preferiti, 3 = Impostazioni
    var tab by remember { mutableIntStateOf(0) }
    var favorites by remember { mutableStateOf(storage.getFavorites()) }
    var globalNotify by remember { mutableStateOf(storage.isGlobalNotificationsEnabled()) }
    var notifyAllStrikes by remember { mutableStateOf(storage.isNotifyAllStrikes()) }
    var newBusLine by remember { mutableStateOf("") }

    var gpsEnabled by remember { mutableStateOf(settingsPrefs.getBoolean(KEY_GPS_ENABLED, true)) }
    var refreshSeconds by remember { mutableIntStateOf(settingsPrefs.getInt(KEY_REFRESH_SECONDS, 30)) }
    var refreshMenuExpanded by remember { mutableStateOf(false) }

    var buses by remember { mutableStateOf<List<LiveBus>>(emptyList()) }
    var routesMap by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var onlyFavoritesBus by remember { mutableStateOf(false) }

    var alerts by remember { mutableStateOf<List<TransportAlert>>(emptyList()) }
    var alertsStatus by remember { mutableStateOf("Tocca Aggiorna per controllare") }

    var userLocation by remember { mutableStateOf<GeoPoint?>(null) }
    var hasLocationPerm by remember { mutableStateOf(false) }

    val blueDotIcon = remember { createBlueDotDrawable(context) }
    val metroL1Icon = remember { createStationDrawable(context, "M1", Color.rgb(211, 47, 47)) }
    val metroL2Icon = remember { createStationDrawable(context, "M2", Color.rgb(25, 118, 210)) }
    val metroL6Icon = remember { createStationDrawable(context, "M6", Color.rgb(0, 121, 107)) }
    val funicularIcon = remember { createStationDrawable(context, "F", Color.rgb(245, 124, 0)) }

    val permsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val locGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        hasLocationPerm = locGranted
        if (locGranted && gpsEnabled) {
            userLocation = getLastKnownGeoPoint(context)
        }
    }

    suspend fun reloadBusesSuspend() {
        if (routesMap.isEmpty()) {
            routesMap = fetchGtfsRouteNames()
        }
        buses = fetchLiveBuses(routesMap)
        if (gpsEnabled && hasLocationPerm) {
            userLocation = getLastKnownGeoPoint(context)
        } else if (!gpsEnabled) {
            userLocation = null
        }
    }

    LaunchedEffect(Unit) {
        val needed = mutableListOf<String>()
        val fineOk = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarseOk = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        hasLocationPerm = fineOk || coarseOk
        if (!hasLocationPerm && gpsEnabled) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
            needed.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        } else if (hasLocationPerm && gpsEnabled) {
            userLocation = getLastKnownGeoPoint(context)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isNotEmpty()) permsLauncher.launch(needed.toTypedArray())
    }

    // Refresh automatico della mappa in base al timing selezionato nelle Impostazioni (15s, 30s, 45s, 60s)
    LaunchedEffect(refreshSeconds, gpsEnabled, hasLocationPerm) {
        while (true) {
            reloadBusesSuspend()
            delay(refreshSeconds * 1000L)
        }
    }

    val favBusNames = remember(favorites) {
        favorites
            .filter { it.type == LineType.BUS }
            .map { it.label.trim().uppercase() }
            .toSet()
    }

    val shownBuses = remember(buses, onlyFavoritesBus, favBusNames) {
        if (onlyFavoritesBus && favBusNames.isNotEmpty()) {
            buses.filter { b ->
                val name = b.routeName.trim().uppercase()
                val id = b.routeId.trim().uppercase()
                favBusNames.contains(name) || favBusNames.contains(id)
            }
        } else {
            buses
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Napoli Trasporti Alert") })
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Text("M") }, label = { Text("Mappa") })
                NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Text("!") }, label = { Text("Avvisi") })
                NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Text("★") }, label = { Text("Preferiti") })
                NavigationBarItem(selected = tab == 3, onClick = { tab = 3 }, icon = { Text("⚙") }, label = { Text("Impostazioni") })
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (tab) {
                0 -> {
                    val center = userLocation ?: GeoPoint(40.8518, 14.2681)
                    Surface(
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${shownBuses.size} pullman mostrati (su ${buses.size}) · refresh ${refreshSeconds}s",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Solo preferiti", style = MaterialTheme.typography.bodySmall)
                                Switch(checked = onlyFavoritesBus, onCheckedChange = { onlyFavoritesBus = it })
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clipToBounds()
                    ) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                MapView(ctx).apply {
                                    setTileSource(TileSourceFactory.MAPNIK)
                                    setMultiTouchControls(true)
                                    controller.setZoom(13.5)
                                    controller.setCenter(center)
                                }
                            },
                            update = { mapView ->
                                mapView.overlays.clear()

                                // Fermate Metro L1, L2, L6 e Funicolari
                                NAPLES_STATIONS.forEach { st ->
                                    val stMarker = Marker(mapView).apply {
                                        position = GeoPoint(st.lat, st.lon)
                                        title = st.name
                                        snippet = st.info
                                        icon = when (st.kind) {
                                            StationKind.METRO_L1 -> metroL1Icon
                                            StationKind.METRO_L2 -> metroL2Icon
                                            StationKind.METRO_L6 -> metroL6Icon
                                            StationKind.FUNICULAR -> funicularIcon
                                        }
                                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                                    }
                                    mapView.overlays.add(stMarker)
                                }

                                // Puntino blu posizione utente (solo se GPS attivo nelle impostazioni)
                                if (gpsEnabled) {
                                    userLocation?.let { loc ->
                                        val me = Marker(mapView).apply {
                                            position = loc
                                            title = "La tua posizione"
                                            icon = blueDotIcon
                                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                                        }
                                        mapView.overlays.add(me)
                                    }
                                }

                                // Pullman con freccia direzionale e senza matricola
                                shownBuses.forEach { bus ->
                                    val busLabel = bus.routeName.ifBlank { bus.routeId.ifBlank { "?" } }
                                    val marker = Marker(mapView).apply {
                                        position = GeoPoint(bus.lat, bus.lon)
                                        title = "Linea $busLabel"
                                        snippet = "Aggiornato ${bus.ageSeconds}s fa"
                                        icon = createBusArrowDrawable(context)
                                        rotation = bus.bearing
                                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                                    }
                                    mapView.overlays.add(marker)
                                }
                                mapView.invalidate()
                            }
                        )
                    }
                }

                1 -> {
                    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(alertsStatus, style = MaterialTheme.typography.bodySmall)
                            Button(onClick = {
                                scope.launch {
                                    alertsStatus = "Controllo avvisi…"
                                    alerts = withContext(Dispatchers.IO) { AlertsWorker.fetchAllAlerts() }
                                    alertsStatus = "${alerts.size} avvisi trovati"
                                }
                            }) { Text("Aggiorna") }
                        }
                        Spacer(Modifier.height(10.dp))
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(alerts, key = { it.id }) { alert ->
                                val cleanUrl = alert.sourceUrl.trim()
                                val hasUrl = cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")
                                val cleanMessage = stripUrlsAndHtml(alert.message)
                                val displayDate = alert.publishedAt.ifBlank { extractDateFromText(alert.message) }

                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Text(
                                            text = alert.title,
                                            fontWeight = FontWeight.Bold,
                                            color = if (hasUrl) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                            textDecoration = if (hasUrl) TextDecoration.Underline else TextDecoration.None,
                                            modifier = if (hasUrl) {
                                                Modifier.clickable {
                                                    try {
                                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(cleanUrl))
                                                        context.startActivity(intent)
                                                    } catch (_: Exception) { }
                                                }
                                            } else {
                                                Modifier
                                            }
                                        )
                                        if (displayDate.isNotBlank()) {
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                text = "Pubblicato: $displayDate",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (cleanMessage.isNotBlank()) {
                                            Spacer(Modifier.height(6.dp))
                                            Text(cleanMessage, style = MaterialTheme.typography.bodySmall)
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Text(alert.source, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }

                2 -> {
                    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = newBusLine,
                                onValueChange = { newBusLine = it },
                                label = { Text("Aggiungi linea bus (es. C16)") },
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            Spacer(Modifier.width(8.dp))
                            Button(onClick = {
                                val clean = newBusLine.trim().uppercase()
                                if (clean.isNotEmpty() && favorites.none { it.label.equals(clean, true) }) {
                                    val updated = favorites + FavoriteLine("bus-$clean", clean, LineType.BUS, true)
                                    favorites = updated
                                    storage.saveFavorites(updated)
                                    newBusLine = ""
                                }
                            }) { Text("Aggiungi") }
                        }
                        Spacer(Modifier.height(12.dp))
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(favorites, key = { it.id }) { fav ->
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text(fav.label, fontWeight = FontWeight.Bold)
                                            Text(fav.type.label, style = MaterialTheme.typography.bodySmall)
                                        }
                                        Switch(
                                            checked = fav.notifyEnabled,
                                            onCheckedChange = { enabled ->
                                                val updated = favorites.map {
                                                    if (it.id == fav.id) it.copy(notifyEnabled = enabled) else it
                                                }
                                                favorites = updated
                                                storage.saveFavorites(updated)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                3 -> {
                    val refreshOptions = listOf(15, 30, 45, 60)
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Mappa e GPS",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Attiva GPS sulla mappa")
                            Switch(
                                checked = gpsEnabled,
                                onCheckedChange = { enabled ->
                                    gpsEnabled = enabled
                                    settingsPrefs.edit().putBoolean(KEY_GPS_ENABLED, enabled).apply()
                                    if (enabled) {
                                        if (hasLocationPerm) {
                                            userLocation = getLastKnownGeoPoint(context)
                                        } else {
                                            permsLauncher.launch(
                                                arrayOf(
                                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                                )
                                            )
                                        }
                                    } else {
                                        userLocation = null
                                    }
                                }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Aggiornamento mappa")
                            Box {
                                OutlinedButton(onClick = { refreshMenuExpanded = true }) {
                                    Text("${refreshSeconds} secondi")
                                }
                                DropdownMenu(
                                    expanded = refreshMenuExpanded,
                                    onDismissRequest = { refreshMenuExpanded = false }
                                ) {
                                    refreshOptions.forEach { sec ->
                                        DropdownMenuItem(
                                            text = { Text("$sec secondi") },
                                            onClick = {
                                                refreshSeconds = sec
                                                settingsPrefs.edit().putInt(KEY_REFRESH_SECONDS, sec).apply()
                                                refreshMenuExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        Divider()

                        Text(
                            text = "Notifiche",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Notifiche globali")
                            Switch(checked = globalNotify, onCheckedChange = {
                                globalNotify = it
                                storage.setGlobalNotificationsEnabled(it)
                            })
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Avvisa su tutti gli scioperi ANM/TPL")
                            Switch(checked = notifyAllStrikes, onCheckedChange = {
                                notifyAllStrikes = it
                                storage.setNotifyAllStrikes(it)
                            })
                        }
                    }
                }
            }
        }
    }
}

private fun stripUrlsAndHtml(text: String): String {
    return text
        .replace(Regex("(?i)<a\\b[^>]*>(.*?)</a>"), "$1")
        .replace(Regex("(?i)href\\s*=\\s*[\"'][^\"']*[\"']"), "")
        .replace(Regex("<[^>]+>"), " ")
        .replace(Regex("https?://\\S+"), "")
        .replace(Regex("\\s+"), " ")
        .trim()
}

private fun extractDateFromText(text: String): String {
    val dateRegex = Regex("\\b\\d{1,2}[/-]\\d{1,2}[/-]\\d{2,4}\\b")
    return dateRegex.find(text)?.value.orEmpty()
}

private fun createBlueDotDrawable(context: Context): Drawable {
    val size = 56
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val cx = size / 2f
    val cy = size / 2f

    paint.color = Color.argb(60, 26, 115, 232)
    canvas.drawCircle(cx, cy, size * 0.45f, paint)

    paint.color = Color.WHITE
    canvas.drawCircle(cx, cy, size * 0.24f, paint)

    paint.color = Color.rgb(26, 115, 232)
    canvas.drawCircle(cx, cy, size * 0.18f, paint)

    return BitmapDrawable(context.resources, bmp)
}

private fun createBusArrowDrawable(context: Context): Drawable {
    val size = 40
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val cx = size / 2f
    val cy = size / 2f

    paint.color = Color.rgb(21, 101, 192)
    canvas.drawCircle(cx, cy, size * 0.42f, paint)

    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 3f
    paint.color = Color.WHITE
    canvas.drawCircle(cx, cy, size * 0.42f, paint)

    paint.style = Paint.Style.FILL
    paint.color = Color.WHITE
    val path = Path().apply {
        moveTo(cx, cy - 11f)
        lineTo(cx + 8f, cy + 8f)
        lineTo(cx, cy + 3f)
        lineTo(cx - 8f, cy + 8f)
        close()
    }
    canvas.drawPath(path, paint)

    return BitmapDrawable(context.resources, bmp)
}

private fun createStationDrawable(context: Context, label: String, bgColor: Int): Drawable {
    val size = 44
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val cx = size / 2f
    val cy = size / 2f

    paint.color = bgColor
    canvas.drawCircle(cx, cy, size * 0.44f, paint)

    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 3f
    paint.color = Color.WHITE
    canvas.drawCircle(cx, cy, size * 0.44f, paint)

    paint.style = Paint.Style.FILL
    paint.color = Color.WHITE
    paint.textSize = if (label.length > 1) 17f else 22f
    paint.textAlign = Paint.Align.CENTER
    paint.isFakeBoldText = true
    val yOffset = (paint.descent() + paint.ascent()) / 2f
    canvas.drawText(label, cx, cy - yOffset, paint)

    return BitmapDrawable(context.resources, bmp)
}

@SuppressLint("MissingPermission")
private fun getLastKnownGeoPoint(context: Context): GeoPoint? {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
    var best: Location? = null
    for (p in providers) {
        try {
            val l = lm.getLastKnownLocation(p) ?: continue
            if (best == null || l.accuracy < best.accuracy) best = l
        } catch (_: SecurityException) { }
    }
    return best?.let { GeoPoint(it.latitude, it.longitude) }
}

private suspend fun fetchGtfsRouteNames(): Map<String, String> = withContext(Dispatchers.IO) {
    val map = mutableMapOf<String, String>()
    try {
        val url = URL("https://proxy.busone.app/anm/gtfs.zip")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 15000
            setRequestProperty("X-BusOne-Client", BUSONE_CLIENT)
            setRequestProperty("X-BusOne-Use", "personal")
        }
        ZipInputStream(conn.inputStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name.endsWith("routes.txt")) {
                    val reader = BufferedReader(InputStreamReader(zis))
                    val header = reader.readLine()?.split(",")?.map { it.trim().removePrefix("\uFEFF") } ?: break
                    val idIdx = header.indexOf("route_id")
                    val shortIdx = header.indexOf("route_short_name")
                    val longIdx = header.indexOf("route_long_name")
                    reader.forEachLine { line ->
                        val cols = line.split(",")
                        val id = cols.getOrNull(idIdx)?.trim()?.trim('"').orEmpty()
                        val shortName = cols.getOrNull(shortIdx)?.trim()?.trim('"').orEmpty()
                        val longName = cols.getOrNull(longIdx)?.trim()?.trim('"').orEmpty()
                        val best = shortName.ifBlank { longName }
                        if (id.isNotBlank() && best.isNotBlank()) {
                            map[id] = best
                        }
                    }
                    break
                }
                entry = zis.nextEntry
            }
        }
        conn.disconnect()
    } catch (_: Exception) { }
    map
}

private suspend fun fetchLiveBuses(routesMap: Map<String, String>): List<LiveBus> = withContext(Dispatchers.IO) {
    try {
        val url = URL("https://proxy.busone.app/anm/gtfs-rt/vehicle-positions.json")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("X-BusOne-Client", BUSONE_CLIENT)
            setRequestProperty("X-BusOne-Use", "personal")
        }
        val text = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()

        val root = JSONObject(text)
        val entities = root.optJSONArray("entity") ?: return@withContext emptyList()
        val nowSec = System.currentTimeMillis() / 1000L

        buildList {
            for (i in 0 until entities.length()) {
                val e = entities.getJSONObject(i)
                val v = e.optJSONObject("vehicle") ?: continue
                val pos = v.optJSONObject("position") ?: continue
                val trip = v.optJSONObject("trip")
                val vehicleMeta = v.optJSONObject("vehicle")

                val vehicleId = vehicleMeta?.optString("id").orEmpty().ifBlank { e.optString("id") }
                val routeId = trip?.optString("routeId").orEmpty()
                    .ifBlank { trip?.optString("route_id").orEmpty() }
                val routeName = routesMap[routeId] ?: routeId
                val bearing = pos.optDouble("bearing", 0.0).toFloat()
                val ts = v.optLong("timestamp", e.optLong("timestamp", 0L))
                val age = if (ts > 0) (nowSec - ts).coerceAtLeast(0) else 9999L
                if (age <= 180) {
                    add(
                        LiveBus(
                            vehicleId = vehicleId,
                            routeId = routeId,
                            routeName = routeName,
                            lat = pos.optDouble("latitude"),
                            lon = pos.optDouble("longitude"),
                            bearing = bearing,
                            ageSeconds = age
                        )
                    )
                }
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}
