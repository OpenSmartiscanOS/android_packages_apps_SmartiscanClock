/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.clock

import android.app.Application
import org.smartiscan.clock.alarm.AlarmScheduler

class ClockApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AlarmScheduler.ensureChannels(this)
        AlarmScheduler.scheduleNextAlarm(this)
    }
}
