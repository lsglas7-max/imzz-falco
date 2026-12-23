package com.netro.launcher

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.view.accessibility.AccessibilityEvent
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import org.json.JSONArray
import org.json.JSONObject

object NetroControls {
    data class Control(val id: String, val label: String, val shortLabel: String)

    val items = listOf(
        Control("offhand", "OFF-HAND", "OFF"),
        Control("freelook", "FREE LOOK", "LOOK"),
        Control("camera", "F5 / CAMERA", "F5"),
        Control("drop", "DROP ITEM / Q", "DROP"),
        Control("inventory", "INVENTORY", "INV"),
        Control("jump", "JUMP", "JUMP"),
        Control("sneak", "SNEAK", "SNEAK"),
        Control("sprint", "SPRINT", "RUN"),
        Control("swap", "SWAP ITEM", "SWAP"),
        Control("chat", "CHAT", "CHAT"),
        Control("hotbar_prev", "HOTBAR PREVIOUS", "H-"),
        Control("hotbar_next", "HOTBAR NEXT", "H+")
    )

    const val PREFS = "netro_settings"
    const val KEY_OVERLAY = "overlay_enabled"
    const val KEY_HUD_SCALE = "hud_scale"
    const val KEY_HUD_OPACITY = "hud_opacity"
    const val KEY_CUSTOM_CONTROLS = "netro_custom_skill_controls_v1"
    const val KEY_UTILITY_X = "netro_utility_x"
    const val KEY_UTILITY_Y = "netro_utility_y"
    fun targetX(id: String) = "target_${id}_x"
    fun targetY(id: String) = "target_${id}_y"
    fun positionX(id: String) = "position_${id}_x"
    fun positionY(id: String) = "position_${id}_y"

    fun customItems(prefs: android.content.SharedPreferences): List<Control> = try {
        val array = JSONArray(prefs.getString(KEY_CUSTOM_CONTROLS, "[]") ?: "[]")
        (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val id = item.optString("id").takeIf { it.matches(Regex("skill_[a-z0-9_]{1,30}")) } ?: return@mapNotNull null
            val label = item.optString("label").trim().take(24).takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val short = item.optString("short").trim().uppercase().take(7).ifBlank { "SKILL" }
            Control(id, label, short)
        }
    } catch (_: Exception) { emptyList() }

    fun allItems(prefs: android.content.SharedPreferences): List<Control> = items + customItems(prefs)

    fun addCustomControl(prefs: android.content.SharedPreferences, label: String, shortLabel: String): Control? {
        val safeLabel = label.trim().take(24)
        if (safeLabel.isBlank()) return null
        val slug = safeLabel.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(24).ifBlank { "custom" }
        val id = "skill_$slug"
        if (allItems(prefs).any { it.id == id }) return null
        val control = Control(id, safeLabel, shortLabel.trim().uppercase().take(7).ifBlank { "SKILL" })
        val array = try { JSONArray(prefs.getString(KEY_CUSTOM_CONTROLS, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        array.put(JSONObject().put("id", control.id).put("label", control.label).put("short", control.shortLabel))
        prefs.edit().putString(KEY_CUSTOM_CONTROLS, array.toString()).apply()
        return control
    }

    fun removeCustomControl(prefs: android.content.SharedPreferences, id: String) {
        val updated = JSONArray()
        customItems(prefs).filterNot { it.id == id }.forEach { updated.put(JSONObject().put("id", it.id).put("label", it.label).put("short", it.shortLabel)) }
        prefs.edit().putString(KEY_CUSTOM_CONTROLS, updated.toString()).remove(targetX(id)).remove(targetY(id)).remove(positionX(id)).remove(positionY(id)).apply()
    }
}

/**
 * User-enabled accessibility HUD. It displays 12 configurable tap controls and
 * a virtual joystick. It never reads window text, captures screenshots or sends
 * data to a server. Tap controls replay one calibrated tap. The joystick
 * sends one calibrated directional swipe after the user's overlay touch ends.
 */
class NetroAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile
        var instance: NetroAccessibilityService? = null
            private set
    }

    private lateinit var windowManager: WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val buttonViews = linkedMapOf<String, TextView>()
    private val buttonParams = linkedMapOf<String, WindowManager.LayoutParams>()
    private var launcherChip: TextView? = null
    private var utilityPanel: LinearLayout? = null
    private var utilityPanelParams: WindowManager.LayoutParams? = null
    private var utilityFpsStatus: TextView? = null
    private var gameForeground = false
    private var joystickView: VirtualJoystickView? = null
    private var joystickParams: WindowManager.LayoutParams? = null
    private var calibrationLayer: FrameLayout? = null
    private var controlsVisible = true
    private var overlayAdded = false
    private var joystickTouching = false
    private var joystickDesiredX = 0f
    private var joystickDesiredY = 0f
    private var joystickDragStartedAt = 0L
    private var joystickDownRawX = 0f
    private var joystickDownRawY = 0f
    private var joystickStartWindowX = 0
    private var joystickStartWindowY = 0
    private var joystickMovingWindow = false
    private var joystickInputWarningShown = false

    private val prefs by lazy { getSharedPreferences(NetroControls.PREFS, MODE_PRIVATE) }

    override fun onServiceConnected() {
        super.onServiceConnected()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        NetroProfileStore.ensureInitialized(prefs)
        instance = this
        if (prefs.getBoolean(NetroControls.KEY_OVERLAY, false)) handler.post { showOverlay() }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        // Window-state events identify the foreground app. Avoid WINDOWS_CHANGED:
        // accessibility overlays themselves can emit it and make the utility hide itself.
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val eventPackage = event.packageName?.toString()?.takeIf { it.isNotBlank() } ?: return
        val selectedPackage = prefs.getString("active_minecraft_package", "com.mojang.minecraftpe") ?: "com.mojang.minecraftpe"
        val isGame = eventPackage == selectedPackage
        handler.post {
            gameForeground = isGame
            if (isGame && prefs.getBoolean(NetroControls.KEY_OVERLAY, false) && !overlayAdded) showOverlay()
            if (!isGame) removeUtilityPanel()
        }
    }
    override fun onInterrupt() { releaseJoystick(); removeUtilityPanel() }

    override fun onDestroy() {
        releaseJoystick()
        removeOverlay()
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        handler.post {
            releaseJoystick()
            removeOverlayViewsOnly()
            if (prefs.getBoolean(NetroControls.KEY_OVERLAY, false)) showOverlay()
        }
    }

    fun setOverlayEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(NetroControls.KEY_OVERLAY, enabled).apply()
        handler.post { if (enabled) showOverlay() else removeOverlay() }
    }

    fun refreshHud() {
        handler.post {
            releaseJoystick()
            removeOverlayViewsOnly()
            if (prefs.getBoolean(NetroControls.KEY_OVERLAY, false)) showOverlay()
        }
    }

    fun startCalibration(controlId: String) {
        if (NetroControls.allItems(prefs).none { it.id == controlId }) return
        handler.post { showCalibration(controlId) }
    }

    fun startJoystickCalibration() {
        handler.post { showCalibration("joystick") }
    }

    private fun showOverlay() {
        if (!::windowManager.isInitialized || overlayAdded) return
        controlsVisible = true
        try {
            addLauncherChip()
            addControlButtons()
            if (prefs.getBoolean(NetroProfileStore.KEY_JOYSTICK_ENABLED, true)) addJoystick()
            overlayAdded = true
        } catch (_: Exception) {
            removeOverlayViewsOnly()
            Toast.makeText(this, "Netro HUD tidak dapat ditampilkan pada perangkat ini.", Toast.LENGTH_LONG).show()
        }
    }

    private fun addLauncherChip() {
        val chip = TextView(this).apply {
            text = "N  NETRO"
            textSize = 10f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            background = rounded(0xEE25292E.toInt(), 18)
            setPadding(hudDp(12), hudDp(8), hudDp(12), hudDp(8))
            alpha = hudOpacity()
            contentDescription = uiText("Buka Utilitas Game Netro. Tahan untuk menampilkan atau menyembunyikan HUD.", "Open Netro Game Utility. Long-press to show or hide the HUD.")
            setOnClickListener { toggleUtilityPanel() }
            setOnLongClickListener { toggleControls(); true }
        }
        launcherChip = chip
        val p = overlayParams(hudDp(88), hudDp(38)).apply {
            x = (screenWidth() - hudDp(104)).coerceAtLeast(0)
            y = hudDp(12)
        }
        windowManager.addView(chip, p)
    }

    private fun toggleUtilityPanel() {
        if (!gameForeground) {
            Toast.makeText(this, "Buka Minecraft yang dipilih terlebih dahulu untuk memakai Game Utility.", Toast.LENGTH_LONG).show()
            return
        }
        if (utilityPanel != null) removeUtilityPanel() else addUtilityPanel()
    }

    private fun addUtilityPanel() {
        if (!::windowManager.isInitialized || utilityPanel != null || !gameForeground) return
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(9), dp(10), dp(10))
            background = rounded(0xF225292E.toInt(), 16, 0x66FFFFFF.toInt())
            elevation = dp(8).toFloat()
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val title = TextView(this).apply {
            text = uiText("N  NETRO UTILITAS GAME", "N  NETRO GAME UTILITY")
            textSize = 10f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(title, LinearLayout.LayoutParams(0, dp(30), 1f))
        val close = TextView(this).apply {
            text = "×"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            setOnClickListener { removeUtilityPanel() }
        }
        header.addView(close, LinearLayout.LayoutParams(dp(30), dp(30)))
        panel.addView(header)
        utilityFpsStatus = TextView(this).apply {
            text = fpsStatusText()
            textSize = 9f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFFD6DADE.toInt())
            setPadding(dp(2), dp(2), dp(2), dp(7))
            setOnClickListener { Toast.makeText(this@NetroAccessibilityService, uiText("FPS internal Minecraft tidak tersedia melalui API Android umum. Angka Hz adalah refresh rate layar.", "Minecraft's internal FPS is not exposed by the ordinary Android API. The Hz value is the display refresh rate."), Toast.LENGTH_LONG).show() }
        }
        panel.addView(utilityFpsStatus)
        val utilityControls = NetroControls.allItems(prefs)
        val controlScroll = android.widget.ScrollView(this).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val controlGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        utilityControls.chunked(4).forEach { rowControls ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            rowControls.forEach { control ->
                val button = TextView(this).apply {
                    text = control.shortLabel
                    textSize = 9f
                    typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setTextColor(0xFFFFFFFF.toInt())
                    background = rounded(0xFF424850.toInt(), 9, 0x66777777)
                    contentDescription = uiText(
                        "${control.label}. Ketuk untuk menjalankan target sentuh terkalibrasi; tahan untuk kalibrasi.",
                        "${control.label}. Tap to run the calibrated touch target; long-press to calibrate."
                    )
                    setOnClickListener { dispatchControl(control.id) }
                    setOnLongClickListener { showCalibration(control.id); true }
                }
                row.addView(button, LinearLayout.LayoutParams(0, dp(37), 1f).apply { rightMargin = dp(4); bottomMargin = dp(4) })
            }
            if (rowControls.size < 4) {
                repeat(4 - rowControls.size) { row.addView(View(this), LinearLayout.LayoutParams(0, dp(37), 1f)) }
            }
            controlGrid.addView(row)
        }
        controlScroll.addView(controlGrid)
        panel.addView(controlScroll, LinearLayout.LayoutParams(-1, dp(218)))
        val hint = TextView(this).apply {
            text = uiText(
                "KETUK = JALANKAN  •  TAHAN = KALIBRASI",
                "TAP = RUN  •  HOLD = CALIBRATE"
            )
            textSize = 8f
            setTextColor(0xFFCFD3D8.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(3), 0, 0)
        }
        panel.addView(hint)
        val x = prefs.getInt(NetroControls.KEY_UTILITY_X, dp(12)).coerceIn(0, (screenWidth() - dp(292)).coerceAtLeast(0))
        val y = prefs.getInt(NetroControls.KEY_UTILITY_Y, dp(58)).coerceIn(0, (screenHeight() - dp(220)).coerceAtLeast(0))
        val params = overlayParams(dp(282), -2).apply { this.x = x; this.y = y }
        header.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { utilityDragX = event.rawX; utilityDragY = event.rawY; utilityStartX = params.x; utilityStartY = params.y; true }
                MotionEvent.ACTION_MOVE -> {
                    params.x = (utilityStartX + event.rawX - utilityDragX).toInt().coerceIn(0, (screenWidth() - dp(282)).coerceAtLeast(0))
                    params.y = (utilityStartY + event.rawY - utilityDragY).toInt().coerceIn(0, (screenHeight() - dp(220)).coerceAtLeast(0))
                    try { windowManager.updateViewLayout(panel, params) } catch (_: Exception) { }
                    true
                }
                MotionEvent.ACTION_UP -> { prefs.edit().putInt(NetroControls.KEY_UTILITY_X, params.x).putInt(NetroControls.KEY_UTILITY_Y, params.y).apply(); true }
                else -> true
            }
        }
        try {
            windowManager.addView(panel, params)
            utilityPanel = panel
            utilityPanelParams = params
        } catch (_: Exception) {
            Toast.makeText(this, "Panel Utility tidak dapat dibuka. Pastikan layanan Netro aktif.", Toast.LENGTH_LONG).show()
        }
    }

    private var utilityDragX = 0f
    private var utilityDragY = 0f
    private var utilityStartX = 0
    private var utilityStartY = 0

    private fun uiText(indonesian: String, english: String): String =
        if ((prefs.getString("netro_language", "id") ?: "id") == "en") english else indonesian

    private fun fpsStatusText(): String {
        val refresh = try { windowManager.defaultDisplay.refreshRate } catch (_: Exception) { 0f }
        val refreshLabel = if (refresh > 0f) "${refresh.toInt()} Hz" else "—"
        return uiText(
            "FPS GAME: —  •  REFRESH LAYAR: $refreshLabel",
            "GAME FPS: —  •  DISPLAY REFRESH: $refreshLabel"
        )
    }

    private fun removeUtilityPanel() {
        utilityPanel?.let { try { windowManager.removeView(it) } catch (_: Exception) { } }
        utilityPanel = null
        utilityPanelParams = null
        utilityFpsStatus = null
    }

    private fun addControlButtons() {
        val layout = prefs.getString(NetroProfileStore.KEY_LAYOUT, "classic") ?: "classic"
        val compact = layout == "compact"
        val split = layout == "split"
        val leftHanded = layout == "left_handed"
        val width = hudDp(if (compact) 51 else if (split) 58 else 62)
        val height = hudDp(if (compact) 36 else if (split) 42 else 44)
        val gap = hudDp(if (compact) 5 else 7)
        val columns = if (compact) 4 else 3
        val controls = NetroControls.allItems(prefs)
        val rows = ceil(controls.size.toDouble() / columns).toInt()
        val clusterWidth = columns * width + (columns - 1) * gap
        val clusterHeight = rows * height + (rows - 1) * gap
        val maxX = (screenWidth() - width).coerceAtLeast(0)
        val maxY = (screenHeight() - height).coerceAtLeast(0)

        controls.forEachIndexed { index, control ->
            val col = index % columns
            val row = index / columns
            val defaultX = if (leftHanded) dp(14) + col * (width + gap)
                else screenWidth() - dp(14) - clusterWidth + col * (width + gap)
            val defaultY = if (split) dp(60) + row * (height + gap)
                else screenHeight() - dp(20) - clusterHeight + row * (height + gap)
            val view = TextView(this).apply {
                text = control.shortLabel
                textSize = if (compact) 8f else 9f
                typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(0xFFFFFFFF.toInt())
                background = rounded(0xE825292E.toInt(), 12, 0x99FFFFFF.toInt())
                setPadding(dp(3), dp(2), dp(3), dp(2))
                contentDescription = "${control.label}. Geser untuk memindahkan. Tekan untuk target tersimpan. Tahan untuk kalibrasi."
                setOnClickListener { dispatchControl(control.id) }
            }
            val savedX = prefs.getFloat(NetroControls.positionX(control.id), -1f)
            val savedY = prefs.getFloat(NetroControls.positionY(control.id), -1f)
            val p = overlayParams(width, height).apply {
                x = if (savedX >= 0f) (savedX * maxX).toInt().coerceIn(0, maxX) else defaultX.coerceIn(0, maxX)
                y = if (savedY >= 0f) (savedY * maxY).toInt().coerceIn(0, maxY) else defaultY.coerceIn(0, maxY)
            }
            attachDragHandler(view, control.id, p, maxX, maxY)
            buttonViews[control.id] = view
            buttonParams[control.id] = p
            windowManager.addView(view, p)
            updateButtonAppearance(control.id)
        }
    }

    private fun attachDragHandler(view: TextView, controlId: String, params: WindowManager.LayoutParams, maxX: Int, maxY: Int) {
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        var downTime = 0L
        val threshold = ViewConfiguration.get(this).scaledTouchSlop
        view.setOnTouchListener { touched, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX; downRawY = event.rawY
                    startX = params.x; startY = params.y
                    downTime = System.currentTimeMillis(); dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX; val dy = event.rawY - downRawY
                    if (!dragging && (abs(dx) > threshold || abs(dy) > threshold)) dragging = true
                    if (dragging) {
                        params.x = (startX + dx.toInt()).coerceIn(0, maxX)
                        params.y = (startY + dy.toInt()).coerceIn(0, maxY)
                        try { windowManager.updateViewLayout(touched, params) } catch (_: Exception) { }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        val nx = if (maxX == 0) 0f else params.x.toFloat() / maxX
                        val ny = if (maxY == 0) 0f else params.y.toFloat() / maxY
                        prefs.edit().putFloat(NetroControls.positionX(controlId), nx).putFloat(NetroControls.positionY(controlId), ny).apply()
                        NetroProfileStore.saveCurrent(prefs)
                    } else if (System.currentTimeMillis() - downTime >= ViewConfiguration.getLongPressTimeout()) {
                        showCalibration(controlId)
                    } else touched.performClick()
                    true
                }
                MotionEvent.ACTION_CANCEL -> true
                else -> true
            }
        }
    }

    /**
     * Clears the virtual joystick's local touch state without dispatching a new
     * gesture. This is used for ACTION_CANCEL and service/lifecycle cleanup.
     * Keep joystickMovingWindow unchanged because this method is also called
     * when a long press transitions from steering to moving the HUD panel.
     */
    private fun releaseJoystick() {
        joystickTouching = false
        joystickDesiredX = 0f
        joystickDesiredY = 0f
        joystickView?.setVector(0f, 0f)
    }

    private fun addJoystick() {
        val size = hudDp(when (prefs.getString(NetroProfileStore.KEY_LAYOUT, "classic")) {
            "compact" -> 126
            "split" -> 138
            else -> 154
        })
        val maxX = (screenWidth() - size).coerceAtLeast(0)
        val maxY = (screenHeight() - size).coerceAtLeast(0)
        val leftHanded = prefs.getString(NetroProfileStore.KEY_LAYOUT, "classic") == "left_handed"
        val savedX = prefs.getFloat(NetroProfileStore.KEY_JOYSTICK_POSITION_X, -1f)
        val savedY = prefs.getFloat(NetroProfileStore.KEY_JOYSTICK_POSITION_Y, -1f)
        val defaultX = if (leftHanded) screenWidth() - size - hudDp(18) else hudDp(18)
        val params = overlayParams(size, size).apply {
            x = if (savedX >= 0f) (savedX * maxX).toInt().coerceIn(0, maxX) else defaultX.coerceIn(0, maxX)
            y = if (savedY >= 0f) (savedY * maxY).toInt().coerceIn(0, maxY) else (screenHeight() - size - hudDp(18)).coerceIn(0, maxY)
        }
        val view = VirtualJoystickView().apply { alpha = hudOpacity() }
        view.contentDescription = "Netro virtual joystick. Kalibrasikan pusat joystick Minecraft di launcher. Sentuh untuk bergerak, tahan lalu geser untuk memindahkan panel."
        view.setOnTouchListener { touched, event -> handleJoystickTouch(touched, event, params, maxX, maxY) }
        joystickView = view
        joystickParams = params
        windowManager.addView(view, params)
    }

    private fun handleJoystickTouch(view: View, event: MotionEvent, params: WindowManager.LayoutParams, maxX: Int, maxY: Int): Boolean {
        val threshold = ViewConfiguration.get(this).scaledTouchSlop
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                joystickDownRawX = event.rawX; joystickDownRawY = event.rawY
                joystickStartWindowX = params.x; joystickStartWindowY = params.y
                joystickDragStartedAt = System.currentTimeMillis()
                joystickMovingWindow = false
                joystickTouching = true
                updateJoystickVector(event.x, event.y, view.width, view.height)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - joystickDownRawX
                val dy = event.rawY - joystickDownRawY
                val held = System.currentTimeMillis() - joystickDragStartedAt
                if (!joystickMovingWindow && held >= 500L && (abs(dx) > threshold || abs(dy) > threshold)) {
                    joystickMovingWindow = true
                    joystickTouching = false
                    releaseJoystick()
                }
                if (joystickMovingWindow) {
                    params.x = (joystickStartWindowX + dx.toInt()).coerceIn(0, maxX)
                    params.y = (joystickStartWindowY + dy.toInt()).coerceIn(0, maxY)
                    try { windowManager.updateViewLayout(view, params) } catch (_: Exception) { }
                } else {
                    updateJoystickVector(event.x, event.y, view.width, view.height)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (joystickMovingWindow) {
                    if (event.actionMasked == MotionEvent.ACTION_UP) {
                        val nx = if (maxX == 0) 0f else params.x.toFloat() / maxX
                        val ny = if (maxY == 0) 0f else params.y.toFloat() / maxY
                        prefs.edit().putFloat(NetroProfileStore.KEY_JOYSTICK_POSITION_X, nx)
                            .putFloat(NetroProfileStore.KEY_JOYSTICK_POSITION_Y, ny).apply()
                        NetroProfileStore.saveCurrent(prefs)
                    }
                } else {
                    joystickTouching = false
                    if (event.actionMasked == MotionEvent.ACTION_UP) dispatchJoystickFlick()
                    releaseJoystick()
                }
                joystickMovingWindow = false
                (view as? VirtualJoystickView)?.setVector(0f, 0f)
                return true
            }
        }
        return true
    }

    private fun updateJoystickVector(localX: Float, localY: Float, width: Int, height: Int) {
        val cx = width / 2f; val cy = height / 2f
        val radius = (min(width, height) * 0.34f).coerceAtLeast(1f)
        var vx = (localX - cx) / radius
        var vy = (localY - cy) / radius
        val magnitude = kotlin.math.sqrt(vx * vx + vy * vy)
        if (magnitude > 1f) { vx /= magnitude; vy /= magnitude }
        joystickDesiredX = vx; joystickDesiredY = vy
        joystickView?.setVector(vx, vy)
    }

    private fun joystickEndpoint(): Pair<Float, Float> {
        val nx = prefs.getFloat(NetroProfileStore.KEY_JOYSTICK_TARGET_X, -1f)
        val ny = prefs.getFloat(NetroProfileStore.KEY_JOYSTICK_TARGET_Y, -1f)
        val cx = (nx * screenWidth()).coerceIn(1f, (screenWidth() - 2).toFloat())
        val cy = (ny * screenHeight()).coerceIn(1f, (screenHeight() - 2).toFloat())
        val reach = dp(36).toFloat()
        val ex = (cx + joystickDesiredX * reach).coerceIn(1f, (screenWidth() - 2).toFloat())
        val ey = (cy + joystickDesiredY * reach).coerceIn(1f, (screenHeight() - 2).toFloat())
        return ex to ey
    }

    private fun dispatchJoystickFlick() {
        val tx = prefs.getFloat(NetroProfileStore.KEY_JOYSTICK_TARGET_X, -1f)
        val ty = prefs.getFloat(NetroProfileStore.KEY_JOYSTICK_TARGET_Y, -1f)
        if (tx < 0f || ty < 0f) {
            Toast.makeText(this, "Kalibrasikan pusat joystick Minecraft dari menu Controls Netro terlebih dahulu.", Toast.LENGTH_LONG).show()
            return
        }
        if (Build.VERSION.SDK_INT < 24) {
            Toast.makeText(this, "Virtual joystick memerlukan Android 7.0 atau lebih baru.", Toast.LENGTH_LONG).show()
            return
        }
        val magnitude = kotlin.math.sqrt(joystickDesiredX * joystickDesiredX + joystickDesiredY * joystickDesiredY)
        if (magnitude < 0.12f) return
        val cx = (tx * screenWidth()).coerceIn(1f, (screenWidth() - 2).toFloat())
        val cy = (ty * screenHeight()).coerceIn(1f, (screenHeight() - 2).toFloat())
        val endpoint = joystickEndpoint()
        val path = Path().apply { moveTo(cx, cy); lineTo(endpoint.first, endpoint.second) }
        val duration = (220 + 260 * magnitude).toLong().coerceIn(220L, 480L)
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, duration))
            .build()
        val accepted = dispatchGesture(gesture, null, null)
        if (!accepted) Toast.makeText(this, "Android menolak swipe joystick. Coba kalibrasi ulang.", Toast.LENGTH_SHORT).show()
    }

    private fun dispatchControl(controlId: String) {
        if (Build.VERSION.SDK_INT < 24) {
            Toast.makeText(this, "Kontrol sentuh Netro memerlukan Android 7.0 atau lebih baru.", Toast.LENGTH_LONG).show()
            return
        }
        val x = prefs.getFloat(NetroControls.targetX(controlId), -1f)
        val y = prefs.getFloat(NetroControls.targetY(controlId), -1f)
        if (x < 0f || y < 0f) {
            Toast.makeText(this, "Tahan tombol ${controlId.uppercase()} untuk kalibrasi target di layar game.", Toast.LENGTH_SHORT).show()
            return
        }
        val px = (x * screenWidth()).coerceIn(1f, (screenWidth() - 2).toFloat())
        val py = (y * screenHeight()).coerceIn(1f, (screenHeight() - 2).toFloat())
        val path = Path().apply { moveTo(px, py); lineTo(px, py) }
        val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 85)).build()
        if (!dispatchGesture(gesture, null, null)) Toast.makeText(this, "Android menolak input. Pastikan aksesibilitas Netro aktif.", Toast.LENGTH_SHORT).show()
    }

    private fun showCalibration(controlId: String) {
        if (!::windowManager.isInitialized) return
        removeCalibration()
        val isJoystick = controlId == "joystick"
        val info = if (isJoystick) uiText("TITIK TENGAH JOYSTICK VIRTUAL", "VIRTUAL JOYSTICK CENTER") else NetroControls.allItems(prefs).firstOrNull { it.id == controlId }?.label ?: controlId
        val layer = FrameLayout(this).apply {
            setBackgroundColor(0x880D1117.toInt())
            isClickable = true
            isFocusable = true
        }
        val message = TextView(this).apply {
            text = uiText(
                "KALIBRASI KONTROL NETRO\n\nKetuk titik tengah kontrol ${if (isJoystick) "joystick gerak" else "sentuh"} Minecraft yang tepat:\n$info\n\nKetuk layar untuk menyimpan target.\nTekan Kembali untuk membatalkan.",
                "NETRO CONTROL CALIBRATION\n\nTap the exact center of the Minecraft ${if (isJoystick) "movement joystick" else "touch control"} for:\n$info\n\nTap anywhere to save this target.\nPress Back to cancel."
            )
            textSize = 15f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(dp(24), dp(22), dp(24), dp(22))
            background = rounded(0xEE25292E.toInt(), 20)
            isClickable = false
        }
        layer.addView(message, FrameLayout.LayoutParams(dp(340), -2, Gravity.CENTER))
        layer.setOnKeyListener { _, keyCode, event ->
            if (keyCode == android.view.KeyEvent.KEYCODE_BACK && event.action == android.view.KeyEvent.ACTION_UP) {
                removeCalibration(); true
            } else false
        }
        layer.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                val width = screenWidth().coerceAtLeast(1); val height = screenHeight().coerceAtLeast(1)
                val nx = (event.rawX / width).coerceIn(0f, 1f)
                val ny = (event.rawY / height).coerceIn(0f, 1f)
                val editor = prefs.edit()
                if (isJoystick) {
                    editor.putFloat(NetroProfileStore.KEY_JOYSTICK_TARGET_X, nx)
                        .putFloat(NetroProfileStore.KEY_JOYSTICK_TARGET_Y, ny)
                } else {
                    editor.putFloat(NetroControls.targetX(controlId), nx)
                        .putFloat(NetroControls.targetY(controlId), ny)
                }
                editor.apply()
                NetroProfileStore.saveCurrent(prefs)
                if (!isJoystick) updateButtonAppearance(controlId)
                removeCalibration()
                Toast.makeText(this, "$info berhasil dikalibrasi.", Toast.LENGTH_SHORT).show()
            }
            true
        }
        calibrationLayer = layer
        try {
            windowManager.addView(layer, overlayParams(-1, -1).apply {
                flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            })
            layer.requestFocus()
        } catch (_: Exception) {
            calibrationLayer = null
            Toast.makeText(this, "Mode kalibrasi tidak tersedia.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateButtonAppearance(controlId: String) {
        val view = buttonViews[controlId] ?: return
        val calibrated = prefs.getFloat(NetroControls.targetX(controlId), -1f) >= 0f
        view.alpha = hudOpacity() * if (calibrated) 1f else 0.72f
        view.background = rounded(
            if (calibrated) 0xEE25292E.toInt() else 0xCC555B63.toInt(),
            12,
            if (calibrated) 0xFFB9E2C4.toInt() else 0x99FFFFFF.toInt()
        )
    }

    private fun toggleControls() {
        if (controlsVisible) {
            removeControlViews()
            launcherChip?.text = uiText("N  TAMPILKAN HUD", "N  SHOW HUD")
            controlsVisible = false
        } else {
            controlsVisible = true
            launcherChip?.text = "N  NETRO"
            addControlButtons()
            if (prefs.getBoolean(NetroProfileStore.KEY_JOYSTICK_ENABLED, true)) addJoystick()
        }
    }

    private fun removeControlViews() {
        buttonViews.values.toList().forEach { try { windowManager.removeView(it) } catch (_: Exception) { } }
        buttonViews.clear(); buttonParams.clear()
        joystickView?.let { try { windowManager.removeView(it) } catch (_: Exception) { } }
        joystickView = null; joystickParams = null
    }

    private fun removeCalibration() {
        calibrationLayer?.let { try { windowManager.removeView(it) } catch (_: Exception) { } }
        calibrationLayer = null
    }

    private fun removeOverlay() {
        releaseJoystick()
        removeCalibration()
        removeOverlayViewsOnly()
    }

    private fun removeOverlayViewsOnly() {
        removeUtilityPanel()
        removeControlViews()
        launcherChip?.let { try { windowManager.removeView(it) } catch (_: Exception) { } }
        launcherChip = null
        overlayAdded = false
    }

    private fun overlayParams(width: Int, height: Int): WindowManager.LayoutParams = WindowManager.LayoutParams(
        width,
        height,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START }

    private fun screenWidth(): Int = resources.displayMetrics.widthPixels
    private fun screenHeight(): Int = resources.displayMetrics.heightPixels
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun hudScale(): Float = prefs.getFloat(NetroControls.KEY_HUD_SCALE, 1f).coerceIn(0.72f, 1.15f)
    private fun hudOpacity(): Float = prefs.getFloat(NetroControls.KEY_HUD_OPACITY, 0.90f).coerceIn(0.35f, 1f)
    private fun hudDp(value: Int): Int = (dp(value) * hudScale()).toInt().coerceAtLeast(dp(1))

    private fun rounded(color: Int, radius: Int, stroke: Int? = null): GradientDrawable = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    private inner class VirtualJoystickView : View(this@NetroAccessibilityService) {
        private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x7725292E; style = Paint.Style.FILL }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = dp(2).toFloat() }
        private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xEE25292E.toInt(); style = Paint.Style.FILL }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textSize = dp(9).toFloat(); typeface = Typeface.create("sans-serif-black", Typeface.BOLD); textAlign = Paint.Align.CENTER }
        private var vx = 0f
        private var vy = 0f

        fun setVector(x: Float, y: Float) { vx = x; vy = y; invalidate() }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f; val cy = height / 2f
            val outer = min(width, height) * 0.45f
            val thumb = min(width, height) * 0.18f
            canvas.drawCircle(cx, cy, outer, basePaint)
            canvas.drawCircle(cx, cy, outer, ringPaint)
            canvas.drawCircle(cx + vx * outer * 0.62f, cy + vy * outer * 0.62f, thumb, thumbPaint)
            canvas.drawText("NETRO", cx, height - dp(5).toFloat(), textPaint)
        }
    }
}
