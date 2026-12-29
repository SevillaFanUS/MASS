package net.chrislail.mass

data class MassConfig(
    val maServer: String,
    val maToken: String,
    val playerId: String?
)

data class Item(
    val uri: String,
    val itemId: String,
    val provider: String,
    val kind: String,       // album | audiobook | playlist | podcast | radio
    val title: String,
    val artist: String,
    val imageUri: String?,
    val duration: Long = 0,
    val resume: Double = 0.0
)

data class Track(
    val title: String,
    val artist: String = "",
    val dur: Int = 0,
    val uri: String,
    val n: Int? = null,
    val start: Double = 0.0,
    val resume: Double = 0.0,
    val played: Boolean = false
)

data class PlayerState(
    val playing: Boolean = false,
    val elapsed: Double = 0.0,
    val duration: Double = 0.0,
    val trackTitle: String = "",
    val itemTitle: String = "",
    val itemUri: String = "",
    val shuffled: Boolean = false,
    val available: Boolean = false
)
