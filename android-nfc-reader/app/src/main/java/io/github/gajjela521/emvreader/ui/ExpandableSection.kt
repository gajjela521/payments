package io.github.gajjela521.emvreader.ui

import android.content.Context
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A lightweight collapsible section built entirely in code (no XML, no deps).
 * Tap the header to toggle. Use it to fold low-value tags so the page isn't a
 * long scroll of tokens you rarely read.
 */
class ExpandableSection @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    private val header = TextView(context)
    private val content = LinearLayout(context)
    private var expanded = false
    private var titleText = ""

    init {
        orientation = VERTICAL
        val pad = dp(8)

        header.setPadding(pad, pad, pad, pad)
        header.setTypeface(null, Typeface.BOLD)
        header.textSize = 15f
        header.setOnClickListener { toggle() }

        content.orientation = VERTICAL
        content.setPadding(dp(12), 0, 0, dp(4))
        content.visibility = View.GONE

        addView(header)
        addView(content)
        render()
    }

    fun setTitle(title: String) { titleText = title; render() }

    fun setExpanded(value: Boolean) { expanded = value; applyVisibility(); render() }

    fun clearContent() { content.removeAllViews() }

    fun addContent(view: View) { content.addView(view) }

    fun addContent(views: List<View>) { views.forEach { content.addView(it) } }

    private fun toggle() { expanded = !expanded; applyVisibility(); render() }

    private fun applyVisibility() {
        content.visibility = if (expanded) View.VISIBLE else View.GONE
    }

    private fun render() {
        val chevron = if (expanded) "▾" else "▸"
        header.text = "$chevron  $titleText"
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
