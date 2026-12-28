package com.ipuay.carplay.data

import android.content.Context
import android.graphics.Rect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CarPlayConnectionState(
    val connected: Boolean = false,
    val displayId: Int = -1,
    val width: Int = 0,
    val height: Int = 0,
    val dpi: Int = 160,
    val safeLeft: Int = 0,
    val safeTop: Int = 0,
    val safeRight: Int = 0,
    val safeBottom: Int = 0,
    val activeAppName: String? = null
)

object CarPlayState {
    private const val PREFS_NAME = "ipuay_carplay_prefs"
    private const val KEY_FAVORITES = "favorite_packages_v2"
    private const val KEY_DPI = "car_dpi"

    // Curated entertainment, live TV, and driving apps actually installed on this Note 20 Ultra
    private val defaultFavoriteHints = setOf(
        "com.google.android.youtube",       // YouTube
        "com.ais.mimo.AISPlay",             // AIS PLAY
        "com.tdcm.trueidapp",               // TrueID
        "com.iqiyi.i18n",                   // iQIYI
        "com.ss.android.ugc.trill",         // TikTok
        "com.ftg.smarters",                 // IPTV Smarters
        "com.example.bolttv.bypass",        // BoltTV
        "com.google.android.videos",        // Google TV
        "com.samsung.android.videolist",    // Samsung Video Player
        "com.facebook.katana",              // Facebook
        "com.instagram.lite",               // Instagram Lite
        "com.twitter.android",              // X (Twitter)
        "com.discord",                      // Discord
        "com.google.android.apps.maps",     // Google Maps
        "com.cam.ddpai_overseas",           // DDPAI Dashcam
        "com.android.chrome",               // Chrome
        "jp.naver.line.android",            // LINE
        "com.ipuay.carauto"                 // iPuay CarAuto
    )

    private val _connectionState = MutableStateFlow(CarPlayConnectionState())
    val connectionState: StateFlow<CarPlayConnectionState> = _connectionState.asStateFlow()

    private val _favorites = MutableStateFlow<Set<String>>(defaultFavoriteHints)
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    private val _carDpi = MutableStateFlow(100)
    val carDpi: StateFlow<Int> = _carDpi.asStateFlow()

    @Volatile
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val savedFavs = prefs.getStringSet(KEY_FAVORITES, null)
            if (savedFavs != null) {
                _favorites.value = savedFavs.toSet()
            }
            _carDpi.value = prefs.getInt(KEY_DPI, 100).coerceIn(80, 260)
            initialized = true
        }
    }

    fun toggleFavorite(context: Context, packageName: String) {
        init(context)
        val current = _favorites.value.toMutableSet()
        if (!current.add(packageName)) {
            current.remove(packageName)
        }
        _favorites.value = current
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_FAVORITES, current)
            .apply()
    }

    fun setCarDpi(context: Context, dpi: Int) {
        init(context)
        val clamped = dpi.coerceIn(100, 260)
        _carDpi.value = clamped
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_DPI, clamped)
            .apply()
    }

    fun updateConnection(transform: (CarPlayConnectionState) -> CarPlayConnectionState) {
        _connectionState.value = transform(_connectionState.value)
    }

    fun updateSafeInsets(left: Int, top: Int, right: Int, bottom: Int) {
        _connectionState.value = _connectionState.value.copy(
            safeLeft = left,
            safeTop = top,
            safeRight = right,
            safeBottom = bottom
        )
    }
}
