package com.safedialer

import android.provider.CallLog
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

data class RecentCall(
    val number: String,
    val name: String?,
    val type: Int,
    val date: Long,
    val duration: Long
)

class RecentsAdapter(
    private val onClick: (RecentCall) -> Unit,
    private val onLongClick: (RecentCall) -> Unit
) : RecyclerView.Adapter<RecentsAdapter.VH>() {

    var items: List<RecentCall> = emptyList()
        set(value) { field = value; notifyDataSetChanged() }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val name: TextView = v.findViewById(R.id.tvName)
        val detail: TextView = v.findViewById(R.id.tvDetail)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_recent, parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(h: VH, pos: Int) {
        val c = items[pos]
        h.name.text = c.name ?: c.number.ifEmpty { "Private number" }
        val kind = when (c.type) {
            CallLog.Calls.INCOMING_TYPE -> "↙ Incoming"
            CallLog.Calls.OUTGOING_TYPE -> "↗ Outgoing"
            CallLog.Calls.MISSED_TYPE -> "✕ Missed"
            CallLog.Calls.REJECTED_TYPE -> "⊘ Declined"
            CallLog.Calls.BLOCKED_TYPE -> "🚫 Blocked"
            else -> "•"
        }
        val time = DateUtils.getRelativeTimeSpanString(
            c.date, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS
        )
        val num = if (c.name != null) "  ·  ${c.number}" else ""
        h.detail.text = "$kind  ·  $time$num"
        h.detail.setTextColor(
            if (c.type == CallLog.Calls.MISSED_TYPE) 0xFFE53935.toInt() else 0xFF78909C.toInt()
        )
        h.itemView.setOnClickListener { onClick(c) }
        h.itemView.setOnLongClickListener { onLongClick(c); true }
    }
}
