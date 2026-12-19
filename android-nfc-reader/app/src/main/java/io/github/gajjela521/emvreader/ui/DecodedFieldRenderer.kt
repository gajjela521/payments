package io.github.gajjela521.emvreader.ui

import android.content.Context
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import io.github.gajjela521.emvreader.decode.DecodedField
import io.github.gajjela521.emvreader.decode.Importance

/**
 * Renders decoded EMV fields into a container:
 *  - KEY fields are shown directly.
 *  - DETAIL fields are folded into a collapsed "Technical fields" section.
 *  - Any single field with many lines is itself collapsible.
 */
object DecodedFieldRenderer {

    private const val INLINE_LINE_LIMIT = 4

    fun render(container: ViewGroup, fields: List<DecodedField>) {
        val ctx = container.context
        container.removeAllViews()

        val key = fields.filter { it.importance == Importance.KEY }
        val detail = fields.filter { it.importance == Importance.DETAIL }

        key.forEach { container.addView(fieldView(ctx, it)) }

        if (detail.isNotEmpty()) {
            val section = ExpandableSection(ctx).apply {
                setTitle("Technical fields (${detail.size})")
                detail.forEach { addContent(fieldView(ctx, it)) }
            }
            container.addView(section)
        }
    }

    /** One field: header (name + raw hex) then its decoded lines. Long lists fold. */
    private fun fieldView(ctx: Context, f: DecodedField): View {
        val wrap = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(ctx, 6), 0, dp(ctx, 6))
        }
        wrap.addView(TextView(ctx).apply {
            text = "${f.name}  [${f.tag}]"
            setTypeface(null, Typeface.BOLD)
            textSize = 14f
        })
        wrap.addView(TextView(ctx).apply {
            text = f.rawHex
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setPadding(0, 0, 0, dp(ctx, 2))
        })

        if (f.lines.size > INLINE_LINE_LIMIT) {
            val section = ExpandableSection(ctx).apply {
                setTitle("${f.lines.size} values")
                f.lines.forEach { addContent(lineView(ctx, it)) }
            }
            wrap.addView(section)
        } else {
            f.lines.forEach { wrap.addView(lineView(ctx, it)) }
        }
        return wrap
    }

    private fun lineView(ctx: Context, text: String): TextView =
        TextView(ctx).apply {
            this.text = "• $text"
            textSize = 13f
            setPadding(dp(ctx, 4), dp(ctx, 1), 0, dp(ctx, 1))
        }

    private fun dp(ctx: Context, v: Int): Int =
        (v * ctx.resources.displayMetrics.density).toInt()
}
