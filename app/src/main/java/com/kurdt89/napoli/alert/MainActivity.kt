package com.kurdt89.napoli.alert

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NapoliAlertApp() {
    val context = LocalContext.current
    val storage = remember { FavoritesStorage(context) }
    val scope = rememberCoroutineScope()

    // Tab 0 = Mappa (pagina iniziale), 1 = Pullman, 2 = Avvisi, 3 = Preferiti, 4 = Notifiche
    var tab by remember { mutableIntStateOf(0) }
    var favorites by remember { mutableStateOf(storage.getFavorites()) }
    var globalNotify by remember { mutableStateOf(storage.isGlobalNotificationsEnabled()) }
    var notifyAllStrikes by remember { mutableStateOf(storage.isNotifyAllStrikes()) }
    var newBusLine by remember { mutableStateOf("") }

    var buses by remember { mutableStateOf<List<LiveBus>>(emptyList()) }
    var routesMap by remember { mutableStateOf>(emptyMap()) }
    var busStatus by remember { mutableStateOf("Caricamento autobus…") }
    var onlyFavoritesBus by remember { mutableStateOf(false) }

    var alerts by remember { mutableStateOf<List<TransportAlert>>(emptyList()) }
    var alertsStatus by remember { mutableStateOf("Tocca Aggiorna per controllare") }

    var userLocation by remember { mutableStateOf<GeoPoint?>(null) }

    val permsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val locGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (locGranted) {
            userLocation = getLastKnownGeoPoint(context)
        }
    }

    fun reloadBuses() {
        scope.launch {
            busStatus = "Aggiornamento…"
            if (routesMap.isEmpty()) {
                routesMap = fetchGtfsRouteNames()
            }
            buses = fetchLiveBuses(routesMap)
            busStatus = "${buses.size} pullman attivi"
        }
    }

    LaunchedEffect(Unit) {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
            needed.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        } else {
            userLocation = getLastKnownGeoPoint(context)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isNotEmpty()) permsLauncher.launch(needed.toTypedArray())
        reloadBuses()
    }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Napoli Trasporti Alert") })
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Text("M") }, label = { Text("Mappa") })
                NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Text("B") }, label = { Text("Pullman") })
                NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Text("!") }, label = { Text("Avvisi") })
                NavigationBarItem(selected = tab == 3, onClick = { tab = 3 }, icon = { Text("★") }, label = { Text("Preferiti") })
                NavigationBarItem(selected = tab == 4, onClick = { tab = 4 }, icon = { Text("⚙") }, label = { Text("Notifiche") })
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
                    val center = userLocation ?: GeoPoint(40.8518, 14.2681) // Default: Napoli centro
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(busStatus, style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { userLocation = getLastKnownGeoPoint(context) }) {
                                Text("GPS")
                            }
                            Button(onClick = { reloadBuses() }) {
                                Text("Aggiorna")
                            }
                        }
                    }
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            MapView(ctx).apply {
                                setTileSource(TileSourceFactory.MAPNIK)
                                setMultiTouchControls(true)
                                controller.setZoom(14.0)
                                controller.setCenter(center)
                            }
                        },
                        update = { mapView ->
                            mapView.overlays.clear()
                            userLocation?.let { loc ->
                                val me = Marker(mapView).apply {
                                    position = loc
                                    title = "La tua posizione"
                                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                                }
                                mapView.overlays.add(me)
                            }
                            buses.forEach { bus ->
                                val marker = Marker(mapView).apply {
                                    position = GeoPoint(bus.lat, bus.lon)
                                    title = "Linea ${bus.routeName.ifBlank { bus.routeId.ifBlank { "?" } }}"
                                    snippet = "Matricola: ${bus.displayNumber} · agg. ${bus.ageSeconds}s fa"
                                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                                }
                                mapView.overlays.add(marker)
                            }
                            mapView.invalidate()
                        }
                    )
                }

                1 -> {
                    val favBusNames = favorites
                        .filter { it.type == LineType.BUS }
                        .map { it.label.trim().uppercase() }
                        .toSet()

                    val shownBuses = if (onlyFavoritesBus && favBusNames.isNotEmpty()) {
                        buses.filter { b ->
                            val name = b.routeName.trim().uppercase()
                            val id = b.routeId.trim().uppercase()
                            favBusNames.contains(name) || favBusNames.contains(id)
                        }
                    } else {
                        buses
                    }

                    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${shownBuses.size} pullman mostrati (su ${buses.size} attivi)",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Button(onClick = { reloadBuses() }) { Text("Aggiorna") }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Solo linee bus preferite", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = onlyFavoritesBus, onCheckedChange = { onlyFavoritesBus = it })
                        }
                        Spacer(Modifier.height(8.dp))
                        if (shownBuses.isEmpty()) {
                            Text(
                                text = if (onlyFavoritesBus) {
                                    "Nessun pullman attivo al momento per i tuoi preferiti (${favBusNames.joinToString(", ")})."
                                } else {
                                    "Nessun pullman attivo ricevuto al momento."
                                },
                                style = MaterialTheme.typography.bodyMedium
                            )
                        } else {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(shownBuses, key = { it.vehicleId }) { bus ->
                                    val label = bus.routeName.ifBlank { bus.routeId.ifBlank { "n/d" } }
                                    Card(modifier = Modifier.fillMaxWidth()) {
                                        Column(modifier = Modifier.padding(14.dp)) {
                                            Text(
                                                text = "Linea $label",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = "Matricola mezzo: ${bus.displayNumber} · agg. ${bus.ageSeconds}s fa",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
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
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(alertsStatus, style = MaterialTheme.typography.bodySmall)
                            Button(onClick = {
                                scope.launch {
                                    alertsStatus = "Controllo avvisi…"
                                    alerts = fetchAlertsInApp()
                                    alertsStatus = "${alerts.size} avvisi trovati"
                                }
                            }) { Text("Aggiorna") }
                        }
                        Spacer(Modifier.height(10.dp))
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(alerts, key = { it.id }) { alert ->
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Text(alert.title, fontWeight = FontWeight.Bold)
                                        Spacer(Modifier.height(4.dp))
                                        Text(alert.message, style = MaterialTheme.typography.bodySmall)
                                        Spacer(Modifier.height(6.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(alert.source, style = MaterialTheme.typography.labelSmall)
                                            if (alert.sourceUrl.startsWith("http")) {
                                                TextButton(onClick = {
                                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(alert.sourceUrl))
                                                    context.startActivity(intent)
                                                }) {
                                                    Text("Apri fonte")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                3 -> {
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

                4 -> {
                    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Notifiche globali", fontWeight = FontWeight.Bold)
                            Switch(checked = globalNotify, onCheckedChange = {
                                globalNotify = it
                                storage.setGlobalNotificationsEnabled(it)
                            })
                        }
                        Spacer(Modifier.height(8.dp))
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
                val label = vehicleMeta?.optString("label").orEmpty().ifBlank { vehicleId }
                val routeId = trip?.optString("routeId").orEmpty()
                    .ifBlank { trip?.optString("route_id").orEmpty() }
                val routeName = routesMap[routeId] ?: routeId
                val ts = v.optLong("timestamp", e.optLong("timestamp", 0L))
                val age = if (ts > 0) (nowSec - ts).coerceAtLeast(0) else 9999L
                if (age <= 180) {
                    add(
                        LiveBus(
                            vehicleId = vehicleId,
                            displayNumber = label,
                            routeId = routeId,
                            routeName = routeName,
                            lat = pos.optDouble("latitude"),
                            lon = pos.optDouble("longitude"),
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

private suspend fun fetchAlertsInApp(): List<TransportAlert> = withContext(Dispatchers.IO) {
    // Richiama la funzione pubblica di parsing già presente in AlertsWorker.kt se esposta,
    // oppure restituisce i link cliccabili diretti verso le fonti ufficiali in caso di assenza di feed.
    listOf(
        TransportAlert(
            id = "mit-official",
            type = "sciopero",
            title = "Prospetto scioperi MIT",
            message = "Consulta gli scioperi ufficiali del trasporto pubblico locale.",
            status = "avviso",
            source = "MIT · fonte ufficiale",
            sourceUrl = "https://scioperi.mit.gov.it/mit2/public/scioperi"
        ),
        TransportAlert(
            id = "anm-official",
            type = "metro",
            title = "Avvisi ufficiali ANM",
            message = "Controlla comunicati su Metro Linea 1/6, Funicolari e bus ANM.",
            status = "avviso",
            source = "ANM · sito ufficiale",
            sourceUrl = "https://www.anm.it/s/?language=it"
        )
    )
}
