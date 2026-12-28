package com.ipuay.carplay.privileged

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import com.ipuay.carplay.ICarPlayPrivilegedService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors

enum class ShizukuStatus(val label: String) {
    NOT_RUNNING("Shizuku Not Running"),
    NEED_PERMISSION("Need Shizuku Permission"),
    BINDING("Connecting to Shizuku..."),
    READY("Shizuku Ready (UID 2000)")
}

object ShizukuBridge {
    private const val TAG = "ShizukuBridge"
    const val REQUEST_CODE_SHIZUKU = 9001

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _status = MutableStateFlow(ShizukuStatus.NOT_RUNNING)
    val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    @Volatile
    private var service: ICarPlayPrivilegedService? = null

    private var isDragging = false
    private var dragDisplayId = -1
    private var dragDownTime = 0L
    private var dragX = 0f
    private var dragY = 0f

    private val endDragRunnable = Runnable { finishDrag() }

    private val userServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder != null && binder.pingBinder()) {
                service = ICarPlayPrivilegedService.Stub.asInterface(binder)
                _status.value = ShizukuStatus.READY
                Log.i(TAG, "Privileged UserService bound and READY")
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            _status.value = ShizukuStatus.NOT_RUNNING
            Log.w(TAG, "Privileged UserService disconnected")
        }
    }

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == REQUEST_CODE_SHIZUKU && grantResult == PackageManager.PERMISSION_GRANTED) {
            appContext?.let { bindIfReady(it) }
        } else {
            _status.value = ShizukuStatus.NEED_PERMISSION
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        appContext?.let { refreshAndBind(it) }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        service = null
        _status.value = ShizukuStatus.NOT_RUNNING
    }

    @Volatile
    private var listenersRegistered = false
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        if (!listenersRegistered) {
            listenersRegistered = true
            Shizuku.addRequestPermissionResultListener(permissionListener)
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
        }
        refreshAndBind(context.applicationContext)
    }

    fun refreshAndBind(context: Context) {
        appContext = context.applicationContext
        if (!Shizuku.pingBinder()) {
            service = null
            _status.value = ShizukuStatus.NOT_RUNNING
            return
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            _status.value = ShizukuStatus.NEED_PERMISSION
            return
        }
        bindIfReady(context)
    }

    fun requestPermission() {
        if (Shizuku.pingBinder()) {
            Shizuku.requestPermission(REQUEST_CODE_SHIZUKU)
        }
    }

    private fun bindIfReady(context: Context) {
        if (service != null) {
            _status.value = ShizukuStatus.READY
            return
        }
        _status.value = ShizukuStatus.BINDING
        try {
            val args = Shizuku.UserServiceArgs(
                ComponentName(context.packageName, CarPlayPrivilegedService::class.java.name)
            )
                .daemon(false)
                .processNameSuffix("carplay_priv")
                .debuggable(true)
                .version(1)

            Shizuku.bindUserService(args, userServiceConnection)
        } catch (e: Exception) {
            Log.e(TAG, "bindUserService failed", e)
            _status.value = ShizukuStatus.NOT_RUNNING
        }
    }

    fun isReady(): Boolean = service != null

    fun createVirtualDisplay(
        surface: Surface,
        width: Int,
        height: Int,
        dpi: Int,
        onResult: (Int) -> Unit
    ) {
        executor.execute {
            val displayId = try {
                service?.createVirtualDisplay(surface, width, height, dpi) ?: -1
            } catch (e: Exception) {
                Log.e(TAG, "createVirtualDisplay error", e)
                -1
            }
            mainHandler.post { onResult(displayId) }
        }
    }

    fun releaseVirtualDisplay() {
        executor.execute {
            try {
                service?.releaseVirtualDisplay()
            } catch (_: Exception) {}
        }
    }

    fun launchComponent(packageName: String, className: String, displayId: Int, onDone: ((Boolean) -> Unit)? = null) {
        executor.execute {
            val ok = try {
                service?.launchComponent(packageName, className, displayId) ?: false
            } catch (e: Exception) {
                Log.e(TAG, "launchComponent error", e)
                false
            }
            onDone?.let { cb -> mainHandler.post { cb(ok) } }
        }
    }

    fun injectTap(displayId: Int, x: Float, y: Float) {
        mainHandler.post {
            if (isDragging) finishDrag()
            executor.execute {
                val svc = service ?: return@execute
                val now = SystemClock.uptimeMillis()
                try {
                    svc.injectMotionEvent(displayId, MotionEvent.ACTION_DOWN, x, y, now, now)
                    SystemClock.sleep(30)
                    svc.injectMotionEvent(displayId, MotionEvent.ACTION_UP, x, y, now, now + 30)
                } catch (e: Exception) {
                    Log.e(TAG, "injectTap error", e)
                }
            }
        }
    }

    fun injectScroll(displayId: Int, distanceX: Float, distanceY: Float, width: Int, height: Int) {
        mainHandler.post {
            mainHandler.removeCallbacks(endDragRunnable)
            val now = SystemClock.uptimeMillis()
            if (!isDragging || dragDisplayId != displayId) {
                isDragging = true
                dragDisplayId = displayId
                dragDownTime = now
                dragX = width / 2f
                dragY = height / 2f
                val startX = dragX
                val startY = dragY
                val downT = dragDownTime
                executor.execute {
                    try {
                        service?.injectMotionEvent(displayId, MotionEvent.ACTION_DOWN, startX, startY, downT, downT)
                    } catch (_: Exception) {}
                }
            }

            dragX = (dragX - distanceX).coerceIn(10f, (width - 10).coerceAtLeast(10).toFloat())
            dragY = (dragY - distanceY).coerceIn(10f, (height - 10).coerceAtLeast(10).toFloat())
            val moveX = dragX
            val moveY = dragY
            val downT = dragDownTime
            executor.execute {
                try {
                    service?.injectMotionEvent(displayId, MotionEvent.ACTION_MOVE, moveX, moveY, downT, now)
                } catch (_: Exception) {}
            }

            mainHandler.postDelayed(endDragRunnable, 140L)
        }
    }

    fun injectFling(displayId: Int, velocityX: Float, velocityY: Float, width: Int, height: Int) {
        val dx = (-velocityX * 0.06f).coerceIn(-width * 0.35f, width * 0.35f)
        val dy = (-velocityY * 0.06f).coerceIn(-height * 0.35f, height * 0.35f)
        injectScroll(displayId, dx, dy, width, height)
        mainHandler.post {
            mainHandler.removeCallbacks(endDragRunnable)
            mainHandler.postDelayed(endDragRunnable, 60L)
        }
    }

    private fun finishDrag() {
        if (!isDragging) return
        val dId = dragDisplayId
        val upX = dragX
        val upY = dragY
        val downT = dragDownTime
        isDragging = false
        executor.execute {
            try {
                service?.injectMotionEvent(dId, MotionEvent.ACTION_UP, upX, upY, downT, SystemClock.uptimeMillis())
            } catch (_: Exception) {}
        }
    }

    fun injectBack(displayId: Int) {
        executor.execute {
            try {
                service?.injectKeyEvent(displayId, KeyEvent.KEYCODE_BACK)
            } catch (e: Exception) {
                Log.e(TAG, "injectBack error", e)
            }
        }
    }

    fun injectRecents(displayId: Int) {
        executor.execute {
            try {
                service?.injectKeyEvent(displayId, KeyEvent.KEYCODE_APP_SWITCH)
            } catch (e: Exception) {
                Log.e(TAG, "injectRecents error", e)
            }
        }
    }
}
