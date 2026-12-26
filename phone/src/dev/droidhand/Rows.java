package dev.droidhand;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The rows of a list, put together from several looks while it scrolls. Two rows of one look are
 * two rows, however alike they are. Of two looks a row is the same when it says the same and stands
 * at the same place of the list, which follows from how far the words moved that both looks have.
 */
final class Rows {
    private static final class Row {
        final String line;
        final List<String> parts;
        final long top;
        final int left;
        /** It goes on below the edge of the list, so some of its words may be missing. */
        final boolean cut;

        Row(List<Outline.Line> lines, Outline.Line l, Node list, long scrolled) {
            line = say(lines, l);
            parts = l.name.isEmpty() ? inside(lines, l) : l.parts;
            top = l.node.top + scrolled;
            left = l.node.left;
            cut = l.node.bottom >= list.bottom;
        }

        /** Whether it stands at the place of `o` and says the same. Of two rows that are whole nothing may differ. */
        boolean is(Row o) {
            return Math.abs(top - o.top) <= 3 && Math.abs(left - o.left) <= 3 && (parts.equals(o.parts) || o.cut && parts.containsAll(o.parts) || cut && o.parts.containsAll(parts));
        }
    }

    private final List<Row> rows = new ArrayList<>();
    /** What the look before had in the list, where the list began then, and how far it had been scrolled. */
    private List<Outline.Line> last;
    private int lastTop;
    private long scrolled;
    /** Two looks had nothing in common, so rows between them may never have been seen. */
    boolean jumped;
    /** The list has not moved since the look before. */
    boolean stood;

    int size() { return rows.size(); }

    List<String> first(int count) {
        List<String> out = new ArrayList<>();
        for (Row r : rows) if (out.size() < count) out.add(r.line);
        return out;
    }

    /** Takes in what is on the screen now, and tells how many rows of it are new. */
    int look(List<Outline.Line> lines, Node list, String words) {
        List<Outline.Line> all = new ArrayList<>();
        for (Outline.Line l : lines) if (l.node != list && l.node.isInside(list)) all.add(l);
        boolean first = last == null;
        List<Outline.Line> here = of(lines, list, words);
        if (!first) {
            Integer way = moved(last, lastTop, all, list);
            stood = way != null && way == 0;
            if (way != null) scrolled -= way;
            else {
                jumped = true;
                scrolled += 2L * Math.max(1, list.height());
            }
        }
        last = all;
        lastTop = list.top;
        int added = 0;
        List<Row> had = new ArrayList<>(rows);
        for (Outline.Line l : here) {
            // A row that is cut at the upper edge was there in the look before.
            if (!first && list.moreBefore && l.node.top <= list.top) continue;
            Row row = new Row(lines, l, list, scrolled), same = null;
            for (Row r : had) if (row.is(r)) { same = r; break; }
            if (same != null) {
                had.remove(same);
                if (same.cut && row.parts.size() > same.parts.size()) rows.set(rows.indexOf(same), row);
                continue;
            }
            int at = rows.size();
            while (!first && at > 0 && rows.get(at - 1).top > row.top + 3) at--;
            rows.add(at, row);
            added++;
        }
        return added;
    }

    /** How far the lines went that both looks have; below zero is up. Null when it is not certain. */
    private static Integer moved(List<Outline.Line> old, int oldTop, List<Outline.Line> now, Node list) {
        Map<String, Outline.Line> was = single(old), is = single(now);
        TreeMap<Integer, Integer> votes = new TreeMap<>();
        for (String name : is.keySet()) if (was.containsKey(name)) {
            Node a = was.get(name).node, b = is.get(name).node;
            // Where a line begins that is cut at the upper edge is not told.
            if (a.top > oldTop && b.top > list.top && b.top <= a.top && a.left == b.left) votes.merge(b.top - a.top, 1, Integer::sum);
        }
        // A title can stay where it is while the rows below it move.
        if (votes.size() > 1) votes.remove(0);
        Integer best = null;
        for (int way : votes.keySet()) if (best == null || votes.get(way) > votes.get(best)) best = way;
        if (best == null) return null;
        // It is no proof either when the rows that would still be there are not. When nothing moved, all of them are.
        int found = 0, missing = 0;
        for (String name : was.keySet()) {
            Node a = was.get(name).node, b = is.containsKey(name) ? is.get(name).node : null;
            if (a.top <= oldTop || a.top + best <= list.top || a.bottom + best > list.bottom) continue;
            if (b != null && Math.abs(b.top - a.top - best) <= 1) found++; else missing++;
        }
        return best == 0 ? missing == 0 ? best : null : found > missing ? best : null;
    }

    /** The lines with a name that no other line of the look has, such as the button of every row. */
    private static Map<String, Outline.Line> single(List<Outline.Line> lines) {
        Map<String, Outline.Line> out = new HashMap<>();
        Set<String> twice = new HashSet<>();
        for (Outline.Line l : lines) if (!l.name.isEmpty() && out.put(l.label(), l) != null) twice.add(l.label());
        out.keySet().removeAll(twice);
        return out;
    }

    /** The list that has the rows: a page that scrolls as a whole can have a search field and, below it, a list of its own. */
    static Node inner(List<Outline.Line> lines, Node page) {
        Node best = page;
        int most = page == null ? 0 : of(lines, page, "").size();
        for (Outline.Line l : lines) {
            Node n = l.node;
            if (page == null || !n.scrollable || n.editable || n == page || !n.isInside(page) || n.width() * 10 < page.width() * 9) continue;
            List<Outline.Line> rows = of(lines, n, "");
            // What lies side by side is a shelf.
            if (rows.size() > most && rows.get(0).node.top < rows.get(rows.size() - 1).node.top) { best = n; most = rows.size(); }
        }
        return best;
    }

    /** The rows of a list: what lies directly in it and has words. */
    static List<Outline.Line> of(List<Outline.Line> lines, Node list, String words) {
        List<Outline.Line> all = new ArrayList<>();
        int depth = -1, top = Integer.MAX_VALUE;
        for (Outline.Line l : lines) {
            if (l.node == list) { depth = l.depth; continue; }
            if (depth < 0 && !list.scrollable && l.node.isInside(list)) depth = l.depth - 1;
            if (depth < 0) continue;
            if (l.depth <= depth) break;
            if (l.name.isEmpty() && (!l.node.isActionable() || inside(lines, l).isEmpty()) || !words.isEmpty() && !say(lines, l).toLowerCase(Locale.ROOT).contains(words)) continue;
            top = Math.min(top, l.depth);
            all.add(l);
        }
        List<Outline.Line> rows = new ArrayList<>();
        boolean touch = false;
        for (Outline.Line l : all) touch |= l.depth == top && l.role.matches("Item|Link|Switch|CheckBox|RadioButton");
        for (Outline.Line l : all) if (l.depth == top && (!touch || l.role.matches("Item|Link|Switch|CheckBox|RadioButton"))) rows.add(l);
        return rows;
    }

    /** A row with many words has them in lines of their own. */
    private static String say(List<Outline.Line> lines, Outline.Line l) {
        if (!l.name.isEmpty()) return l.says();
        return new Outline.Line(l.node, l.depth, l.role, inside(lines, l), l.value, l.states).says();
    }

    private static List<String> inside(List<Outline.Line> lines, Outline.Line l) {
        List<String> parts = new ArrayList<>();
        for (Outline.Line o : lines) if (o != l && o.node.isInside(l.node)) parts.addAll(o.parts);
        return parts;
    }
}
