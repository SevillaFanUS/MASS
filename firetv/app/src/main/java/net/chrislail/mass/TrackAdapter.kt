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

    inner class VH(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.track_title)
        val meta: TextView = view.findViewById(R.id.track_meta)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_track, parent, false)
        return VH(v)
    }

    override fun getItemCount() = tracks.size

    override fun onBindViewHolder(h: VH, pos: Int) {
        val t = tracks[pos]
        h.title.text = if (t.n != null) "${t.n}. ${t.title}" else t.title
        val dur = if (t.dur > 0) formatDur(t.dur) else ""
        h.meta.text = if (t.artist.isNotEmpty()) "${t.artist}  $dur".trim() else dur
        h.itemView.isFocusable = true
        h.itemView.isFocusableInTouchMode = true
        h.itemView.setOnClickListener { onSelect(t) }
    }

    private fun formatDur(sec: Int): String {
        val h = sec / 3600; val m = (sec % 3600) / 60; val s = sec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
}
