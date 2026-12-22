package hu.ulpifex.rovidzar.detect

import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** A node of a test tree: built by hand or loaded from a sanitized uiautomator dump (test resources/fixtures). */
class FakeNode(
    override val viewId: String? = null,
    override val className: String? = "android.view.ViewGroup",
    override val text: String? = null,
    override val contentDescription: String? = null,
    override var bounds: Box,
    override var isVisible: Boolean = true,
    override val isSelected: Boolean = false,
    override val isClickable: Boolean = false,
    override val isLongClickable: Boolean = false,
    override val isScrollable: Boolean = false,
    override val isSideways: Boolean = false,
    override var row: Int? = null,
    /** What happens when the list is asked to turn a page; returns false if it cannot. */
    val onScroll: (Boolean) -> Boolean = { false },
) : UiNode {
    val kids = ArrayList<FakeNode>()
    override var parent: UiNode? = null
    var clicks = 0

    override val childCount: Int get() = kids.size
    override fun child(index: Int): UiNode? = kids.getOrNull(index)
    override fun scroll(forward: Boolean): Boolean = onScroll(forward)
    override fun click(): Boolean {
        clicks++
        return true
    }

    fun moveTo(place: Box, visible: Boolean) {
        bounds = place
        isVisible = visible
    }

    fun add(vararg children: FakeNode): FakeNode {
        for (c in children) {
            c.parent = this
            kids += c
        }
        return this
    }

    /** All nodes of this tree, depth first. */
    fun all(): List<FakeNode> = listOf(this) + kids.flatMap { it.all() }
}

const val YT = "com.google.android.youtube:id/"

fun box(l: Int, t: Int, r: Int, b: Int) = Box(l, t, r, b)

/** Builds a hand-made node; [id] is the short view id ("results"). */
fun n(
    b: Box,
    id: String? = null,
    cls: String = "android.view.ViewGroup",
    text: String? = null,
    cd: String? = null,
    clickable: Boolean = false,
    selected: Boolean = false,
    vararg kids: FakeNode,
): FakeNode = FakeNode(
    viewId = id?.let { YT + it },
    className = cls,
    text = text,
    contentDescription = cd,
    bounds = b,
    isSelected = selected,
    isClickable = clickable,
).add(*kids)

object Fixtures {
    private val BOUNDS = Regex("""\[(-?\d+),(-?\d+)]\[(-?\d+),(-?\d+)]""")

    /** Loads fixtures/[name].xml; [relabel] may rewrite every text and content description. */
    fun load(name: String, relabel: (String) -> String = { it }): FakeNode {
        val stream = Fixtures::class.java.classLoader!!.getResourceAsStream("fixtures/$name.xml")
            ?: error("missing fixture $name")
        val doc = stream.use { DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(it) }
        val hierarchy = doc.documentElement
        val root = FakeNode(className = "root", bounds = Box(0, 0, 1080, 2400))
        for (e in childElements(hierarchy)) root.add(build(e, relabel))
        return root
    }

    private fun childElements(e: Element): List<Element> {
        val out = ArrayList<Element>()
        val list = e.childNodes
        for (i in 0 until list.length) {
            val c = list.item(i)
            if (c is Element && c.tagName == "node") out += c
        }
        return out
    }

    private fun build(e: Element, relabel: (String) -> String): FakeNode {
        val m = BOUNDS.matchEntire(e.getAttribute("bounds")) ?: error("bad bounds ${e.getAttribute("bounds")}")
        val (l, t, r, b) = m.destructured
        fun attr(name: String) = e.getAttribute(name).takeIf { it.isNotEmpty() }
        val node = FakeNode(
            viewId = attr("resource-id"),
            className = attr("class"),
            text = attr("text")?.let(relabel),
            contentDescription = attr("content-desc")?.let(relabel),
            bounds = Box(l.toInt(), t.toInt(), r.toInt(), b.toInt()),
            isVisible = attr("visible-to-user") != "false",
            isSelected = attr("selected") == "true",
            isClickable = attr("clickable") == "true",
        )
        for (c in childElements(e)) node.add(build(c, relabel))
        return node
    }
}
