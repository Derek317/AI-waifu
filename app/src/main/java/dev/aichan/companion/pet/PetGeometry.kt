package dev.aichan.companion.pet

/** Screen maths in plain Ints, so it runs in JVM tests. */
enum class Edge { LEFT, RIGHT }

/** The part of the screen clear of system bars and cutouts, in display pixels. */
data class Area(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    fun clampX(x: Int, width: Int) = x.coerceIn(left, maxOf(left, right - width))
    fun clampY(y: Int, height: Int) = y.coerceIn(top, maxOf(top, bottom - height))
    fun nearestEdge(x: Int, width: Int) = if (x + width / 2 < (left + right) / 2) Edge.LEFT else Edge.RIGHT
    fun dockedX(edge: Edge, width: Int) = if (edge == Edge.LEFT) left else clampX(right, width)

    /** Height is remembered as a share of the free space, so it survives rotation. */
    fun yFraction(y: Int, height: Int): Float {
        val free = bottom - top - height
        return if (free <= 0) 0f else ((y - top).toFloat() / free).coerceIn(0f, 1f)
    }

    fun yAt(fraction: Float, height: Int) = clampY(top + ((bottom - top - height) * fraction).toInt(), height)

    /** Right of the pet if it fits there, otherwise left of it. */
    fun bubbleX(petX: Int, petWidth: Int, bubbleWidth: Int): Int {
        val after = petX + petWidth
        return clampX(if (after + bubbleWidth <= right) after else petX - bubbleWidth, bubbleWidth)
    }
}
