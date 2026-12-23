/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.clock

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.RelativeLayout
import android.widget.TextView
import org.smartiscan.clock.data.ClockStore
import org.smartiscan.clock.data.WorldCity
import org.smartiscan.clock.ui.ClockArt
import org.smartiscan.clock.ui.GlyphDrawable
import org.smartiscan.ui.Design
import org.smartiscan.ui.Fonts
import java.util.Locale

/**
 * World Clock City Picker (ClockSmartisan-06):
 * Top rounded search bar + X cancel button, A-Z grouped list with sticky header, right A-Z quick bar.
 */
class CityPickerActivity : Activity() {
    private sealed class Row {
        data class Header(val letter: Char) : Row()
        data class City(val city: WorldCity) : Row()
    }

    private lateinit var allCities: List<WorldCity>
    private lateinit var existingIds: Set<String>
    private val rows = ArrayList<Row>()
    private val sectionPositions = HashMap<Char, Int>()
    private lateinit var listView: ListView
    private lateinit var emptyView: TextView
    private lateinit var indexBar: QuickIndexView
    private val adapter = CityAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        allCities = ClockStore.loadAllCities(this).sortedBy { it.sortKey() }
        existingIds = ClockStore.get(this).getWorldClocks().map { it.cityId }.toHashSet()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            fitsSystemWindows = false
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(0, bars.top, 0, 0)
                insets
            }
        }

        // Top search bar matching A11 city_picker.png
        val topBar = RelativeLayout(this).apply {
            setBackgroundColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                Design.px(this@CityPickerActivity, 120f),
            )
        }
        val closeBtn = ImageView(this).apply {
            id = View.generateViewId()
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setImageDrawable(
                ClockArt.drawable(this@CityPickerActivity, "app.clock.ic.cancel")
                    ?: GlyphDrawable(this@CityPickerActivity, "✕", 0xFF666666.toInt()),
            )
            layoutParams = RelativeLayout.LayoutParams(
                Design.px(this@CityPickerActivity, 90f),
                Design.px(this@CityPickerActivity, 90f),
            ).apply {
                addRule(RelativeLayout.ALIGN_PARENT_END)
                addRule(RelativeLayout.CENTER_VERTICAL)
                marginStart = Design.px(this@CityPickerActivity, 15f)
                marginEnd = Design.px(this@CityPickerActivity, 15f)
            }
            setOnClickListener { finish() }
        }
        val searchBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ClockArt.drawable(this@CityPickerActivity, "app.clock.search.bg") ?: GradientDrawable().apply {
                setColor(0xFFF2F2F2.toInt())
                cornerRadius = Design.pxF(this@CityPickerActivity, 38f)
            }
            layoutParams = RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.MATCH_PARENT,
                Design.px(this@CityPickerActivity, 78f),
            ).apply {
                addRule(RelativeLayout.ALIGN_PARENT_START)
                addRule(RelativeLayout.START_OF, closeBtn.id)
                addRule(RelativeLayout.CENTER_VERTICAL)
                marginStart = Design.px(this@CityPickerActivity, 15f)
                marginEnd = Design.px(this@CityPickerActivity, 15f)
            }
        }
        val searchIcon = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setImageDrawable(
                ClockArt.drawable(this@CityPickerActivity, "app.clock.search.icon")
                    ?: GlyphDrawable(this@CityPickerActivity, "⌕", 0xFF999999.toInt()),
            )
            layoutParams = LinearLayout.LayoutParams(
                Design.px(this@CityPickerActivity, 60f),
                Design.px(this@CityPickerActivity, 75f),
            ).apply {
                marginStart = Design.px(this@CityPickerActivity, 15f)
            }
        }
        val searchEdit = EditText(this).apply {
            background = null
            setHintTextColor(0xFF999999.toInt())
            setTextColor(0xFF333333.toInt())
            typeface = Fonts.typeface(this@CityPickerActivity, Fonts.WEIGHT_REGULAR)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@CityPickerActivity, 37.5f))
            isSingleLine = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                marginStart = Design.px(this@CityPickerActivity, 15f)
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    rebuildRows(s?.toString()?.trim() ?: "")
                }
            })
        }
        searchBox.addView(searchIcon)
        searchBox.addView(searchEdit)
        topBar.addView(closeBtn)
        topBar.addView(searchBox)
        topBar.addView(
            View(this).apply {
                setBackgroundColor(0xFFE6E6E6.toInt())
                layoutParams = RelativeLayout.LayoutParams(
                    RelativeLayout.LayoutParams.MATCH_PARENT,
                    Design.px(this@CityPickerActivity, 1.5f).coerceAtLeast(1),
                ).apply { addRule(RelativeLayout.ALIGN_PARENT_BOTTOM) }
            },
        )
        root.addView(topBar)

        val body = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        listView = ListView(this).apply {
            divider = null
            dividerHeight = 0
            adapter = this@CityPickerActivity.adapter
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
            setOnItemClickListener { _, _, pos, _ ->
                val row = rows.getOrNull(pos) as? Row.City ?: return@setOnItemClickListener
                ClockStore.get(this@CityPickerActivity).addWorldClock(row.city)
                finish()
            }
        }
        body.addView(listView)

        emptyView = TextView(this).apply {
            typeface = Fonts.typeface(this@CityPickerActivity, Fonts.WEIGHT_REGULAR)
            setText(R.string.empty_search_message)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@CityPickerActivity, 45f))
            setTextColor(0xFFCACACA.toInt())
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, Design.px(this@CityPickerActivity, 287.5f), 0, 0)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }
        body.addView(emptyView)

        indexBar = QuickIndexView(this) { idx ->
            val pos = sectionPositions["ABCDEFGHIJKLMNOPQRSTUVWXYZ#"[idx]]
            if (pos != null) listView.setSelection(pos)
        }
        indexBar.layoutParams = FrameLayout.LayoutParams(
            Design.px(this, 92f),
            FrameLayout.LayoutParams.MATCH_PARENT,
            Gravity.END,
        )
        body.addView(indexBar)
        root.addView(body)
        setContentView(root)
        rebuildRows("")
    }

    private fun rebuildRows(query: String) {
        rows.clear()
        sectionPositions.clear()
        val q = query.lowercase(Locale.US)
        if (q.isEmpty()) {
            var lastSec = '\u0000'
            for (c in allCities) {
                val sec = c.sectionLetter()
                if (sec != lastSec) {
                    sectionPositions[sec] = rows.size
                    rows.add(Row.Header(sec))
                    lastSec = sec
                }
                rows.add(Row.City(c))
            }
            indexBar.visibility = View.VISIBLE
        } else {
            for (c in allCities) {
                if (c.nameCn.contains(query, ignoreCase = true) ||
                    c.countryCn.contains(query, ignoreCase = true) ||
                    c.nameEn.lowercase(Locale.US).contains(q) ||
                    c.countryEn.lowercase(Locale.US).contains(q) ||
                    c.sortCn.replace(" ", "").contains(q) ||
                    c.abbrCn.lowercase(Locale.US).contains(q)
                ) {
                    rows.add(Row.City(c))
                }
            }
            indexBar.visibility = View.GONE
        }
        emptyView.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
    }

    private inner class CityAdapter : BaseAdapter() {
        override fun getCount(): Int = rows.size
        override fun getItem(pos: Int): Row = rows[pos]
        override fun getItemId(pos: Int): Long = pos.toLong()
        override fun getViewTypeCount(): Int = 2
        override fun getItemViewType(pos: Int): Int = if (rows[pos] is Row.Header) 0 else 1
        override fun isEnabled(pos: Int): Boolean {
            val row = rows[pos] as? Row.City ?: return false
            return !existingIds.contains(row.city.id)
        }

        override fun getView(pos: Int, convertView: View?, parent: ViewGroup): View {
            return when (val r = rows[pos]) {
                is Row.Header -> {
                    val tv = (convertView as? TextView) ?: TextView(this@CityPickerActivity).apply {
                        setBackgroundColor(0xFFF5F5F5.toInt())
                        setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@CityPickerActivity, 33.75f))
                        setTextColor(0x4C000000)
                        typeface = Fonts.typeface(this@CityPickerActivity, Fonts.WEIGHT_BOLD)
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(Design.px(this@CityPickerActivity, 34f), 0, 0, 0)
                        layoutParams = AbsListView.LayoutParams(
                            AbsListView.LayoutParams.MATCH_PARENT,
                            Design.px(this@CityPickerActivity, 75f),
                        )
                    }
                    tv.text = r.letter.toString()
                    tv
                }
                is Row.City -> {
                    val view = (convertView as? CityRowView) ?: CityRowView(this@CityPickerActivity)
                    view.bind(r.city.displayFull(), existingIds.contains(r.city.id))
                    view
                }
            }
        }
    }

    private class QuickIndexView(context: Context, private val onLetter: (Int) -> Unit) : View(context) {
        private val letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZ#"
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF9A9A9A.toInt()
            textSize = Design.textPx(context, 25f)
            typeface = Fonts.typeface(context, Fonts.WEIGHT_BOLD)
        }
        private var touchedIndex = -1

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val margin = Design.pxF(context, 7f)
            val bottomPad = Design.pxF(context, 72f)
            val available = height - margin * 2f - bottomPad
            if (available <= 0f) return
            val step = (available / letters.length).coerceAtLeast(Design.pxF(context, 30f))
            val centerX = Design.pxF(context, 18f) + (width - Design.pxF(context, 18f)) / 2f
            val fm = paint.fontMetricsInt
            for (i in letters.indices) {
                val letter = letters[i].toString()
                val centerY = margin + (i + 0.5f) * step
                val baseline = centerY - (fm.bottom - fm.top) / 2 - fm.top
                paint.color = if (i == touchedIndex) Color.WHITE else 0xFF9A9A9A.toInt()
                canvas.drawText(letter, centerX - paint.measureText(letter) / 2f, baseline, paint)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val bottomPad = Design.pxF(context, 72f)
            val realHeight = height - paddingTop - paddingBottom - bottomPad
            val idx = if (realHeight > 0f) {
                (((event.y - paddingTop) / realHeight) * letters.length).toInt()
            } else {
                -1
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    if (idx in letters.indices) {
                        if (touchedIndex != idx) {
                            touchedIndex = idx
                            onLetter(idx)
                            invalidate()
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    touchedIndex = -1
                    invalidate()
                }
            }
            return true
        }
    }

    private class CityRowView(context: Context) : RelativeLayout(context) {
        private val title: TextView
        private val addedText: TextView

        init {
            setBackgroundColor(Color.WHITE)
            layoutParams = AbsListView.LayoutParams(
                AbsListView.LayoutParams.MATCH_PARENT,
                Design.px(context, 150f),
            )

            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(Design.px(context, 44f), 0, Design.px(context, 90f), 0)
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, Design.px(context, 148f))
            }
            title = TextView(context).apply {
                typeface = Fonts.typeface(context, Fonts.WEIGHT_REGULAR)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 45f))
                setTextColor(0xCC000000.toInt())
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            }
            addedText = TextView(context).apply {
                typeface = Fonts.typeface(context, Fonts.WEIGHT_REGULAR)
                setText(R.string.added_city)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, 31.5f))
                setTextColor(0x66000000)
                setPadding(Design.px(context, 2f), 0, 0, 0)
                visibility = GONE
            }
            row.addView(title)
            row.addView(addedText)
            addView(row)

            addView(
                View(context).apply {
                    setBackgroundColor(0xFFEBEBEB.toInt())
                    layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, Design.px(context, 1.5f).coerceAtLeast(1)).apply {
                        addRule(ALIGN_PARENT_BOTTOM)
                    }
                },
            )
        }

        fun bind(text: String, alreadyAdded: Boolean) {
            title.text = text
            title.maxWidth = Design.px(context, if (alreadyAdded) 650f else 825f)
            title.setTextColor(if (alreadyAdded) 0xFF9F9F9F.toInt() else 0xCC000000.toInt())
            addedText.visibility = if (alreadyAdded) VISIBLE else GONE
        }
    }
}
