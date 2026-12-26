package dev.droidhand;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The words of the row that each line of one look stands in: by them the "Remove" of one row is
 * told from the "Remove" of the next, when an app shows another row in the same boxes. What belongs
 * to a row is not always clear. Then more is taken than less, because a press that is refused costs
 * one more look, and a press in another row can cost anything.
 */
final class Beside {
    /** The only things in a row that may change while it stays the same row: a timer that runs, and how many of it are wanted. */
    private static final Pattern TIMER = Pattern.compile("(?i)(\\d+ ?h((ou)?rs?)?,? ?)?(\\d+ ?m(in(ute)?s?)?,? ?)?\\d+ ?s(ec(ond)?s?)?"),
        QUANTITY = Pattern.compile("(?i)(qty|quantity)\\W*\\d{1,3}"), QUANTITY_WORD = Pattern.compile("(?i)(qty|quantity)\\W*"), COUNT = Pattern.compile("\\d{1,3}"),
        LESS = Pattern.compile("(?i)[-−–]|minus|(decrease|reduce)\\b.*"), MORE = Pattern.compile("(?i)\\+|plus|increase\\b.*");

    private final List<Outline.Line> lines;
    /** The list or page that each line scrolls with, or its window. What is in a list inside another one does not speak for the outer one. */
    private final Node[] page;
    /** The first and the last line in each box. The lines are in the order of the tree, so all between them are in it too. */
    private final Map<Node, int[]> boxes = new IdentityHashMap<>();
    /** The nearest lines before and after in the same page that are called the same: -1 and the number of lines when there are none. */
    private final int[] before, after;
    private final int[][] spans;
    /** What the lines of a page say from one to another: with the things that may change left out, and as it stands. */
    private static final class Text {
        final String settled, all;
        /** Whether something in it can say what a row is about, and whether one such thing stands nowhere else. */
        final boolean tells, names;
        Text(String settled, String all, boolean tells, boolean names) { this.settled = settled; this.all = all; this.tells = tells; this.names = names; }
    }

    private final Map<List<Object>, Text> read = new HashMap<>();
    private final Map<List<Object>, Integer> count = new HashMap<>();
    private final String[] rows;

    private Beside(List<Outline.Line> lines) {
        this.lines = lines;
        int size = lines.size();
        page = new Node[size];
        before = new int[size];
        after = new int[size];
        spans = new int[size][];
        rows = new String[size];
        Map<List<Object>, Integer> last = new HashMap<>();
        for (int i = 0; i < size; i++) {
            Node top = lines.get(i).node;
            for (Node n = top; n != null; n = n.parent) {
                int[] box = boxes.get(n);
                if (box == null) boxes.put(n, new int[] { i, i }); else box[1] = i;
                top = n;
                if (page[i] == null && n != lines.get(i).node && isPage(n)) page[i] = n;
            }
            if (page[i] == null) page[i] = top;
            // A page that has the whole window is in no row.
            Integer twin = page[i] == lines.get(i).node ? null : last.put(called(i), i);
            before[i] = twin == null ? -1 : twin;
            after[i] = size;
            if (twin != null) after[twin] = i;
        }
        for (int i = 0; i < size; i++) if ((spans[i] = span(i)) != null) {
            count.merge(key(i, true), 1, Integer::sum);
            count.merge(key(i, false), 1, Integer::sum);
        }
    }

    /** Notes for each line what its row says. */
    static void tell(List<Outline.Line> lines) {
        Beside b = new Beside(lines);
        for (int i = 0; i < lines.size(); i++) lines.get(i).row = isPage(lines.get(i).node) ? "" : b.row(i);
    }

    private String row(int i) {
        if (rows[i] != null) return rows[i];
        String row = "";
        if (spans[i] != null) {
            Text says = read(i, spans[i]);
            // Two rows that differ in nothing but a timer or a quantity are told apart by that, and equal ones by their place.
            row = says.tells && count.get(key(i, true)) == 1 ? says.settled : says.all;
            int alike = count.get(key(i, false));
            Node n = lines.get(i).node;
            if (!says.tells || alike > 1) row += " @" + n.left + "," + n.top + " of " + alike;
        }
        // A list in a list belongs to a row of the outer one.
        int[] list = boxes.get(page[i]);
        if (isPage(page[i]) && lines.get(list[0]).node == page[i] && page[list[0]] != page[i] && isPage(page[list[0]])) row += ", in " + row(list[0]);
        return rows[i] = row;
    }

    /** The first and the last line of the row that a control stands in. Null when its own name says all that the row says. */
    private int[] span(int i) {
        Outline.Line l = lines.get(i);
        Node n = l.node, c = n;
        boolean twin = before[i] >= 0 || after[i] < lines.size(), list = isPage(page[i]) && !(page[i].children.size() == 1 && page[i].className.matches(".*(ScrollView|WebView)"));
        int tall = page[i].height();
        // The largest box that has no other control of this name; without such a control, a row of the list or a part of the page.
        while (c.parent != null && c != page[i] && c.parent != page[i] && !holdsTwin(c.parent, i) && (twin || list || c.parent.height() * 2 <= tall)) c = c.parent;
        int[] box = boxes.get(c), around = c == page[i] || c.parent == null ? box : boxes.get(c.parent);
        // Words that stand loose beside a box or a control can be the name of what is in it.
        boolean loose = loose(i, c, box[0] - 1, -1, around) || loose(i, c, box[1] + 1, 1, around);
        if ((c != n || l.name.isEmpty()) && read(i, box).names && !loose) return box;
        if (!twin && !l.name.isEmpty() && l.role.matches("Item|Switch|CheckBox|RadioButton|Tab|Edit") && lettered(l.name) && !Outline.weighty(l.name)
            && (l.parts.size() > 1 || !loose && n.width() * 2 > page[i].width())) return null;
        // All from the one before to the one after of its name: the words of its row are among them, on whichever side they stand.
        return new int[] { before[i] >= around[0] ? Math.min(box[0], box(before[i], c)[1] + 1) : around[0], after[i] <= around[1] ? Math.max(box[1], box(after[i], c)[0] - 1) : around[1] };
    }

    /** The first and the last line of what stands beside `c` and holds line `i`. */
    private int[] box(int i, Node c) {
        Node o = lines.get(i).node;
        while (o.parent != null && o.parent != c.parent) o = o.parent;
        return boxes.get(o);
    }

    private boolean loose(int i, Node c, int j, int step, int[] around) {
        while (j >= around[0] && j <= around[1] && (page[j] != page[i] || c.isInside(lines.get(j).node))) j += step;
        return j >= around[0] && j <= around[1] && lines.get(j).node.parent == c.parent && tells(j);
    }

    private Text read(int i, int[] span) {
        List<Object> key = List.of(page[i], span[0], span[1]);
        Text text = read.get(key);
        if (text != null) return text;
        List<String> settled = new ArrayList<>(), all = new ArrayList<>();
        boolean tells = false, names = false;
        for (int j = span[0]; j <= span[1]; j++) if (page[j] == page[i]) {
            boolean told = tells(j);
            tells |= told;
            names |= told && before[j] < 0 && after[j] == lines.size();
            for (String p : lines.get(j).parts) {
                settled.add(settled(j, p));
                all.add(p);
            }
        }
        read.put(key, text = new Text(String.join(", ", settled), String.join(", ", all), tells, names));
        return text;
    }

    /** What may change in its row without making another row of it is left out. */
    private String settled(int j, String part) {
        if (COUNT.matcher(part).matches() && (isNamed(j - 1, QUANTITY_WORD, false) || isNamed(j - 1, LESS, true) && isNamed(j + 1, MORE, true))) return "#";
        return settled(part);
    }

    static String settled(String part) { return TIMER.matcher(part).matches() || QUANTITY.matcher(part).matches() ? "#" : part; }

    private boolean isNamed(int j, Pattern name, boolean control) {
        return j >= 0 && j < lines.size() && lines.get(j).node.isActionable() == control && name.matcher(lines.get(j).name).matches();
    }

    /** Whether a line is text that can say what a row is about. What a button is called says it of every row. */
    private boolean tells(int j) {
        Outline.Line l = lines.get(j);
        if (l.node.isActionable() || isPage(l.node)) return false;
        for (String p : l.parts) if (lettered(p) && settled(p).equals(p) && !QUANTITY_WORD.matcher(p).matches()) return true;
        return false;
    }

    private List<Object> key(int i, boolean settled) { return List.of(page[i], lines.get(i).label(), settled, settled ? read(i, spans[i]).settled : read(i, spans[i]).all); }
    private List<Object> called(int i) { return List.of(page[i], lines.get(i).label()); }
    private boolean holdsTwin(Node n, int i) { int[] box = boxes.get(n); return box[0] <= before[i] || box[1] >= after[i]; }
    private static boolean isPage(Node n) { return n.scrollable && !n.editable; }

    private static boolean lettered(String s) {
        for (int i = 0; i < s.length(); i += Character.charCount(s.codePointAt(i))) if (Character.isLetter(s.codePointAt(i))) return true;
        return false;
    }
}
