package com.safedialer

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/** Contacts list grouped into ★ Favourites, then A, B, C … Z, then #. */
class ContactsAdapter(
    private val onClick: (ContactItem) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private sealed class Row {
        data class Header(val letter: String) : Row()
        data class Entry(val contact: ContactItem) : Row()
    }

    private var rows: List<Row> = emptyList()

    /** Section letter → adapter position of its header (for the A–Z side bar). */
    var sectionPositions: Map<String, Int> = emptyMap()
        private set

    fun submit(contacts: List<ContactItem>, showFavourites: Boolean) {
        val out = mutableListOf<Row>()
        val pos = LinkedHashMap<String, Int>()
        if (showFavourites) {
            val fav = contacts.filter { it.starred }
            if (fav.isNotEmpty()) {
                pos["★"] = out.size
                out += Row.Header("★  Favourites")
                fav.forEach { out += Row.Entry(it) }
            }
        }
        var current: String? = null
        for (c in contacts) {
            if (c.section != current) {
                current = c.section
                pos[current] = out.size
                out += Row.Header(current)
            }
            out += Row.Entry(c)
        }
        rows = out
        sectionPositions = pos
        notifyDataSetChanged()
    }

    override fun getItemCount() = rows.size
    override fun getItemViewType(position: Int) = if (rows[position] is Row.Header) 0 else 1

    private class HeaderVH(val tv: TextView) : RecyclerView.ViewHolder(tv)
    private class ContactVH(v: android.view.View) : RecyclerView.ViewHolder(v) {
        val initial: TextView = v.findViewById(R.id.tvInitial)
        val name: TextView = v.findViewById(R.id.tvName)
        val sub: TextView = v.findViewById(R.id.tvSub)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        if (viewType == 0) {
            val d = parent.resources.displayMetrics.density
            val tv = TextView(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
                setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (4 * d).toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(0xFF1E88E5.toInt())
            }
            return HeaderVH(tv)
        }
        return ContactVH(
            LayoutInflater.from(parent.context).inflate(R.layout.item_contact, parent, false)
        )
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is Row.Header -> (holder as HeaderVH).tv.text = row.letter
            is Row.Entry -> {
                val h = holder as ContactVH
                val c = row.contact
                h.name.text = c.name
                h.initial.text = c.name.trim().firstOrNull()?.uppercase() ?: "#"
                h.initial.backgroundTintList = ColorStateList.valueOf(colorFor(c.name))
                val parts = mutableListOf<String>()
                parts += if (c.numbers.size == 1) c.numbers[0].number else "${c.numbers.size} numbers"
                if (c.hasWhatsApp) parts += "🟢 WhatsApp"
                h.sub.text = parts.joinToString("  ·  ")
                h.itemView.setOnClickListener { onClick(c) }
            }
        }
    }

    private val palette = intArrayOf(
        0xFF1E88E5.toInt(), 0xFF43A047.toInt(), 0xFFE53935.toInt(), 0xFF8E24AA.toInt(),
        0xFFFB8C00.toInt(), 0xFF00897B.toInt(), 0xFF3949AB.toInt(), 0xFFD81B60.toInt()
    )

    private fun colorFor(name: String) = palette[(name.hashCode() and 0x7fffffff) % palette.size]
}
