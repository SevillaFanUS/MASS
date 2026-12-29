package net.chrislail.mass

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class TrackAdapter(
    private val onSelect: (Track) -> Unit
) : RecyclerView.Adapter<TrackAdapter.VH>() {

    var tracks: List<Track> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    var playingUri: String? = null
        set(v) { field = v; notifyDataSetChanged() }

    inner class VH(view: View) : RecyclerView.ViewHolder(view) {
        val n: TextView = view.findViewById(R.id.track_n)
        val title: TextView = view.findViewById(R.id.track_title)
        val duration: TextView = view.findViewById(R.id.track_duration)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_track, parent, false)
        return VH(v)
    }

    override fun getItemCount() = tracks.size

    override fun onBindViewHolder(h: VH, pos: Int) {
        val t = tracks[pos]
        val isPlaying = t.uri.isNotEmpty() && t.uri == playingUri
        h.n.text = t.n?.toString() ?: ""
        h.title.text = t.title
        h.duration.text = if (t.dur > 0) formatDur(t.dur) else ""

        if (isPlaying) {
            h.title.setTextColor(0xFFf0a93e.toInt())
            h.title.paint.isFakeBoldText = true
            h.n.setTextColor(0xFFf0a93e.toInt())
        } else {
            h.title.setTextColor(0xFFbdb4a8.toInt())
            h.title.paint.isFakeBoldText = false
            h.n.setTextColor(0xFF8f867a.toInt())
        }

        h.itemView.isFocusable = true
        h.itemView.isFocusableInTouchMode = true
        h.itemView.setOnClickListener { onSelect(t) }
        h.itemView.setOnFocusChangeListener { v, hasFocus ->
            v.setBackgroundColor(if (hasFocus) 0xFF1e1a16.toInt() else android.graphics.Color.TRANSPARENT)
        }
    }

    private fun formatDur(sec: Int): String {
        val h = sec / 3600; val m = (sec % 3600) / 60; val s = sec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
}
