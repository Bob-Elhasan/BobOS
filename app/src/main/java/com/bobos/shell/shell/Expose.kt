package com.bobos.shell.shell

import android.graphics.RectF

/**
 * Exposé layout: every window shrunk by the same amount, kept in its own
 * shape, arranged in rows that roughly follow where the windows really are,
 * as large as the space allows.
 */
object Expose {

    /**
     * [windows]: real window rectangles. [area]: where they may go.
     * [gap]: space between windows. [label]: room under each row for names.
     * Returns one target rectangle per window, in the same order.
     */
    fun layout(windows: List<RectF>, area: RectF, gap: Float, label: Float, maxScale: Float = 0.82f): List<RectF> {
        val n = windows.size
        if (n == 0) return emptyList()
        // Order by where windows sit: top to bottom, then left to right.
        val order = windows.indices.sortedWith(compareBy({ windows[it].centerY() }, { windows[it].centerX() }))
        var best: List<List<Int>> = listOf(order)
        var bestScale = 0f
        for (rows in 1..n) {
            val per = (n + rows - 1) / rows
            val split = order.chunked(per).map { row -> row.sortedBy { windows[it].centerX() } }
            val sumHeights = split.sumOf { row -> row.maxOf { windows[it].height().toDouble() } }.toFloat()
            val heightScale = (area.height() - gap * (split.size - 1) - label * split.size) / sumHeights
            val widthScale = split.minOf { row ->
                (area.width() - gap * (row.size - 1)) / row.sumOf { windows[it].width().toDouble() }.toFloat()
            }
            val s = minOf(heightScale, widthScale, maxScale)
            if (s > bestScale) {
                bestScale = s
                best = split
            }
        }
        val s = bestScale.coerceAtLeast(0.01f)
        val out = arrayOfNulls<RectF>(n)
        val rowHeights = best.map { row -> row.maxOf { windows[it].height() } * s }
        val total = rowHeights.sum() + gap * (best.size - 1) + label * best.size
        var y = area.top + (area.height() - total) / 2
        best.forEachIndexed { r, row ->
            val rowWidth = row.sumOf { (windows[it].width() * s).toDouble() }.toFloat() + gap * (row.size - 1)
            var x = area.left + (area.width() - rowWidth) / 2
            row.forEach { i ->
                val w = windows[i].width() * s
                val h = windows[i].height() * s
                val top = y + (rowHeights[r] - h) / 2
                out[i] = RectF(x, top, x + w, top + h)
                x += w + gap
            }
            y += rowHeights[r] + gap + label
        }
        return out.map { it!! }
    }
}
