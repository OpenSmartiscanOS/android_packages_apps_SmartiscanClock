/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.clock

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.provider.Settings
import android.os.Looper
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.window.OnBackInvokedDispatcher
import org.smartiscan.clock.data.ClockPrefs
import org.smartiscan.clock.pages.AlarmPage
import org.smartiscan.clock.pages.StopwatchPage
import org.smartiscan.clock.pages.TimerPage
import org.smartiscan.clock.pages.WorldClockPage
import org.smartiscan.clock.ui.ClockTabBar
import org.smartiscan.sdk.theme.ThemeInfo
import org.smartiscan.sdk.theme.ThemeManager

class ClockActivity : Activity() {
    private lateinit var pageHost: FrameLayout
    private lateinit var tabBar: ClockTabBar
    private lateinit var worldPage: WorldClockPage
    private lateinit var alarmPage: AlarmPage
    private lateinit var stopwatchPage: StopwatchPage
    private lateinit var timerPage: TimerPage

    private var currentTab = TAB_ALARM
    private val main = Handler(Looper.getMainLooper())
    private val themeListener = ThemeManager.ThemeListener { _: ThemeInfo ->
        main.post { refreshAllThemes() }
    }

    private val ticker = object : Runnable {
        override fun run() {
            when (currentTab) {
                TAB_WORLD -> worldPage.tick()
                TAB_ALARM -> alarmPage.tick()
                TAB_STOPWATCH -> stopwatchPage.tick()
                TAB_TIMER -> timerPage.tick()
            }
            val delay = when {
                currentTab == TAB_STOPWATCH && stopwatchPage.isRunning() -> 33L
                currentTab == TAB_TIMER && timerPage.isRunning() -> 100L
                currentTab == TAB_WORLD && !ClockPrefs.isSecondHandSynced(this@ClockActivity) -> 100L
                else -> 500L
            }
            main.postDelayed(this, delay)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            fitsSystemWindows = false
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                val gestures = Settings.Secure.getInt(contentResolver, "navigation_mode", 0) == 2
                v.setPadding(0, bars.top, 0, if (gestures) 0 else bars.bottom)
                insets
            }
        }
        pageHost = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }
        worldPage = WorldClockPage(this)
        alarmPage = AlarmPage(this)
        stopwatchPage = StopwatchPage(this)
        timerPage = TimerPage(this)

        pageHost.addView(worldPage)
        pageHost.addView(alarmPage)
        pageHost.addView(stopwatchPage)
        pageHost.addView(timerPage)

        tabBar = ClockTabBar(this) { idx -> selectTab(idx) }

        root.addView(pageHost)
        root.addView(tabBar)
        setContentView(root)

        val initialTab = resolveTabFromIntent(intent) ?: ClockPrefs.getLastTab(this)
        selectTab(initialTab)
        handleExtraTimerStart(intent)

        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
            when {
                currentTab == TAB_ALARM && alarmPage.isEditing() -> alarmPage.exitEditMode()
                currentTab == TAB_WORLD && worldPage.isEditing() -> worldPage.exitEditMode()
                else -> finish()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        resolveTabFromIntent(intent)?.let { selectTab(it) }
        handleExtraTimerStart(intent)
    }

    override fun onStart() {
        super.onStart()
        ThemeManager.from(this).addListener(mainExecutor, themeListener)
    }

    override fun onResume() {
        super.onResume()
        worldPage.reload()
        alarmPage.reload()
        timerPage.reload()
        stopwatchPage.tick()
        main.removeCallbacks(ticker)
        main.post(ticker)
    }

    override fun onPause() {
        main.removeCallbacks(ticker)
        super.onPause()
    }

    override fun onStop() {
        ThemeManager.from(this).removeListener(themeListener)
        super.onStop()
    }

    private fun resolveTabFromIntent(i: Intent?): Int? {
        if (i == null) return null
        val t = i.getIntExtra(EXTRA_TAB, -1)
        return if (t in 0..3) t else null
    }

    private fun handleExtraTimerStart(i: Intent?) {
        val sec = i?.getLongExtra(EXTRA_START_TIMER_SEC, 0L) ?: 0L
        if (sec > 0L) {
            selectTab(TAB_TIMER)
            timerPage.startFromIntent(sec)
            i?.removeExtra(EXTRA_START_TIMER_SEC)
        }
    }

    fun selectTab(index: Int) {
        val idx = index.coerceIn(0, 3)
        currentTab = idx
        ClockPrefs.setLastTab(this, idx)
        worldPage.visibility = if (idx == TAB_WORLD) View.VISIBLE else View.GONE
        alarmPage.visibility = if (idx == TAB_ALARM) View.VISIBLE else View.GONE
        stopwatchPage.visibility = if (idx == TAB_STOPWATCH) View.VISIBLE else View.GONE
        timerPage.visibility = if (idx == TAB_TIMER) View.VISIBLE else View.GONE
        tabBar.select(idx)
        main.removeCallbacks(ticker)
        main.post(ticker)
    }

    private fun refreshAllThemes() {
        tabBar.refreshTheme()
        worldPage.refreshTheme()
        alarmPage.refreshTheme()
        stopwatchPage.refreshTheme()
        timerPage.refreshTheme()
    }

    companion object {
        const val TAB_WORLD = 0
        const val TAB_ALARM = 1
        const val TAB_STOPWATCH = 2
        const val TAB_TIMER = 3

        const val EXTRA_TAB = "extra_tab"
        const val EXTRA_START_TIMER_SEC = "extra_start_timer_sec"
    }
}
