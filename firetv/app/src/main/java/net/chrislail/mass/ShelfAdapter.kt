package net.chrislail.mass

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.palette.graphics.Palette
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition

class ShelfAdapter(
    private val onSelect: (Item) -> Unit
) : RecyclerView.Adapter<ShelfAdapter.VH>() {

    var items: List<Item> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    var playingUri: String? = null
        set(v) { field = v; notifyDataSetChanged() }

    inner class VH(val root: View) : RecyclerView.ViewHolder(root) {
        val image: ImageView = root.findViewById(R.id.shelf_image)
        val title: VerticalTextView = root.findViewById(R.id.shelf_title)
        val accent: View = root.findViewById(R.id.spine_accent)
        val focusRing: View = root.findViewById(R.id.spine_focus_ring)
        val dot: View = root.findViewById(R.id.shelf_dot)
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
        h.focusRing.visibility = View.INVISIBLE
        h.root.translationY = 0f
        h.root.setBackgroundColor(0xFF1a1510.toInt())
        h.accent.setBackgroundColor(0xFFf0a93e.toInt())
        h.title.setTextColor(0xCCffffff.toInt())

        h.root.isFocusable = true
        h.root.isFocusableInTouchMode = true
        h.root.setOnClickListener { onSelect(item) }
        h.root.setOnFocusChangeListener { v, hasFocus ->
            val lift = -18f * v.context.resources.displayMetrics.density
            v.animate().translationY(if (hasFocus) lift else 0f).setDuration(150).start()
            h.focusRing.visibility = if (hasFocus) View.VISIBLE else View.INVISIBLE
        }

        if (item.imageUri != null) {
            Glide.with(h.image.context)
                .asBitmap()
                .load(item.imageUri)
                .centerCrop()
                .into(object : CustomTarget<Bitmap>() {
                    override fun onResourceReady(bitmap: Bitmap, t: Transition<in Bitmap>?) {
                        h.image.setImageBitmap(bitmap)
                        Palette.from(bitmap).generate { palette ->
                            val dark = palette?.darkMutedSwatch ?: palette?.mutedSwatch ?: palette?.dominantSwatch
                            val vivid = palette?.vibrantSwatch ?: palette?.lightVibrantSwatch ?: palette?.dominantSwatch
                            if (dark != null) {
                                h.root.setBackgroundColor(dark.rgb)
                                h.title.setTextColor(dark.bodyTextColor)
                            }
                            vivid?.let { h.accent.setBackgroundColor(it.rgb) }
                        }
                    }
                    override fun onLoadCleared(placeholder: Drawable?) {
                        h.image.setImageDrawable(null)
                    }
                })
        } else {
            h.image.setImageDrawable(null)
        }
    }
}
