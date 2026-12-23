package com.kurdt89.napoli.alert

enum class LineType(val label: String) {
    BUS("Pullman"),
    METRO("Metro"),
    FUNICOLARE("Funicolare")
}

data class FavoriteLine(
    val id: String,
    val label: String,
    val type: LineType,
    val notifyEnabled: Boolean = true
)

data class LiveBus(
    val vehicleId: String,
    val routeId: String,
    val routeName: String,
    val lat: Double,
    val lon: Double,
    val bearing: Float = 0f,
    val ageSeconds: Long
)

data class TransportAlert(
    val id: String,
    val type: String,
    val title: String,
    val message: String,
    val status: String,
    val source: String,
    val sourceUrl: String = "",
    val publishedAt: String = "",
    val eventDate: String = "",
    val publishedTimestamp: Long = 0L
)
