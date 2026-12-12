package com.safedialer

import android.content.res.ColorStateList
import android.util.TypedValue
import android.widget.GridLayout
import com.google.android.material.button.MaterialButton

/** Builds a big 3x4 phone keypad into a GridLayout. */
object Keypad {
    private val KEYS = listOf(
        "1" to "", "2" to "ABC", "3" to "DEF",
        "4" to "GHI", "5" to "JKL", "6" to "MNO",
        "7" to "PQRS", "8" to "TUV", "9" to "WXYZ",
        "*" to "", "0" to "+", "#" to ""
    )

    fun build(
        grid: GridLayout,
        keyHeightDp: Int,
        bg: Int,
        fg: Int,
        onKey: (Char) -> Unit,
        onLongKey: ((Char) -> Boolean)? = null
    ) {
        grid.removeAllViews()
        val ctx = grid.context
        val h = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, keyHeightDp.toFloat(), ctx.resources.displayMetrics
        ).toInt()
        val m = (ctx.resources.displayMetrics.density * 5).toInt()
        for ((digit, letters) in KEYS) {
            val b = MaterialButton(ctx)
            b.text = if (letters.isEmpty()) digit else "$digit\n$letters"
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            b.setLineSpacing(0f, 0.85f)
            b.isAllCaps = false
            b.setTextColor(fg)
            b.backgroundTintList = ColorStateList.valueOf(bg)
            b.cornerRadius = h / 2
            b.insetTop = 0; b.insetBottom = 0
            val c = digit[0]
            b.setOnClickListener { onKey(c) }
            if (onLongKey != null) b.setOnLongClickListener { onLongKey(c) }
            val lp = GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED, 1f),
                GridLayout.spec(GridLayout.UNDEFINED, 1f)
            )
            lp.width = 0
            lp.height = h
            lp.setMargins(m, m, m, m)
            grid.addView(b, lp)
        }
    }
}
