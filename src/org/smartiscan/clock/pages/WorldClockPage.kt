/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.clock.pages

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.RelativeLayout
import android.widget.TextView
import org.smartiscan.clock.CityPickerActivity
import org.smartiscan.clock.ClockActivity
import org.smartiscan.clock.R
import org.smartiscan.clock.data.ClockPrefs
import org.smartiscan.clock.data.ClockStore
import org.smartiscan.clock.data.WeatherReader
import org.smartiscan.clock.data.WeatherSnapshot
import org.smartiscan.clock.data.WorldClockEntry
import org.smartiscan.clock.ui.AnalogClockView
import org.smartiscan.clock.ui.ClockArt
import org.smartiscan.clock.ui.ClockBackground
import org.smartiscan.clock.ui.ClockHeaderBar
import org.smartiscan.clock.ui.SmallWorldClockView
import org.smartiscan.ui.Design
import org.smartiscan.ui.Fonts
import org.smartiscan.ui.app.MenuDialog
import org.smartiscan.ui.widget.TipToast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import kotlin.math.floor
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

class WorldClockPage(private val activity: ClockActivity) : LinearLayout(activity) {
    private val header = ClockHeaderBar(activity)
    private val dialBox: RelativeLayout
    private val dial = AnalogClockView(activity).apply { mode = AnalogClockView.Mode.WORLD_CLOCK }
    private val labelCol: LinearLayout
    private val titleText: TextView
    private val subInfoText: TextView
    private val divider: View
    private val listView: ListView

    private var entries: MutableList<WorldClockEntry> = ArrayList()
    private var weather: WeatherSnapshot? = null
    private var editMode = false
    private val selectedIds = LinkedHashSet<Long>()
    private val adapter = WorldAdapter()

    init {
        orientation = VERTICAL
        ClockBackground.apply(this)
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)

        header.setTitle(R.string.tab_world_clock)
        addView(header)

        dialBox = RelativeLayout(activity).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, Design.px(activity, 1227.5f))
        }
        dial.layoutParams = RelativeLayout.LayoutParams(
            Design.px(activity, 1000f),
            Design.px(activity, 1090f),
        ).apply {
            addRule(RelativeLayout.CENTER_HORIZONTAL)
            topMargin = Design.px(activity, 92f)
        }
        dialBox.addView(dial)

        labelCol = LinearLayout(activity).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = RelativeLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT,
            ).apply {
                addRule(RelativeLayout.CENTER_HORIZONTAL)
                addRule(RelativeLayout.ALIGN_PARENT_TOP)
                topMargin = Design.px(activity, 1027.5f)
            }
        }
        titleText = TextView(activity).apply {
            setText(R.string.local_time)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(activity, 45f))
            setTextColor(0xB3000000.toInt())
            typeface = Fonts.typeface(activity, Fonts.WEIGHT_BOLD)
            gravity = Gravity.CENTER
            isSingleLine = true
        }
        subInfoText = TextView(activity).apply {
            typeface = Fonts.typeface(activity, Fonts.WEIGHT_REGULAR)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(activity, 30f))
            setTextColor(0x66000000)
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = Design.px(activity, 10f)
            }
        }
        labelCol.addView(titleText)
        labelCol.addView(subInfoText)
        dialBox.addView(labelCol)
        addView(dialBox)

        divider = View(activity).apply {
            setBackgroundColor(0xFFE6E6E6.toInt())
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, Design.px(activity, 1.5f).coerceAtLeast(1))
        }
        addView(divider)

        listView = WorldSortListView(activity).apply {
            divider = null
            dividerHeight = 0
            setSelector(android.R.color.transparent)
            val footer = LinearLayout(activity).apply {
                orientation = VERTICAL
                layoutParams = android.widget.AbsListView.LayoutParams(
                    LayoutParams.MATCH_PARENT,
                    Design.px(activity, 738.3f),
                )
                addView(View(activity).apply {
                    setBackgroundColor(0xFFE6E6E6.toInt())
                    layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, Design.px(activity, 1.5f).coerceAtLeast(1))
                })
            }
            addFooterView(footer, null, false)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = -this@WorldClockPage.divider.layoutParams.height
            }
            adapter = this@WorldClockPage.adapter
        }
        addView(listView)

        reload()
    }

    fun isEditing(): Boolean = editMode

    fun exitEditMode() {
        if (!editMode) return
        editMode = false
        selectedIds.clear()
        updateLayoutState()
        adapter.notifyDataSetChanged()
    }

    fun reload() {
        entries = ClockStore.get(activity).getWorldClocks().toMutableList()
        weather = WeatherReader.queryCurrent(activity)
        if (entries.isEmpty() && editMode) {
            editMode = false
            selectedIds.clear()
        } else {
            val valid = entries.map { it.id }.toHashSet()
            selectedIds.retainAll(valid)
        }
        updateLayoutState()
        adapter.notifyDataSetChanged()
        tick()
    }

    fun tick() {
        val localCal = Calendar.getInstance()
        val syncSec = ClockPrefs.isSecondHandSynced(activity)
        dial.setFromCalendar(localCal, smoothSecond = !syncSec)

        val dateFmt = SimpleDateFormat("MM.dd EEEE", Locale.getDefault())
        val base = dateFmt.format(Date(localCal.timeInMillis))
        val w = weather
        val cond = w?.conditionText(activity) ?: ""
        subInfoText.text = if (w != null && cond.isNotEmpty()) "$base  |  $cond ${w.tempC}°C" else base

        if (entries.isNotEmpty()) {
            val first = listView.firstVisiblePosition
            for (i in 0 until listView.childCount) {
                val pos = first + i
                val row = listView.getChildAt(i) as? WorldRowView
                if (row != null && pos in entries.indices) row.updateClock(entries[pos], editMode)
            }
        }
    }

    fun refreshTheme() {
        updateHeaderButtons()
        dial.invalidate()
        adapter.notifyDataSetChanged()
    }

    private fun updateLayoutState() {
        val hasItems = entries.isNotEmpty()
        val boxH = Design.px(activity, if (editMode) 635f else 1227.5f)
        if (dialBox.layoutParams.height != boxH) {
            dialBox.layoutParams = (dialBox.layoutParams as LayoutParams).apply { height = boxH }
        }
        val dialLp = dial.layoutParams as RelativeLayout.LayoutParams
        val labelLp = labelCol.layoutParams as RelativeLayout.LayoutParams
        if (editMode) {
            dial.dialScale = 0.5f
            dialLp.topMargin = Design.px(activity, -302.5f)
            labelLp.topMargin = Design.px(activity, 470f)
            titleText.setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(activity, 38f))
            subInfoText.setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(activity, 25.5f))
        } else {
            dial.dialScale = 1.0f
            dialLp.topMargin = Design.px(activity, 92f)
            labelLp.topMargin = Design.px(activity, 1027.5f)
            titleText.setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(activity, 45f))
            subInfoText.setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(activity, 30f))
        }
        dial.layoutParams = dialLp
        labelCol.layoutParams = labelLp
        divider.visibility = if (hasItems) VISIBLE else GONE
        listView.visibility = if (hasItems) VISIBLE else GONE
        updateHeaderButtons()
    }

    private fun updateHeaderButtons() {
        if (editMode) {
            header.setIconButton(header.leftBtn, "app.clock.ic.cancel", "✕", 0xFF666666.toInt())
            header.leftBtn.setOnClickListener { exitEditMode() }
            val hasSel = selectedIds.isNotEmpty()
            header.setIconButton(
                header.rightBtn,
                "app.clock.ic.delete",
                "🗑",
                if (hasSel) 0xFFD5544B.toInt() else 0x44D5544B,
                if (hasSel) 0x1AD5544B else 0x0AD5544B,
            )
            header.rightBtn.isEnabled = hasSel
            header.rightBtn.setOnClickListener { confirmDeleteSelected() }
        } else {
            if (entries.isNotEmpty()) {
                header.setIconButton(header.leftBtn, "app.clock.ic.edit", "☰")
                header.leftBtn.setOnClickListener {
                    editMode = true
                    selectedIds.clear()
                    updateLayoutState()
                    adapter.notifyDataSetChanged()
                }
            } else {
                header.leftBtn.visibility = GONE
            }
            header.setIconButton(header.rightBtn, "app.clock.ic.add", "+")
            header.rightBtn.isEnabled = true
            header.rightBtn.setOnClickListener {
                if (entries.size >= WorldClockEntry.MAX_CITIES) {
                    TipToast.makeText(activity, activity.getString(R.string.city_count_over_limit), TipToast.DURATION_SHORT, TipToast.STYLE_STANDARD).show(activity)
                } else {
                    activity.startActivity(Intent(activity, CityPickerActivity::class.java))
                }
            }
        }
    }

    private fun confirmDeleteSelected() {
        if (selectedIds.isEmpty()) return
        val ids = selectedIds.toList()
        val dlg = MenuDialog(activity)
        dlg.setTitle(activity.getString(R.string.delete_cities_title))
        dlg.setPositiveButton(activity.getString(R.string.confirm_delete)) {
            dlg.dismiss()
            ClockStore.get(activity).deleteWorldClocks(ids)
            editMode = false
            selectedIds.clear()
            reload()
        }
        dlg.show()
    }

    private fun moveEntry(from: Int, to: Int) {
        if (from == to || from !in entries.indices || to !in entries.indices) return
        val entry = entries.removeAt(from)
        entries.add(to, entry)
        ClockStore.get(activity).saveWorldClockOrder(entries)
        adapter.notifyDataSetChanged()
    }

    private inner class WorldSortListView(context: Context) : ListView(context) {
        private var dragRow: WorldRowView? = null
        private var dragPosition = -1
        private var dragTargetPosition = -1
        private var dragDownRawY = 0f

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (editMode) {
                        val pos = pointToPosition(ev.x.toInt(), ev.y.toInt())
                        val childIndex = pos - firstVisiblePosition
                        val row = if (childIndex >= 0) getChildAt(childIndex) as? WorldRowView else null
                        if (row != null && row.isDragHandleHit(ev.x - row.left, ev.y - row.top)) {
                            dragRow = row
                            dragPosition = pos
                            dragTargetPosition = pos
                            dragDownRawY = ev.rawY
                            row.setDragVisual(true)
                            return true
                        }
                    }
                }
                MotionEvent.ACTION_MOVE -> if (dragRow != null) return true
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragRow != null) return true
            }
            return super.onInterceptTouchEvent(ev)
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            val row = dragRow ?: return super.onTouchEvent(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> return true
                MotionEvent.ACTION_MOVE -> {
                    row.translationY = ev.rawY - dragDownRawY
                    dragTargetPosition = dropPosition(ev.y)
                    applyShuffleOffsets(row)
                    autoScrollIfNeeded(ev.y)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val from = dragPosition
                    val target = if (ev.actionMasked == MotionEvent.ACTION_UP) dropPosition(ev.y) else from
                    row.setDragVisual(false)
                    clearShuffleOffsets()
                    dragRow = null
                    dragPosition = -1
                    dragTargetPosition = -1
                    if (target != from) moveEntry(from, target)
                    return true
                }
            }
            return true
        }

        private fun applyShuffleOffsets(dragged: WorldRowView) {
            val height = dragged.height
            if (height <= 0 || dragPosition < 0 || dragTargetPosition < 0) return
            for (i in 0 until childCount) {
                val child = getChildAt(i) as? WorldRowView ?: continue
                if (child === dragged) continue
                val pos = firstVisiblePosition + i
                val offset = when {
                    dragPosition < dragTargetPosition && pos in (dragPosition + 1)..dragTargetPosition -> -height.toFloat()
                    dragPosition > dragTargetPosition && pos in dragTargetPosition until dragPosition -> height.toFloat()
                    else -> 0f
                }
                if (kotlin.math.abs(child.translationY - offset) > 0.5f) {
                    child.animate().translationY(offset).setDuration(120L).start()
                }
            }
        }

        private fun clearShuffleOffsets() {
            for (i in 0 until childCount) {
                val child = getChildAt(i) as? WorldRowView ?: continue
                child.animate().cancel()
                child.translationY = 0f
            }
        }

        private fun dropPosition(y: Float): Int {
            val count = adapter?.count ?: return dragPosition
            if (count <= 0) return dragPosition
            val firstChild = getChildAt(0) ?: return dragPosition
            val rowHeight = firstChild.height
            if (rowHeight <= 0) return dragPosition
            return (firstVisiblePosition + floor((y - firstChild.top) / rowHeight).toInt()).coerceIn(0, count - 1)
        }

        private fun autoScrollIfNeeded(y: Float) {
            val edge = height * 0.18f
            val step = ((dragRow?.height ?: 0) * 0.75f).toInt().coerceAtLeast(1)
            if (y < edge) {
                smoothScrollBy(-step, 100)
            } else if (y > height - edge) {
                smoothScrollBy(step, 100)
            }
        }
    }

    private inner class WorldAdapter : BaseAdapter() {
        override fun getCount(): Int = entries.size
        override fun getItem(pos: Int): WorldClockEntry = entries[pos]
        override fun getItemId(pos: Int): Long = entries[pos].id

        override fun getView(pos: Int, convertView: View?, parent: ViewGroup): View {
            val row = (convertView as? WorldRowView) ?: WorldRowView(activity)
            val entry = entries[pos]
            val checked = selectedIds.contains(entry.id)
            row.bind(
                entry = entry,
                editMode = editMode,
                checked = checked,
                onClick = {
                    if (editMode) {
                        if (selectedIds.contains(entry.id)) selectedIds.remove(entry.id) else selectedIds.add(entry.id)
                        updateHeaderButtons()
                        notifyDataSetChanged()
                    }
                },
            )
            return row
        }
    }

    private class WorldRowView(context: Context) : RelativeLayout(context) {
        private val checkIcon: ImageView
        private val cityText: TextView
        private val smallDial: SmallWorldClockView
        private val rightCol: LinearLayout
        private val timeText: TextView
        private val amPmText: TextView
        private val subRow: RelativeLayout
        private val dayText: TextView
        private val relDiffText: TextView
        private val dragIcon: ImageView

        private var editModeActive = false

        init {
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), ColorDrawable(0x08000000))
                addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
            }
            minimumHeight = Design.px(context, 150f)

            checkIcon = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LayoutParams(Design.px(context, 113.3f), Design.px(context, 113.3f)).apply {
                    addRule(ALIGN_PARENT_START)
                    addRule(CENTER_VERTICAL)
                    marginStart = Design.px(context, 17f)
                }
                visibility = GONE
            }
            addView(checkIcon)

            cityText = TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 45f))
                setTextColor(0xB3000000.toInt())
                typeface = Fonts.typeface(context, Fonts.WEIGHT_BOLD)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                setMaxEms(6)
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    addRule(ALIGN_PARENT_START)
                    addRule(CENTER_VERTICAL)
                    marginStart = Design.px(context, 47f)
                }
            }
            addView(cityText)

            smallDial = SmallWorldClockView(context).apply {
                translationX = -Design.pxF(context, 7f)
                layoutParams = LayoutParams(Design.px(context, 150f), Design.px(context, 150f)).apply {
                    addRule(CENTER_IN_PARENT)
                }
            }
            addView(smallDial)

            dragIcon = ImageView(context).apply {
                id = View.generateViewId()
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                layoutParams = LayoutParams(Design.px(context, 75f), Design.px(context, 75f)).apply {
                    addRule(ALIGN_PARENT_END)
                    addRule(CENTER_VERTICAL)
                }
                visibility = GONE
            }
            addView(dragIcon)

            rightCol = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.END
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    addRule(ALIGN_PARENT_END)
                    addRule(CENTER_VERTICAL)
                    marginEnd = Design.px(context, 48f)
                }
            }

            val timeRow = RelativeLayout(context).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            timeText = TextView(context).apply {
                id = View.generateViewId()
                setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 50f))
                typeface = Fonts.typeface(context, Fonts.WEIGHT_BOLD)
                layoutParams = RelativeLayout.LayoutParams(
                    RelativeLayout.LayoutParams.WRAP_CONTENT,
                    RelativeLayout.LayoutParams.WRAP_CONTENT,
                ).apply { addRule(RelativeLayout.ALIGN_PARENT_TOP) }
            }
            amPmText = TextView(context).apply {
                id = View.generateViewId()
                setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 30f))
                typeface = Fonts.typeface(context, Fonts.WEIGHT_BOLD)
                setPadding(Design.px(context, 10f), 0, 0, 0)
                layoutParams = RelativeLayout.LayoutParams(
                    RelativeLayout.LayoutParams.WRAP_CONTENT,
                    RelativeLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    addRule(RelativeLayout.END_OF, timeText.id)
                    addRule(RelativeLayout.ALIGN_TOP, timeText.id)
                    topMargin = Design.px(context, 7.5f)
                }
            }
            timeRow.addView(timeText)
            timeRow.addView(amPmText)
            rightCol.addView(timeRow)

            subRow = RelativeLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = Design.px(context, 2.5f) }
            }
            dayText = TextView(context).apply {
                id = View.generateViewId()
                typeface = Fonts.typeface(context, Fonts.WEIGHT_REGULAR)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 30f))
                setTextColor(0x66000000)
                layoutParams = RelativeLayout.LayoutParams(
                    RelativeLayout.LayoutParams.WRAP_CONTENT,
                    RelativeLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            val shortLine = View(context).apply {
                id = View.generateViewId()
                setBackgroundColor(0x1A000000)
                layoutParams = RelativeLayout.LayoutParams(
                    Design.px(context, 1.7f).coerceAtLeast(1),
                    Design.px(context, 25f),
                ).apply {
                    addRule(RelativeLayout.END_OF, dayText.id)
                    addRule(RelativeLayout.CENTER_VERTICAL)
                    marginStart = Design.px(context, 12.5f)
                    marginEnd = Design.px(context, 12.5f)
                }
            }
            relDiffText = TextView(context).apply {
                typeface = Fonts.typeface(context, Fonts.WEIGHT_REGULAR)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 30f))
                setTextColor(0x66000000)
                layoutParams = RelativeLayout.LayoutParams(
                    RelativeLayout.LayoutParams.WRAP_CONTENT,
                    RelativeLayout.LayoutParams.WRAP_CONTENT,
                ).apply { addRule(RelativeLayout.END_OF, shortLine.id) }
            }
            subRow.addView(dayText)
            subRow.addView(shortLine)
            subRow.addView(relDiffText)
            rightCol.addView(subRow)
            addView(rightCol)

            val div = View(context).apply {
                setBackgroundColor(0xFFE6E6E6.toInt())
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, Design.px(context, 1.5f).coerceAtLeast(1)).apply {
                    addRule(ALIGN_PARENT_TOP)
                }
            }
            addView(div)
        }

        fun updateClock(entry: WorldClockEntry, editMode: Boolean) {
            val tz = TimeZone.getTimeZone(entry.timeZoneId)
            smallDial.setFromTimeZone(tz)

            val now = System.currentTimeMillis()
            val cityCal = Calendar.getInstance(tz).apply { timeInMillis = now }
            val localCal = Calendar.getInstance(TimeZone.getDefault()).apply { timeInMillis = now }

            val is24 = DateFormat.is24HourFormat(context)
            val h24 = cityCal.get(Calendar.HOUR_OF_DAY)
            val m = cityCal.get(Calendar.MINUTE)
            val red = ClockArt.color(context, "app.clock.color.accent_red", 0xFFD5544B.toInt())
            timeText.setTextColor(red)
            amPmText.setTextColor(0xFFD44D44.toInt())
            if (is24) {
                timeText.text = String.format(Locale.US, "%02d:%02d", h24, m)
                amPmText.text = ""
                amPmText.visibility = GONE
            } else {
                val h12 = when {
                    h24 == 0 -> 12
                    h24 > 12 -> h24 - 12
                    else -> h24
                }
                timeText.text = String.format(Locale.US, "%d:%02d", h12, m)
                amPmText.text = if (h24 < 12) "AM" else "PM"
                amPmText.visibility = VISIBLE
            }

            // Day & hour delta
            val cityDay = cityCal.get(Calendar.YEAR) * 1000 + cityCal.get(Calendar.DAY_OF_YEAR)
            val localDay = localCal.get(Calendar.YEAR) * 1000 + localCal.get(Calendar.DAY_OF_YEAR)
            val dayLabel = when {
                cityDay == localDay -> context.getString(R.string.day_today)
                cityDay > localDay -> context.getString(R.string.day_tomorrow)
                else -> context.getString(R.string.day_yesterday)
            }
            val diffMin = (tz.getOffset(now) - TimeZone.getDefault().getOffset(now)) / 60_000
            val diffLabel = when {
                diffMin == 0 -> context.getString(R.string.same_time)
                diffMin > 0 -> context.getString(R.string.ahead_hours, formatHourDiff(diffMin))
                else -> context.getString(R.string.behind_hours, formatHourDiff(-diffMin))
            }
            dayText.text = dayLabel
            relDiffText.text = diffLabel
            subRow.visibility = if (editMode) GONE else VISIBLE
        }

        fun isDragHandleHit(x: Float, y: Float): Boolean {
            val left = dragIcon.left + dragIcon.translationX
            val right = dragIcon.right + dragIcon.translationX
            return editModeActive && dragIcon.visibility == VISIBLE &&
                x >= left && x < right &&
                y >= dragIcon.top && y < dragIcon.bottom
        }

        fun setDragVisual(active: Boolean) {
            elevation = if (active) Design.pxF(context, 8f) else 0f
            alpha = if (active) 0.96f else 1f
            if (!active) translationY = 0f
        }

        fun bind(
            entry: WorldClockEntry,
            editMode: Boolean,
            checked: Boolean,
            onClick: () -> Unit,
        ) {
            animate().cancel()
            translationY = 0f
            editModeActive = editMode
            val cityName = entry.displayName()
            val charWidth = cityText.paint.measureText("一")
            val width = cityText.paint.measureText(cityName)
            val cityTextDesignPx = when {
                width <= 2f * charWidth -> 42.5f
                width <= 5f * charWidth -> 40f
                else -> 37.5f
            }
            cityText.setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, cityTextDesignPx))
            cityText.text = cityName
            updateClock(entry, editMode)

            checkIcon.visibility = if (editMode) VISIBLE else GONE
            if (editMode) {
                val d = ClockArt.drawable(context, "app.clock.ic.check")
                if (d != null) {
                    val mD = d.mutate()
                    mD.state = if (checked) intArrayOf(android.R.attr.state_checked) else intArrayOf()
                    checkIcon.setImageDrawable(mD)
                } else {
                    checkIcon.setImageDrawable(
                        GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            if (checked) setColor(0xFFD5544B.toInt())
                            else {
                                setColor(Color.TRANSPARENT)
                                setStroke(Design.px(context, 3f), 0xFFCCCCCC.toInt())
                            }
                        },
                    )
                }
            }
            cityText.setMaxEms(if (editMode) 5 else 6)
            cityText.translationX = if (editMode) {
                checkIcon.layoutParams.width - Design.pxF(context, 12.5f)
            } else {
                0f
            }

            dragIcon.visibility = if (editMode) VISIBLE else GONE
            dragIcon.translationX = if (editMode) Design.pxF(context, -37.5f) else 0f
            if (editMode) {
                val d = ClockArt.drawable(context, "app.clock.ic.move")
                if (d != null) dragIcon.setImageDrawable(d)
                else dragIcon.setImageDrawable(org.smartiscan.clock.ui.GlyphDrawable(context, "≡", 0xFFBBBBBB.toInt()))

            }
            rightCol.translationX = if (editMode) Design.pxF(context, -100f) else 0f
            rightCol.translationY = if (editMode) Design.pxF(context, 25f) else 0f

            setOnClickListener { onClick() }
        }

        private fun formatHourDiff(absMin: Int): String {
            val h = absMin / 60
            val rem = abs(absMin % 60)
            return if (rem == 0) h.toString() else String.format(Locale.US, "%.1f", absMin / 60f)
        }
    }
}
