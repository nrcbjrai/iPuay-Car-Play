package com.ipuay.carplay.launcher

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.ipuay.carplay.data.CarPlayState
import com.ipuay.carplay.privileged.ShizukuBridge
import com.ipuay.carplay.privileged.ShizukuStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-screen CarPlay-style Native App Launcher that runs inside the Car's VirtualDisplay.
 * Shows real icons of installed Android apps and launches them directly onto the car display.
 */
class CarLauncherActivity : AppCompatActivity() {

    companion object {
        @Volatile
        private var activeInstance: java.lang.ref.WeakReference<CarLauncherActivity>? = null

        fun closeIfOpen() {
            activeInstance?.get()?.let { act ->
                act.runOnUiThread {
                    try {
                        act.finishAndRemoveTask()
                    } catch (_: Exception) {
                        act.finish()
                    }
                }
            }
            activeInstance = null
        }
    }

    private lateinit var rootContainer: LinearLayout
    private lateinit var statusBanner: TextView
    private lateinit var tabFav: TextView
    private lateinit var tabAll: TextView
    private lateinit var appGrid: GridLayout

    private var allApps: List<InstalledApp> = emptyList()
    private var showFavoritesOnly: Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activeInstance = java.lang.ref.WeakReference(this)
        CarPlayState.init(this)
        ShizukuBridge.init(this)

        buildUi()
        observeState()
        loadInstalledApps()
    }

    private fun buildUi() {
        rootContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#090D16"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val innerWrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // Top Bar (right padding clears Android Auto's 3-button ActionStrip)
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(164), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val title = TextView(this).apply {
            text = "iPuay CarPlay"
            setTextColor(Color.WHITE)
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, dp(16), 0)
        }
        topBar.addView(title)

        tabFav = createTabPill("Favorites", true) {
            showFavoritesOnly = true
            updateTabStyles()
            renderApps()
        }
        tabAll = createTabPill("All Apps", false) {
            showFavoritesOnly = false
            updateTabStyles()
            renderApps()
        }
        topBar.addView(tabFav)
        topBar.addView(tabAll)
        innerWrapper.addView(topBar)

        // Shizuku Warning Banner (hidden when Shizuku is READY)
        statusBanner = TextView(this).apply {
            visibility = View.GONE
            setTextColor(Color.parseColor("#FDE68A"))
            textSize = 12f
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#422006"))
                cornerRadius = dp(10).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
        }
        innerWrapper.addView(statusBanner)

        // 5-column CarPlay Grid
        appGrid = GridLayout(this).apply {
            columnCount = 5
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val scrollView = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            addView(appGrid)
        }
        innerWrapper.addView(scrollView)
        rootContainer.addView(innerWrapper)
        setContentView(rootContainer)
    }

    private fun createTabPill(textLabel: String, selected: Boolean, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = textLabel
            textSize = 12.5f
            setPadding(dp(14), dp(6), dp(14), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(8)
            }
            setOnClickListener { onClick() }
            stylePill(this, selected)
        }
    }

    private fun stylePill(view: TextView, selected: Boolean) {
        view.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
        view.setTextColor(if (selected) Color.parseColor("#C084FC") else Color.parseColor("#94A3B8"))
        view.background = GradientDrawable().apply {
            cornerRadius = dp(20).toFloat()
            if (selected) {
                setColor(Color.parseColor("#2E1065"))
                setStroke(dp(1), Color.parseColor("#A855F7"))
            } else {
                setColor(Color.TRANSPARENT)
            }
        }
    }

    private fun updateTabStyles() {
        stylePill(tabFav, showFavoritesOnly)
        stylePill(tabAll, !showFavoritesOnly)
    }

    private fun observeState() {
        lifecycleScope.launch {
            CarPlayState.favorites.collect {
                renderApps()
            }
        }
        lifecycleScope.launch {
            ShizukuBridge.status.collect { status ->
                if (status == ShizukuStatus.READY) {
                    statusBanner.visibility = View.GONE
                } else {
                    statusBanner.visibility = View.VISIBLE
                    statusBanner.text = "⚠ ${status.label} — เปิดแอป iPuay CarPlay บนมือถือแล้วกดอนุญาต Shizuku"
                }
            }
        }
    }

    private fun loadInstalledApps() {
        lifecycleScope.launch {
            allApps = withContext(Dispatchers.IO) {
                InstalledAppsProvider.getLaunchableApps(this@CarLauncherActivity)
            }
            renderApps()
        }
    }

    private fun renderApps() {
        if (!::appGrid.isInitialized) return
        appGrid.removeAllViews()

        val favSet = CarPlayState.favorites.value
        val displayList = if (showFavoritesOnly) {
            val favs = allApps.filter { it.packageName in favSet }
            if (favs.isNotEmpty()) favs else allApps
        } else {
            allApps
        }

        val currentDisplayId = display?.displayId ?: CarPlayState.connectionState.value.displayId

        for (app in displayList) {
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(10), dp(8), dp(8))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#111827"))
                    cornerRadius = dp(16).toFloat()
                    setStroke(dp(1), Color.parseColor("#1E293B"))
                }
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    height = dp(92)
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(dp(5), dp(5), dp(5), dp(5))
                }
                setOnClickListener {
                    launchNativeApp(app, currentDisplayId)
                }
            }

            val iconView = ImageView(this).apply {
                setImageDrawable(app.icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            }

            val labelView = TextView(this).apply {
                text = app.label
                setTextColor(Color.parseColor("#E2E8F0"))
                textSize = 11.5f
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(6), 0, 0)
            }

            tile.addView(iconView)
            tile.addView(labelView)
            appGrid.addView(tile)
        }
    }

    private fun launchNativeApp(app: InstalledApp, displayId: Int) {
        if (displayId < 0) return
        CarPlayState.updateConnection { it.copy(activeAppName = app.label) }
        if (ShizukuBridge.isReady()) {
            ShizukuBridge.launchComponent(app.packageName, app.activityName, displayId) { ok ->
                if (!ok) {
                    Toast.makeText(this, "เปิด ${app.label} ไม่สำเร็จ", Toast.LENGTH_SHORT).show()
                }
            }
        } else {
            Toast.makeText(this, "กรุณาอนุญาต Shizuku ในแอปมือถือก่อนครับ", Toast.LENGTH_SHORT).show()
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}
