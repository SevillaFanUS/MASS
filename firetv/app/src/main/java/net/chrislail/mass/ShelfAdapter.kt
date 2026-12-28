package net.chrislail.mass

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide

class ShelfAdapter(
    private val onSelect: (Item) -> Unit
) : RecyclerView.Adapter<ShelfAdapter.VH>() {

    var items: List<Item> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    var playingUri: String? = null
        set(v) { field = v; notifyDataSetChanged() }

    inner class VH(view: View) : RecyclerView.ViewHolder(view) {
        val image: ImageView = view.findViewById(R.id.shelf_image)
        val title: TextView = view.findViewById(R.id.shelf_title)
        val dot: View = view.findViewById(R.id.shelf_dot)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_shelf, parent, false)
        return VH(v)
    }

    override fun getItemCount() = items.size

    override fun onBindViewHolder(h: VH, pos: Int) {
        val item = items[pos]
        h.title.text = item.title
        h.dot.visibility = if (item.uri == playingUri) View.VISIBLE else View.GONE
        if (item.imageUri != null) {
            Glide.with(h.image).load(item.imageUri).placeholder(android.R.color.darker_gray)
                .centerCrop().into(h.image)
        } else {
            h.image.setImageResource(android.R.color.darker_gray)
        }
        h.itemView.setOnClickListener { onSelect(item) }
        h.itemView.isFocusable = true
        h.itemView.isFocusableInTouchMode = true
    }
}
