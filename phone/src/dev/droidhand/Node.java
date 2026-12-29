package dev.droidhand;

import java.util.ArrayList;
import java.util.List;

/** One control as the phone reports it, without any Android type, so the listing can be tested anywhere. */
final class Node {
    /** The control's own number inside its app, stable while it exists. */
    long source;
    int window;
    String className = "";
    /** What the app calls this kind of control, such as "heading" or "link". */
    String roleHint = "";
    String text = "";
    String description = "";
    String hint = "";
    String state = "";
    String id = "";
    String error = "";
    boolean clickable, longClickable, checkable, editable, scrollable, enabled = true, visible = true;
    /** Whether a list says it can go on or back. */
    boolean moreAfter, moreBefore;
    boolean selected, focused, password, heading, expandable, collapsible, web;
    /** 0 off, 1 on, 2 partly, -1 when the app does not say. */
    int checked;
    /** A page that is zoomed in and goes on to the side. */
    boolean wide;
    /** A window lies over it. */
    boolean covered;
    /** What lies over it is the keyboard. */
    boolean underKeys;
    /** The state was seen in a picture and not told by the app. */
    boolean lookedAt;
    boolean hasRange;
    float rangeMin, rangeMax, rangeValue;
    int rangeType;
    int left, top, right, bottom;
    /** When its parent draws it among the parent's other children. 0 when the app does not say. */
    int order;
    /** Rows a list says it has, or -1. */
    int rows = -1;
    /** Columns a list says it has. */
    int columns;
    Node parent;
    final List<Node> children = new ArrayList<>();
    /** The Android object this was read from. */
    Object handle;

    /** Do not keep password characters in a listing, a raw tree or a saved value. */
    void hidePassword() {
        if (password) text = description = state = error = roleHint = "";
    }

    boolean isImage() { return className.endsWith("ImageView") || className.endsWith("Image"); }
    boolean isSlider() { return (className.endsWith("SeekBar") || className.endsWith("RatingBar") || className.endsWith("Slider")); }
    boolean isActionable() { return clickable || longClickable || checkable || editable || isSlider(); }
    boolean contains(int x, int y) { return x >= left && x < right && y >= top && y < bottom; }
    /** Whether turning it brings another page of the app, as its tabs do. That is no way to look for something further down. */
    boolean isPager() {
        if (className.endsWith("ViewPager") || className.endsWith("ViewPager2")) return true;
        // The newer kind of pager holds a list of rows of which each fills all of it.
        if (!className.endsWith("RecyclerView")) return false;
        // Rows one below the other are a list, also where one long row fills it, unless a pager holds them.
        if (rows > 1 && columns <= 1) return parent != null && parent.className.endsWith("ViewPager");
        int shown = 0;
        for (Node c : children) if (c.visible) { shown++; if (c.width() < width() * .95 || c.height() < height() * .95) return false; }
        return shown == 1;
    }

    /** Whether a list goes on to the side: all it shows stands in one row. A row of categories, for example. */
    boolean isSideways() {
        if (className.endsWith("HorizontalScrollView") || rows == 1 && columns > 1) return true;
        if (rows > 1) return false;
        Node box = this;
        while (box.children.size() == 1) box = box.children.get(0);
        Node last = null;
        int shown = 0;
        for (Node c : box.children) {
            if (!c.visible || c.width() <= 0) continue;
            if (last != null && (c.left < last.right - last.width() / 4 || c.top >= last.bottom || c.bottom <= last.top)) return false;
            last = c;
            shown++;
        }
        return shown > 1;
    }

    int width() { return right - left; }
    int height() { return bottom - top; }

    /** Whether this is drawn over `other`, which it neither contains nor lies in. Both are of one window, and this one comes later in the tree or not. */
    boolean isOver(Node other, boolean later) {
        Node a = this, b = other;
        int up = a.depth() - b.depth();
        for (; up > 0; up--) a = a.parent;
        for (; up < 0; up++) b = b.parent;
        while (a.parent != b.parent) { a = a.parent; b = b.parent; }
        return a.order == b.order ? later : a.order > b.order;
    }

    private int depth() {
        int d = 0;
        for (Node n = parent; n != null; n = n.parent) d++;
        return d;
    }

    boolean isInside(Node ancestor) {
        for (Node n = this; n != null; n = n.parent) if (n == ancestor) return true;
        return false;
    }

    private boolean says() { return !(text + description).isBlank(); }

    /** Whether another page of the same window is drawn over this, as some apps put a search over the page it began on. */
    boolean isBehind() {
        if (covered) return !underKeys;
        int x = (left + right) / 2, y = (top + bottom) / 2;
        for (Node a = this; a.parent != null; a = a.parent) {
            boolean later = false;
            for (Node o : a.parent.children) {
                if (o == a) { later = true; continue; }
                if (!o.visible || !o.contains(x, y) || !(o.order == a.order ? later : o.order > a.order)) continue;
                // Words at the same spot, or words from top to bottom: a bar with nothing below it is no page.
                if (o.saysAt(x, y) || o.width() * 10 >= a.width() * 9 && Integer.bitCount(o.bands(o.top, Math.max(1, o.height()))) >= 7) return true;
            }
        }
        return false;
    }

    private boolean saysAt(int x, int y) {
        if (visible && says() && children.isEmpty() && contains(x, y)) return true;
        for (Node c : children) if (c.saysAt(x, y)) return true;
        return false;
    }

    /** In which of twelve bands from top to bottom something is said. */
    private int bands(int from, int height) {
        int all = 0;
        if (visible && says()) for (int i = 0; i < 12; i++) if (top < from + (i + 1) * height / 12 && bottom > from + i * height / 12) all |= 1 << i;
        for (Node c : children) all |= c.bands(from, height);
        return all;
    }

    /** The row of a list or the card that this belongs to: up to what can be pressed as a whole, or has others of its kind beside it. */
    Node row(int tallest) {
        Node n = this;
        while (!n.isActionable() && n.parent != null && !n.parent.scrollable && n.parent.height() <= tallest && !n.isOneOfMany()) n = n.parent;
        return n;
    }

    private boolean isOneOfMany() {
        if (children.isEmpty()) return false;
        for (Node o : parent.children) if (o != this && o.className.equals(className) && Math.abs(o.width() - width()) <= 2 && o.bands(o.top, Math.max(1, o.height())) != 0) return true;
        return false;
    }
}
