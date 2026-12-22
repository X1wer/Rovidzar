package hu.ulpifex.rovidzar.detect

import kotlin.math.max
import kotlin.math.min

/** A rectangle in screen pixels (right and bottom are exclusive, like android.graphics.Rect). */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val isEmpty: Boolean get() = width <= 0 || height <= 0
    val area: Long get() = if (isEmpty) 0L else width.toLong() * height

    fun intersect(other: Box): Box? {
        val l = max(left, other.left)
        val t = max(top, other.top)
        val r = min(right, other.right)
        val b = min(bottom, other.bottom)
        return if (r > l && b > t) Box(l, t, r, b) else null
    }

    fun offsetY(dy: Int): Box = copy(top = top + dy, bottom = bottom + dy)
}

/**
 * The few things the detector needs from one node of the YouTube window. On the phone this wraps an
 * AccessibilityNodeInfo; in the tests it is built from a (sanitized) uiautomator dump. Nothing of it is ever stored.
 */
interface UiNode {
    /** The full view id ("com.google.android.youtube:id/results") or null. */
    val viewId: String?
    val className: String?
    val text: String?
    val contentDescription: String?
    /** Visible bounds on the screen (already clipped by the parents, as Android reports them). */
    val bounds: Box
    val isVisible: Boolean
    val isSelected: Boolean
    val isClickable: Boolean
    val childCount: Int
    fun child(index: Int): UiNode?
    val parent: UiNode?

    /** Every node in this subtree whose view id ends with ":id/[name]". The phone version asks Android directly. */
    fun findAllById(name: String): List<UiNode> {
        val suffix = ":id/$name"
        val out = ArrayList<UiNode>()
        walk(this, maxNodes = 4000) { node ->
            if (node.viewId?.endsWith(suffix) == true) out += node
            true
        }
        return out
    }

    /** Taps the node, or its nearest tappable parent. Only the phone version can do this. */
    fun click(): Boolean = false
}

val UiNode.children: List<UiNode>
    get() = (0 until childCount).mapNotNull { child(it) }

/** The text a person would read for this node: the content description, or else the text. */
val UiNode.label: String
    get() = (contentDescription?.takeIf { it.isNotBlank() } ?: text ?: "").trim()

/**
 * Depth-first walk over a subtree. [visit] returns false to skip the children of a node. Stops after [maxNodes]
 * nodes or below [maxDepth], so a huge or broken tree can never hang the service.
 */
fun walk(root: UiNode, maxNodes: Int = 2000, maxDepth: Int = 40, visit: (UiNode) -> Boolean) {
    var seen = 0
    fun go(node: UiNode, depth: Int) {
        if (seen >= maxNodes || depth > maxDepth) return
        seen++
        if (!visit(node)) return
        for (i in 0 until node.childCount) {
            val c = node.child(i) ?: continue
            go(c, depth + 1)
            if (seen >= maxNodes) return
        }
    }
    go(root, 0)
}

/**
 * Moves cover boxes with a scroll of [dy] pixels (positive: the content moved up). A box that reached the edge of
 * [clip] in the direction new content comes from keeps reaching it: the shelf goes on beyond the screen, and the
 * part that scrolls in must stay covered until the next look at the screen.
 */
fun shiftCovers(boxes: List<Box>, clip: Box?, dy: Int, edge: Int = 3): List<Box> = boxes.map { b ->
    var moved = b.offsetY(-dy)
    if (clip != null) {
        if (dy > 0 && b.bottom >= clip.bottom - edge) moved = moved.copy(bottom = max(moved.bottom, clip.bottom))
        if (dy < 0 && b.top <= clip.top + edge) moved = moved.copy(top = min(moved.top, clip.top))
    }
    moved
}
