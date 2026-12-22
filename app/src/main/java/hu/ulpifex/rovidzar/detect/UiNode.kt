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
}

/**
 * The few things the detectors need from one node of the watched app's window. On the phone this wraps an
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
    val isLongClickable: Boolean get() = false
    val isScrollable: Boolean get() = false

    /** True if this is a list whose items stand side by side. */
    val isSideways: Boolean get() = false

    /** The number of this item in its list, top to bottom, if the list tells it. */
    val row: Int? get() = null
    val childCount: Int
    fun child(index: Int): UiNode?
    val parent: UiNode?

    /** Equal for two reads of the same view, also after its content changed. */
    val identity: Any get() = this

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

    /** Reads this node again; false if it is no longer in the window. Its bounds are fresh afterwards. */
    fun refresh(): Boolean = true

    /** The same node for use on another thread. */
    fun copy(): UiNode = this

    /** Taps the node, or its nearest tappable parent. Only the phone version can do this. */
    fun click(): Boolean = false

    /** Turns this list one page on or back; false if it cannot. Only the phone version can do this. */
    fun scroll(forward: Boolean): Boolean = false
}

val UiNode.children: List<UiNode>
    get() = (0 until childCount).mapNotNull { child(it) }

/** The text a person would read for this node: the content description, or else the text. */
val UiNode.label: String
    get() = (contentDescription?.takeIf { it.isNotBlank() } ?: text ?: "").trim()

/**
 * Depth-first walk over a subtree. [visit] returns false to skip the children of a node. Stops after [maxNodes]
 * nodes or below [maxDepth], so a huge or broken tree can never hang the service, and as soon as [done] says so.
 */
fun walk(
    root: UiNode,
    maxNodes: Int = 2000,
    maxDepth: Int = 40,
    done: () -> Boolean = { false },
    visit: (UiNode) -> Boolean,
) {
    var seen = 0
    fun go(node: UiNode, depth: Int) {
        if (seen >= maxNodes || depth > maxDepth) return
        seen++
        if (!visit(node) || done()) return
        for (i in 0 until node.childCount) {
            val c = node.child(i) ?: continue
            go(c, depth + 1)
            if (seen >= maxNodes || done()) return
        }
    }
    go(root, 0)
}
