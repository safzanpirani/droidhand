package dev.droidhand;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

/**
 * The rows of a list, put together from several looks while it scrolls. Two rows of one look are
 * two rows, however alike they are. Of two looks a row is the same when it stands at the same
 * place of the list, which follows from how far the lines that both looks have were moved.
 */
final class Rows {
    private static final class Row {
        String line;
        final long top;
        final int left;
        final long source;
        Row(String line, long top, int left, long source) { this.line = line; this.top = top; this.left = left; this.source = source; }
    }

    private final List<Row> rows = new ArrayList<>();
    /** What the look before had in the list, where the list began then, and how far it had been scrolled. */
    private List<Outline.Line> last;
    private int lastTop;
    private long scrolled;
    /** Two looks had nothing in common, so rows between them may never have been seen. */
    boolean jumped;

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
            Integer way = moved(last, lastTop, all, list.top);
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
            String line = say(lines, l);
            long top = l.node.top + scrolled;
            Row same = null;
            for (Row r : had) {
                long off = Math.abs(r.top - top);
                boolean told = r.line.equals(line), box = r.source == l.node.source;
                if (off <= 3 && Math.abs(r.left - l.node.left) <= 3 && (told || box) || told && box && off * 2 < list.height()) { same = r; break; }
            }
            if (same != null) {
                had.remove(same);
                // A row that is cut at the lower edge lacks some of its words, and comes again.
                if (line.length() > same.line.length()) same.line = line;
                continue;
            }
            int at = rows.size();
            while (!first && at > 0 && rows.get(at - 1).top > top + 3) at--;
            rows.add(at, new Row(line, top, l.node.left, l.node.source));
            added++;
        }
        return added;
    }

    /** How far the lines went that both looks have; below zero is up. Null when they have none in common. */
    private static Integer moved(List<Outline.Line> old, int oldTop, List<Outline.Line> now, int top) {
        // A box with the same words counts most. Boxes are used again for other rows, and rows can be alike.
        for (int rule = 0; rule < 3; rule++) {
            TreeMap<Integer, Integer> votes = new TreeMap<>();
            for (Outline.Line a : old) for (Outline.Line b : now) {
                // Where a line begins that is cut at the upper edge is not told.
                if (a.node.top <= oldTop || b.node.top <= top || b.node.top > a.node.top || a.node.left != b.node.left) continue;
                boolean box = a.node.source == b.node.source, told = a.label().equals(b.label());
                if (rule == 0 ? box && told : rule == 1 ? told : box) votes.merge(b.node.top - a.node.top, 1, Integer::sum);
            }
            Integer best = null;
            int most = 0;
            for (int way : votes.keySet()) {
                int count = votes.get(way) + votes.getOrDefault(way - 1, 0) + votes.getOrDefault(way + 1, 0);
                if (count > most) { most = count; best = way; }
            }
            if (best != null) return best;
        }
        return null;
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
