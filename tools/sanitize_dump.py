"""Turns a `uiautomator dump` of the YouTube app into a small, anonymous test fixture.

Video titles, channel names and view counts are replaced by placeholders; only the structure (classes, view ids,
bounds, flags), the navigation labels and the endings that mark a Short or a video ("- play Short",
"– rövid videó lejátszása", ...) are kept. Usage: python -X utf8 -I tools/sanitize_dump.py in.xml out.xml
"""
import re
import sys
import xml.etree.ElementTree as ET

KEEP = {
    "Home", "Shorts", "Subscriptions", "You", "Kezdőlap", "Feliratkozások", "Te", "Search", "Keresés",
    "Notifications", "Értesítések", "YouTube", "More actions", "Action menu", "További műveletek", "Művelet menü",
    "Video player", "Expand Mini Player", "Pause video", "Next Video", "Clear", "Explore Menu", "Search YouTube",
    "Update setting", "Please Wait", "More", "Mind", "All", "Videók", "Videos", "Nem megnézett", "Unwatched",
    "Nemrég feltöltött", "Recently uploaded", "Élő", "Live", "Ma", "Today", "Bejegyzések", "Posts",
}
SUFFIXES = ["play Short", "rövid videó lejátszása", "play video", "videó lejátszása"]
KEEP_ATTRS = ["text", "resource-id", "class", "package", "content-desc", "clickable", "scrollable", "selected",
              "bounds", "visible-to-user"]


def clean(value, counter):
    if not value or value in KEEP:
        return value
    for suffix in SUFFIXES:
        if value.endswith(suffix):
            counter[0] += 1
            dash = "–" if "–" in value[-len(suffix) - 3:] else "-"
            return f"Item {counter[0]} {dash} {suffix}"
    counter[0] += 1
    return f"Text {counter[0]}"


def main(src, dst):
    tree = ET.parse(src)
    counter = [0]
    for node in tree.iter("node"):
        for key in list(node.attrib):
            if key not in KEEP_ATTRS:
                del node.attrib[key]
        for key in ("text", "content-desc"):
            if key in node.attrib:
                node.attrib[key] = clean(node.attrib[key], counter)
    ET.indent(tree, space=" ")
    tree.write(dst, encoding="utf-8", xml_declaration=True)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
