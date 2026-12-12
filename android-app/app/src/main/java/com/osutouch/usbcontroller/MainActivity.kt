package com.osutouch.usbcontroller

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView

/**
 * Single-activity app with two modes:
 *  - setup: connection status, bindings, START, settings (presets + pickers)
 *  - controller: full-screen [TouchSurfaceView] + subtle indicators + EXIT
 *
 * The USB/adb connection runs in the background for the lifetime of the
 * activity so the setup screen already shows a live connection before START.
 */
class MainActivity : Activity() {

    private lateinit var settingsStore: SettingsStore
    private lateinit var client: AdbConnectionClient
    private lateinit var touchSurface: TouchSurfaceView

    private lateinit var setupRoot: ScrollView
    private lateinit var controllerRoot: FrameLayout
    private lateinit var statusText: TextView
    private lateinit var rttText: TextView
    private lateinit var latStatsText: TextView
    private lateinit var bindingText: TextView
    private lateinit var controllerStatus: TextView
    private lateinit var controllerRtt: TextView
    private lateinit var slot1Indicator: TextView
    private lateinit var slot2Indicator: TextView
    private lateinit var settingsPanel: LinearLayout
    private lateinit var primarySpinner: Spinner
    private lateinit var secondarySpinner: Spinner

    @Volatile private var controllerActive = false
    private var suppressSpinnerEvents = false

    private val connectionListener = object : AdbConnectionClient.Listener {
        override fun onConnectionChanged(connected: Boolean) {
            runOnUiThread {
                if (connected) {
                    statusText.text = "Connection: connected (USB / adb reverse)"
                    statusText.setTextColor(GREEN)
                    controllerStatus.text = "● USB connected"
                    controllerStatus.setTextColor(GREEN)
                } else {
                    // The companion drops its keys on EOF; drop our slot state
                    // too so a still-held finger does not sit in a phantom state.
                    touchSurface.tracker.clearSilently()
                    refreshSlotIndicators()
                    statusText.text = "Connection: searching… (run the companion; check `adb reverse tcp:27183 tcp:27183`)"
                    statusText.setTextColor(AMBER)
                    rttText.text = "USB round-trip: —"
                    latStatsText.text = "RTT distribution: —"
                    controllerStatus.text = "○ USB disconnected — keys released"
                    controllerStatus.setTextColor(AMBER)
                    controllerRtt.text = "USB RTT —"
                }
            }
        }

        override fun onLatencyUpdated(rttMs: Double) {
            // PINGs fire every 500 ms, so updating a few TextViews here is cheap.
            runOnUiThread {
                rttText.text = "USB round-trip: %.1f ms (PING/PONG over adb reverse)".format(rttMs)
                controllerRtt.text = "USB RTT %.1f ms".format(rttMs)
                latStatsText.text = client.latencyStats.snapshot().summary()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        settingsStore = SettingsStore(this)

        setupRoot = findViewById(R.id.setupRoot)
        controllerRoot = findViewById(R.id.controllerRoot)
        statusText = findViewById(R.id.statusText)
        rttText = findViewById(R.id.rttText)
        latStatsText = findViewById(R.id.latStatsText)
        bindingText = findViewById(R.id.bindingText)
        controllerStatus = findViewById(R.id.controllerStatus)
        controllerRtt = findViewById(R.id.controllerRtt)
        slot1Indicator = findViewById(R.id.slot1Indicator)
        slot2Indicator = findViewById(R.id.slot2Indicator)
        settingsPanel = findViewById(R.id.settingsPanel)
        primarySpinner = findViewById(R.id.primarySpinner)
        secondarySpinner = findViewById(R.id.secondarySpinner)
        touchSurface = findViewById(R.id.touchSurface)

        touchSurface.eventSink = { type, pointerId, slot, timestampNs ->
            when (type) {
                Protocol.TYPE_DOWN -> client.sendDown(pointerId, slot, timestampNs)
                Protocol.TYPE_UP -> client.sendUp(pointerId, slot, timestampNs)
            }
            // Touch dispatch already runs on the UI thread.
            refreshSlotIndicators()
        }

        client = AdbConnectionClient(connectionListener)
        client.setBindings(settingsStore.primaryVk, settingsStore.secondaryVk)
        client.start()

        setupSpinners()
        setupButtons()
        refreshBindingText()
        refreshSlotIndicators()
    }

    // ------------------------------------------------------------------ UI

    private fun setupSpinners() {
        val labels = KeyCatalog.OPTIONS.map { it.label }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, labels).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        primarySpinner.adapter = adapter
        secondarySpinner.adapter = adapter
        suppressSpinnerEvents = true
        primarySpinner.setSelection(KeyCatalog.indexForVk(settingsStore.primaryVk))
        secondarySpinner.setSelection(KeyCatalog.indexForVk(settingsStore.secondaryVk))
        suppressSpinnerEvents = false

        primarySpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>, view: View?, position: Int, id: Long) {
                if (suppressSpinnerEvents) return
                settingsStore.primaryVk = KeyCatalog.OPTIONS[position].vkCode
                applyBindingsToClient()
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>) = Unit
        }
        secondarySpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>, view: View?, position: Int, id: Long) {
                if (suppressSpinnerEvents) return
                settingsStore.secondaryVk = KeyCatalog.OPTIONS[position].vkCode
                applyBindingsToClient()
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>) = Unit
        }
    }

    private fun setupButtons() {
        findViewById<Button>(R.id.startButton).setOnClickListener { enterControllerMode() }
        findViewById<Button>(R.id.exitButton).setOnClickListener { exitControllerMode() }
        findViewById<Button>(R.id.settingsButton).setOnClickListener {
            settingsPanel.visibility =
                if (settingsPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        findViewById<Button>(R.id.presetDFButton).setOnClickListener {
            settingsStore.primaryVk = KeyCatalog.VK_D
            settingsStore.secondaryVk = KeyCatalog.VK_F
            syncSpinnersToSettings()
            applyBindingsToClient()
        }
        findViewById<Button>(R.id.presetZXButton).setOnClickListener {
            settingsStore.primaryVk = KeyCatalog.VK_Z
            settingsStore.secondaryVk = KeyCatalog.VK_X
            syncSpinnersToSettings()
            applyBindingsToClient()
        }
        findViewById<Button>(R.id.swapButton).setOnClickListener {
            settingsStore.swapPrimarySecondary()
            syncSpinnersToSettings()
            applyBindingsToClient()
        }
        findViewById<Button>(R.id.resetButton).setOnClickListener {
            settingsStore.resetToDefaults()
            syncSpinnersToSettings()
            applyBindingsToClient()
        }
    }

    private fun syncSpinnersToSettings() {
        suppressSpinnerEvents = true
        primarySpinner.setSelection(KeyCatalog.indexForVk(settingsStore.primaryVk))
        secondarySpinner.setSelection(KeyCatalog.indexForVk(settingsStore.secondaryVk))
        suppressSpinnerEvents = false
    }

    private fun applyBindingsToClient() {
        client.setBindings(settingsStore.primaryVk, settingsStore.secondaryVk)
        refreshBindingText()
        refreshSlotIndicators()
    }

    private fun refreshBindingText() {
        bindingText.text = "Key 1: ${KeyCatalog.labelForVk(settingsStore.primaryVk)}    " +
            "Key 2: ${KeyCatalog.labelForVk(settingsStore.secondaryVk)}"
    }

    private fun refreshSlotIndicators() {
        if (!::touchSurface.isInitialized) return
        val pressed = touchSurface.tracker.pressedSlots()
        slot1Indicator.text = "1 · ${KeyCatalog.labelForVk(settingsStore.primaryVk)}"
        slot2Indicator.text = "2 · ${KeyCatalog.labelForVk(settingsStore.secondaryVk)}"
        slot1Indicator.setBackgroundColor(if (pressed[0]) PRESSED_COLOR else IDLE_COLOR)
        slot2Indicator.setBackgroundColor(if (pressed[1]) PRESSED_COLOR else IDLE_COLOR)
    }

    // ------------------------------------------------------------ mode switch

    private fun enterControllerMode() {
        controllerActive = true
        touchSurface.tracker.clearSilently()
        setupRoot.visibility = View.GONE
        controllerRoot.visibility = View.VISIBLE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyImmersiveMode()
        refreshSlotIndicators()
    }

    private fun exitControllerMode() {
        if (!controllerActive) return
        controllerActive = false
        // Release every held key first, then tell the companion explicitly.
        touchSurface.releaseAllSlots()
        client.sendReleaseAll()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        exitImmersiveMode()
        controllerRoot.visibility = View.GONE
        setupRoot.visibility = View.VISIBLE
        refreshSlotIndicators()
    }

    @Suppress("DEPRECATION")
    private fun applyImmersiveMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.systemBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        }
    }

    @Suppress("DEPRECATION")
    private fun exitImmersiveMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.show(WindowInsets.Type.systemBars())
        } else {
            window.decorView.systemUiVisibility = 0
        }
    }

    // --------------------------------------------------------------- lifecycle

    override fun onBackPressed() {
        if (controllerActive) {
            exitControllerMode()
        } else {
            super.onBackPressed()
        }
    }

    override fun onPause() {
        super.onPause()
        // Never leave the game with a stuck key: drop slots + tell companion.
        if (::touchSurface.isInitialized) {
            touchSurface.releaseAllSlots()
            if (::client.isInitialized) client.sendReleaseAll()
            refreshSlotIndicators()
        }
        if (controllerActive) {
            // Stay in controller mode visually, but held keys are already up.
            // Re-apply immersive mode when we return (onResume).
        }
    }

    override fun onResume() {
        super.onResume()
        if (controllerActive) applyImmersiveMode()
    }

    override fun onDestroy() {
        if (::touchSurface.isInitialized) touchSurface.releaseAllSlots()
        if (::client.isInitialized) {
            client.sendReleaseAll()
            client.stop()
        }
        super.onDestroy()
    }

    companion object {
        private const val GREEN = 0xFFA5D6A7.toInt()
        private const val AMBER = 0xFFFFB74D.toInt()
        private const val PRESSED_COLOR = 0xFF2E7D32.toInt()
        private const val IDLE_COLOR = 0xFF333333.toInt()
    }
}
