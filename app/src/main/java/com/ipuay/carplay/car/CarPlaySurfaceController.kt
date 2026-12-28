package com.ipuay.carplay.car

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Bundle
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.car.app.CarContext
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import com.ipuay.carplay.data.CarPlayState
import com.ipuay.carplay.launcher.CarLauncherActivity
import com.ipuay.carplay.privileged.ShizukuBridge

class CarPlaySurfaceController(
    private val carContext: CarContext
) : SurfaceCallback {

    companion object {
        private const val TAG = "CarPlaySurfaceCtrl"
    }

    private val displayManager =
        carContext.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager

    private var fallbackDisplay: VirtualDisplay? = null
    private var fallbackPresentation: Presentation? = null
    private var surfaceWidth: Int = 800
    private var surfaceHeight: Int = 480
    private var activeDisplayId: Int = -1

    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        val surface = surfaceContainer.surface ?: return
        surfaceWidth = surfaceContainer.width.coerceAtLeast(1)
        surfaceHeight = surfaceContainer.height.coerceAtLeast(1)

        CarPlayState.init(carContext)
        ShizukuBridge.init(carContext)

        val userDpi = CarPlayState.carDpi.value.coerceIn(80, 260)
        // Ensure smallestWidthDp >= 620dp (Android Tablet mode) so YouTube doesn't lock fullscreen on Back
        val maxTabletDpi = ((minOf(surfaceWidth, surfaceHeight) * 160) / 620).coerceAtLeast(80)
        val targetDpi = minOf(userDpi, maxTabletDpi)
        Log.i(TAG, "onSurfaceAvailable: ${surfaceWidth}x${surfaceHeight} @ ${targetDpi}dpi (user=$userDpi, tabletMax=$maxTabletDpi), shizuku=${ShizukuBridge.isReady()}")

        releaseDisplay()

        if (ShizukuBridge.isReady()) {
            ShizukuBridge.createVirtualDisplay(surface, surfaceWidth, surfaceHeight, targetDpi) { displayId ->
                if (displayId >= 0) {
                    activeDisplayId = displayId
                    CarPlayState.updateConnection {
                        it.copy(
                            connected = true,
                            displayId = displayId,
                            width = surfaceWidth,
                            height = surfaceHeight,
                            dpi = targetDpi,
                            activeAppName = "CarPlay Home"
                        )
                    }
                    launchCarHome()
                } else {
                    showFallbackMessage(surface, surfaceWidth, surfaceHeight, targetDpi,
                        "ไม่สามารถสร้าง Public Display ได้\nลองรีเฟรช Shizuku บนมือถือแล้วเปิดใหม่ครับ")
                }
            }
        } else {
            showFallbackMessage(surface, surfaceWidth, surfaceHeight, targetDpi,
                "รอการอนุญาต Shizuku\nเปิดแอป iPuay CarPlay บนมือถือ แล้วกด 'อนุญาต Shizuku' จากนั้นกดปุ่ม Home ด้านบนครับ")
        }
    }

    private fun showFallbackMessage(
        surface: android.view.Surface,
        width: Int,
        height: Int,
        dpi: Int,
        message: String
    ) {
        try {
            val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
            fallbackDisplay = displayManager.createVirtualDisplay(
                "iPuayCarPlayFallback",
                width,
                height,
                dpi,
                surface,
                flags
            )
            val disp = fallbackDisplay?.display ?: return
            fallbackPresentation = object : Presentation(carContext, disp) {
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    val box = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        setBackgroundColor(Color.parseColor("#090D16"))
                        setPadding(48, 32, 48, 80)
                    }
                    val title = TextView(context).apply {
                        text = "iPuay CarPlay"
                        setTextColor(Color.parseColor("#C084FC"))
                        textSize = 22f
                        setTypeface(null, Typeface.BOLD)
                        gravity = Gravity.CENTER
                    }
                    val sub = TextView(context).apply {
                        text = message
                        setTextColor(Color.parseColor("#E2E8F0"))
                        textSize = 15f
                        gravity = Gravity.CENTER
                        setPadding(0, 16, 0, 0)
                    }
                    box.addView(title)
                    box.addView(sub)
                    setContentView(box)
                }
            }.also { it.show() }
        } catch (e: Exception) {
            Log.e(TAG, "showFallbackMessage failed", e)
        }
    }

    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
        Log.i(TAG, "onSurfaceDestroyed")
        CarLauncherActivity.closeIfOpen()
        releaseDisplay()
        CarPlayState.updateConnection {
            it.copy(
                connected = false,
                displayId = -1,
                width = 0,
                height = 0,
                safeLeft = 0,
                safeTop = 0,
                safeRight = 0,
                safeBottom = 0,
                activeAppName = null
            )
        }
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        applyAreaInsets(visibleArea)
    }

    override fun onStableAreaChanged(stableArea: Rect) {
        val current = CarPlayState.connectionState.value
        if (current.safeBottom == 0 && current.safeLeft == 0) {
            applyAreaInsets(stableArea)
        }
    }

    private fun applyAreaInsets(area: Rect) {
        if (area.width() <= 0 || area.height() <= 0) return
        val left = area.left.coerceAtLeast(0)
        val top = area.top.coerceAtLeast(0)
        val right = (surfaceWidth - area.right).coerceAtLeast(0)
        val bottom = (surfaceHeight - area.bottom).coerceAtLeast(0)
        CarPlayState.updateSafeInsets(left, top, right, bottom)
    }

    override fun onClick(x: Float, y: Float) {
        if (activeDisplayId < 0) return
        ShizukuBridge.injectTap(activeDisplayId, x, y)
    }

    override fun onScroll(distanceX: Float, distanceY: Float) {
        if (activeDisplayId < 0) return
        ShizukuBridge.injectScroll(activeDisplayId, distanceX, distanceY, surfaceWidth, surfaceHeight)
    }

    override fun onFling(velocityX: Float, velocityY: Float) {
        if (activeDisplayId < 0) return
        ShizukuBridge.injectFling(activeDisplayId, velocityX, velocityY, surfaceWidth, surfaceHeight)
    }

    fun launchCarHome() {
        val dId = activeDisplayId
        if (dId < 0) return
        CarPlayState.updateConnection { it.copy(activeAppName = "CarPlay Home") }
        ShizukuBridge.launchComponent(
            carContext.packageName,
            CarLauncherActivity::class.java.name,
            dId
        )
    }

    fun sendBack() {
        if (activeDisplayId >= 0) {
            ShizukuBridge.injectBack(activeDisplayId)
        }
    }

    fun sendRecents() {
        if (activeDisplayId >= 0) {
            ShizukuBridge.injectRecents(activeDisplayId)
        }
    }

    fun releaseDisplay() {
        activeDisplayId = -1
        fallbackPresentation?.dismiss()
        fallbackPresentation = null
        fallbackDisplay?.release()
        fallbackDisplay = null
        ShizukuBridge.releaseVirtualDisplay()
    }
}
