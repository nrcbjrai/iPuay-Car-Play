package com.ipuay.carplay.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.ipuay.carplay.data.CarPlayState
import com.ipuay.carplay.databinding.ActivityMainBinding
import com.ipuay.carplay.launcher.InstalledApp
import com.ipuay.carplay.launcher.InstalledAppsProvider
import com.ipuay.carplay.privileged.ShizukuBridge
import com.ipuay.carplay.privileged.ShizukuStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var allApps: List<InstalledApp> = emptyList()
    private var searchQuery: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CarPlayState.init(this)
        ShizukuBridge.init(this)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnGrantShizuku.setOnClickListener {
            ShizukuBridge.requestPermission()
        }

        binding.btnRefreshShizuku.setOnClickListener {
            ShizukuBridge.refreshAndBind(this)
        }

        val currentDpi = CarPlayState.carDpi.value
        binding.seekCarDpi.progress = (currentDpi - 100).coerceIn(0, 140)
        binding.tvDpiLabel.text = "Car Screen DPI: $currentDpi (มีผลเมื่อเชื่อมต่อจอรถใหม่)"
        binding.seekCarDpi.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val dpi = 100 + progress
                binding.tvDpiLabel.text = "Car Screen DPI: $dpi (มีผลเมื่อเชื่อมต่อจอรถใหม่)"
                if (fromUser) {
                    CarPlayState.setCarDpi(this@MainActivity, dpi)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        binding.etSearchApp.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim()?.lowercase() ?: ""
                renderApps()
            }

            override fun afterTextChanged(s: Editable?) {}
        })

        observeFlows()
        loadApps()
    }

    private fun observeFlows() {
        lifecycleScope.launch {
            ShizukuBridge.status.collect { status ->
                binding.tvShizukuStatus.text = "Engine: ${status.label}"
                val color = when (status) {
                    ShizukuStatus.READY -> "#4ADE80"
                    ShizukuStatus.NEED_PERMISSION -> "#FBBF24"
                    ShizukuStatus.BINDING -> "#38BDF8"
                    ShizukuStatus.NOT_RUNNING -> "#F87171"
                }
                binding.tvShizukuStatus.setTextColor(Color.parseColor(color))
                binding.btnGrantShizuku.isEnabled = (status == ShizukuStatus.NEED_PERMISSION)
                binding.btnGrantShizuku.text = if (status == ShizukuStatus.READY) {
                    "Shizuku พร้อมใช้งาน ✓"
                } else {
                    "อนุญาต Shizuku"
                }
            }
        }

        lifecycleScope.launch {
            CarPlayState.connectionState.collect { state ->
                if (state.connected) {
                    binding.tvCarBadge.text = "Display #${state.displayId}"
                    binding.tvCarBadge.setTextColor(Color.parseColor("#4ADE80"))
                    binding.tvCarDetails.text =
                        "${state.width}x${state.height} @ ${state.dpi}dpi • ${state.activeAppName ?: "Home"}"
                } else {
                    binding.tvCarBadge.text = "Offline"
                    binding.tvCarBadge.setTextColor(Color.parseColor("#94A3B8"))
                    binding.tvCarDetails.text = "เปิดแอป iPuay CarPlay บนหน้าจอรถเพื่อเชื่อมต่อ"
                }
            }
        }

        lifecycleScope.launch {
            CarPlayState.favorites.collect {
                renderApps()
            }
        }
    }

    private fun loadApps() {
        lifecycleScope.launch {
            allApps = withContext(Dispatchers.IO) {
                InstalledAppsProvider.getLaunchableApps(this@MainActivity)
            }
            renderApps()
        }
    }

    private fun renderApps() {
        val favs = CarPlayState.favorites.value
        val filtered = allApps
            .filter {
                searchQuery.isEmpty() ||
                    it.label.lowercase().contains(searchQuery) ||
                    it.packageName.lowercase().contains(searchQuery)
            }
            .sortedWith(compareByDescending<InstalledApp> { it.packageName in favs }.thenBy { it.label.lowercase() })

        binding.appsListContainer.removeAllViews()
        for (app in filtered) {
            val isFav = app.packageName in favs
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(20, 16, 16, 16)
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#111827"))
                    cornerRadius = 22f
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = 10
                }
            }

            val iconView = ImageView(this).apply {
                setImageDrawable(app.icon)
                layoutParams = LinearLayout.LayoutParams(92, 92).apply {
                    marginEnd = 20
                }
            }

            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val tvName = TextView(this).apply {
                text = app.label
                setTextColor(Color.WHITE)
                textSize = 15f
            }
            val tvPkg = TextView(this).apply {
                text = app.packageName
                setTextColor(Color.parseColor("#64748B"))
                textSize = 11f
                maxLines = 1
            }
            col.addView(tvName)
            col.addView(tvPkg)

            val btnFav = Button(this).apply {
                text = if (isFav) "★" else "☆"
                setTextColor(if (isFav) Color.parseColor("#FACC15") else Color.parseColor("#94A3B8"))
                setOnClickListener {
                    CarPlayState.toggleFavorite(this@MainActivity, app.packageName)
                }
            }

            val btnLaunch = Button(this).apply {
                text = "เปิด"
                setOnClickListener {
                    val dId = CarPlayState.connectionState.value.displayId
                    if (dId < 0) {
                        Toast.makeText(this@MainActivity, "กรุณาเปิด iPuay CarPlay บนจอรถก่อนครับ", Toast.LENGTH_SHORT).show()
                    } else if (!ShizukuBridge.isReady()) {
                        Toast.makeText(this@MainActivity, "กรุณากดอนุญาต Shizuku ก่อนครับ", Toast.LENGTH_SHORT).show()
                    } else {
                        CarPlayState.updateConnection { it.copy(activeAppName = app.label) }
                        ShizukuBridge.launchComponent(app.packageName, app.activityName, dId)
                        Toast.makeText(this@MainActivity, "เปิด ${app.label} บนจอรถแล้ว", Toast.LENGTH_SHORT).show()
                    }
                }
            }

            row.addView(iconView)
            row.addView(col)
            row.addView(btnFav)
            row.addView(btnLaunch)
            binding.appsListContainer.addView(row)
        }
    }
}
