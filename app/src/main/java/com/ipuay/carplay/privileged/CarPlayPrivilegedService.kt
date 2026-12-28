package com.ipuay.carplay.privileged

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.hardware.input.InputManager
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import androidx.annotation.Keep
import com.ipuay.carplay.ICarPlayPrivilegedService
import java.lang.reflect.Method
import kotlin.system.exitProcess

/**
 * Runs inside Shizuku's privileged process (UID 2000 shell / root).
 * Creates a locked-landscape PUBLIC VirtualDisplay on the car Surface,
 * launches native apps onto it, disables YouTube PiP while projected,
 * and injects low-latency touch + reliable key events.
 */
@Keep
class CarPlayPrivilegedService(private val hostContext: Context) : ICarPlayPrivilegedService.Stub() {

    companion object {
        private const val TAG = "CarPlayPrivService"
        private const val INJECT_INPUT_EVENT_MODE_ASYNC = 0
        private const val VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH = 1 shl 6
        private const val VIRTUAL_DISPLAY_FLAG_DESTROY_CONTENT_ON_REMOVAL = 1 shl 8
        private const val VIRTUAL_DISPLAY_FLAG_TRUSTED = 1 shl 10
    }

    private var inputManagerInstance: Any? = null
    private var injectInputEventMethod: Method? = null
    private var motionSetDisplayIdMethod: Method? = null
    private var keySetDisplayIdMethod: Method? = null

    private var virtualDisplay: VirtualDisplay? = null

    init {
        initReflection()
    }

    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun initReflection() {
        try {
            val imClass = InputManager::class.java
            val getInstance = imClass.getMethod("getInstance")
            inputManagerInstance = getInstance.invoke(null)
            injectInputEventMethod = imClass.getMethod(
                "injectInputEvent",
                InputEvent::class.java,
                Int::class.javaPrimitiveType
            )
            motionSetDisplayIdMethod = MotionEvent::class.java.getMethod(
                "setDisplayId",
                Int::class.javaPrimitiveType
            )
            keySetDisplayIdMethod = KeyEvent::class.java.getMethod(
                "setDisplayId",
                Int::class.javaPrimitiveType
            )
        } catch (e: Exception) {
            Log.e(TAG, "Reflection init failed", e)
        }
    }

    override fun destroy() {
        releaseVirtualDisplay()
        exitProcess(0)
    }

    override fun createVirtualDisplay(surface: Surface?, width: Int, height: Int, dpi: Int): Int {
        if (surface == null) return -1
        releaseVirtualDisplay()

        val shellContext = try {
            hostContext.createPackageContext("com.android.shell", Context.CONTEXT_IGNORE_SECURITY)
        } catch (_: Exception) {
            hostContext
        }
        val dm = shellContext.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager

        val flagCandidates = listOf(
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or
                VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH or
                VIRTUAL_DISPLAY_FLAG_DESTROY_CONTENT_ON_REMOVAL or
                VIRTUAL_DISPLAY_FLAG_TRUSTED,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or
                VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
        )

        for (flags in flagCandidates) {
            try {
                virtualDisplay = dm.createVirtualDisplay(
                    "iPuayCarPlayDisplay",
                    width.coerceAtLeast(1),
                    height.coerceAtLeast(1),
                    dpi.coerceIn(80, 260),
                    surface,
                    flags
                )
                val id = virtualDisplay?.display?.displayId ?: -1
                if (id >= 0) {
                    Log.i(TAG, "Created VirtualDisplay id=$id flags=$flags (${width}x${height}@${dpi})")
                    lockDisplayLandscape(id)
                    setYouTubePipAllowed(false)
                    return id
                }
            } catch (e: Exception) {
                Log.w(TAG, "createVirtualDisplay failed with flags=$flags: ${e.message}")
            }
        }
        return -1
    }

    private fun lockDisplayLandscape(displayId: Int) {
        // Lock rotation upright without enabling letterbox/pillarbox orientation override
        runCmd(arrayOf("wm", "user-rotation", "-d", displayId.toString(), "lock", "0"))
    }

    private fun setYouTubePipAllowed(allowed: Boolean) {
        val mode = if (allowed) "allow" else "ignore"
        runCmd(arrayOf("appops", "set", "com.google.android.youtube", "PICTURE_IN_PICTURE", mode))
    }

    override fun releaseVirtualDisplay() {
        setYouTubePipAllowed(true)
        try {
            virtualDisplay?.release()
        } catch (_: Exception) {}
        virtualDisplay = null
    }

    override fun launchComponent(packageName: String, className: String, displayId: Int): Boolean {
        val component = "$packageName/$className"
        // If returning to CarLauncherActivity, pause any playing media first so no PiP lingers
        if (className.endsWith("CarLauncherActivity")) {
            runCmd(arrayOf("input", "-d", displayId.toString(), "keyevent", "127"))
        }
        val code = runCmd(
            arrayOf(
                "am", "start",
                "--display", displayId.toString(),
                "-f", "0x14020000",
                "-n", component
            )
        )
        Log.i(TAG, "launchComponent($component, display=$displayId) -> exit=$code")
        return code == 0
    }

    override fun launchPackage(packageName: String, displayId: Int): Boolean {
        return try {
            val resolve = Runtime.getRuntime().exec(
                arrayOf("cmd", "package", "resolve-activity", "--brief", packageName)
            )
            val output = resolve.inputStream.bufferedReader().readText().trim().lines().lastOrNull()
            resolve.waitFor()
            if (!output.isNullOrBlank() && output.contains("/")) {
                val parts = output.split("/", limit = 2)
                launchComponent(parts[0], parts[1], displayId)
            } else {
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "launchPackage failed", e)
            false
        }
    }

    override fun injectMotionEvent(
        displayId: Int,
        action: Int,
        x: Float,
        y: Float,
        downTime: Long,
        eventTime: Long
    ) {
        val im = inputManagerInstance ?: return
        val inject = injectInputEventMethod ?: return
        val event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
        try {
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            motionSetDisplayIdMethod?.invoke(event, displayId)
            inject.invoke(im, event, INJECT_INPUT_EVENT_MODE_ASYNC)
        } catch (e: Exception) {
            Log.e(TAG, "injectMotionEvent failed", e)
        } finally {
            event.recycle()
        }
    }

    override fun injectKeyEvent(displayId: Int, keyCode: Int) {
        val im = inputManagerInstance
        val inject = injectInputEventMethod
        if (im != null && inject != null) {
            try {
                val now = SystemClock.uptimeMillis()
                val down = KeyEvent(
                    now, now, KeyEvent.ACTION_DOWN, keyCode, 0, 0,
                    KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD
                )
                val up = KeyEvent(
                    now, now + 20, KeyEvent.ACTION_UP, keyCode, 0, 0,
                    KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD
                )
                keySetDisplayIdMethod?.invoke(down, displayId)
                keySetDisplayIdMethod?.invoke(up, displayId)
                inject.invoke(im, down, INJECT_INPUT_EVENT_MODE_ASYNC)
                SystemClock.sleep(30)
                inject.invoke(im, up, INJECT_INPUT_EVENT_MODE_ASYNC)
                Log.i(TAG, "injectKeyEvent Binder OK (display=$displayId, keyCode=$keyCode)")
                return
            } catch (e: Exception) {
                Log.e(TAG, "injectKeyEvent Binder failed, falling back to input CLI", e)
            }
        }
        runCmd(arrayOf("input", "keyboard", "-d", displayId.toString(), "keyevent", keyCode.toString()))
    }

    private fun runCmd(cmd: Array<String>): Int {
        return try {
            val proc = Runtime.getRuntime().exec(cmd)
            proc.waitFor()
        } catch (e: Exception) {
            Log.e(TAG, "runCmd failed: ${cmd.joinToString(" ")}", e)
            -1
        }
    }
}
