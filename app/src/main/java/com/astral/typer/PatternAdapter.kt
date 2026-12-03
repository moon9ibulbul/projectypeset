package com.astral.typer

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.recyclerview.widget.RecyclerView
import com.astral.typer.utils.PatternManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PatternAdapter(
    private val scope: CoroutineScope,
    private val patterns: List<String>,
    private val selectedPattern: String?,
    private val onPatternSelected: (String) -> Unit
) : RecyclerView.Adapter<PatternAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val imageView: ImageView = (view as ViewGroup).getChildAt(0) as ImageView
        val textView: android.widget.TextView = (view as ViewGroup).getChildAt(1) as android.widget.TextView
        var loadJob: Job? = null
        var boundPattern: String? = null
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val context = parent.context
        val density = context.resources.displayMetrics.density
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            gravity = Gravity.CENTER
            setPadding(4, 8, 4, 8)
        }

        val thumbPx = (80 * density).toInt()
        val imageView = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(thumbPx, thumbPx)
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.DKGRAY)
                cornerRadius = 4 * density
            }
        }
        container.addView(imageView)

        val textView = android.widget.TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            textSize = 10f
            setTextColor(com.astral.typer.utils.ThemeUtils.getColorFromAttr(context, com.astral.typer.R.attr.appTextColorPrimary))
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, 4, 0, 0)
        }
        container.addView(textView)

        return ViewHolder(container)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val pattern = patterns[position]
        val context = holder.itemView.context

        holder.loadJob?.cancel()
        holder.boundPattern = pattern
        holder.textView.text = PatternManager.getDisplayName(pattern)

        if (pattern == selectedPattern) {
            holder.itemView.setBackgroundColor(Color.parseColor("#444444"))
        } else {
            holder.itemView.setBackgroundColor(Color.TRANSPARENT)
        }

        val cached = PatternManager.getCachedSampleBitmap(pattern, Color.WHITE, 160)
        if (cached != null) {
            holder.imageView.setImageBitmap(cached)
        } else {
            holder.imageView.setImageDrawable(null)
            holder.loadJob = scope.launch {
                val bitmap = withContext(Dispatchers.IO) {
                    PatternManager.getPatternSampleBitmap(context, pattern, Color.WHITE, 160)
                }
                withContext(Dispatchers.Main) {
                    if (holder.boundPattern == pattern) {
                        holder.imageView.setImageBitmap(bitmap)
                    }
                }
            }
        }

        holder.itemView.setOnClickListener {
            onPatternSelected(pattern)
        }
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        holder.loadJob?.cancel()
        holder.loadJob = null
        holder.boundPattern = null
    }

    override fun getItemCount() = patterns.size
}
