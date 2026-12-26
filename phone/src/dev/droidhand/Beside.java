package dev.droidhand;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The words of the row that each line of one look stands in: by them the "Remove" of one row is
 * told from the "Remove" of the next, when an app shows another row in the same boxes. What belongs
 * to a row is not always clear. Then more is taken than less, because a press that is refused costs
 * one more look, and a press in another row can cost anything.
 */
final class Beside {
    /** How many of it are wanted, which may change while a row stays the same. */
    private static final Pattern QUANTITY = Pattern.compile("(?i)(qty|quantity)\\W*\\d{1,3}"), QUANTITY_WORD = Pattern.compile("(?i)(qty|quantity)\\W*"), COUNT = Pattern.compile("\\d{1,3}"),
        LESS = Pattern.compile("(?i)[-−–]|minus|(decrease|reduce)\\b.*"), MORE = Pattern.compile("(?i)\\+|plus|increase\\b.*");
    /** A timer may run on when a button for timers stands beside it, and as fast as time goes by. An iPhone 6S is none. */
    private static final Pattern CLOCK = Pattern.compile("[-−]?(?:(?:(\\d+):)?(\\d+):)?(\\d\\d?)(?:[.,]\\d+)?"),
        UNITS = Pattern.compile("(?i)(?:(\\d+) ?h(?:(?:ou)?rs?)?,? ?)?(?:(\\d+) ?m(?:in(?:ute)?s?)?,? ?)?(\\d+) ?s(?:ec(?:ond)?s?)?"),
        FOR_TIMERS = Pattern.compile("(?i)(pause|resume|stop|start|reset)( timer| stopwatch)?"), RUNS = Pattern.compile("(?i)\\d:\\d\\d|\\d ?s(ec(ond)?s?)?\\b");
    /** A key of a calculator or a phone: one character, and the letters under a digit. */
    private static final Pattern KEY = Pattern.compile("[\\d*#][, ]*[A-Z+ ]*");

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
        /** The timers that were left out, in seconds. */
        final List<Integer> clocks;

        Text(String settled, String all, boolean tells, boolean names, List<Integer> clocks) {
            this.settled = settled;
            this.all = all;
            this.tells = tells;
            this.names = names;
            this.clocks = clocks;
        }
    }

    private final Map<List<Object>, Text> read = new HashMap<>();
    private final Map<List<Object>, Integer> count = new HashMap<>();
    private final Map<Node, String> headings = new IdentityHashMap<>();
    /** How many keys a page has. */
    private final Map<Node, Integer> keys = new IdentityHashMap<>();

    private Beside(List<Outline.Line> lines) {
        this.lines = lines;
        int size = lines.size();
        page = new Node[size];
        before = new int[size];
        after = new int[size];
        spans = new int[size][];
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
        for (int i = 0; i < size; i++) if (isKey(i)) keys.merge(page[i], 1, Integer::sum);
        for (int i = 0; i < size; i++) if ((spans[i] = span(i)) != null) {
            count.merge(key(i, true), 1, Integer::sum);
            count.merge(key(i, false), 1, Integer::sum);
        }
    }

    /** Notes for each line what its row says. */
    static void tell(List<Outline.Line> lines) {
        Beside b = new Beside(lines);
        for (int i = 0; i < lines.size(); i++) {
            lines.get(i).row = "";
            lines.get(i).clocks = List.of();
            if (b.spans[i] != null) b.row(i, lines.get(i));
        }
        for (int i = 0; i < lines.size(); i++) if (!isPage(lines.get(i).node)) lines.get(i).row += b.heading(b.page[i]);
    }

    private void row(int i, Outline.Line l) {
        Text says = read(i, spans[i]);
        // Two rows that differ in nothing but a timer or a quantity are told apart by that, and equal ones by their place.
        boolean tells = says.tells || isInNamed(i), one = count.get(key(i, true)) == 1 && (tells || !says.clocks.isEmpty());
        l.row = one ? says.settled : says.all;
        if (one) l.clocks = says.clocks;
        int alike = count.get(key(i, false));
        if (!tells || alike > 1) l.row += " @" + l.node.left + "," + l.node.top + " of " + alike;
        // What stands in the fields is what a button like "Pay" confirms.
        if (l.node.isActionable() && Outline.weighty(l.name)) for (int j = 0; j < lines.size(); j++) {
            Node n = lines.get(j).node;
            if (j == i || n.window != l.node.window || twin(i) && (j < spans[i][0] || j > spans[i][1]) || !n.editable && !n.checkable && !n.isSlider()) continue;
            l.row += ", " + lines.get(j).label() + " = " + lines.get(j).value + " " + n.error + (n.checkable && n.checked >= 0 && !n.lookedAt ? n.checked : "");
        }
    }

    /** The words above a list, back to the list before it: a shelf shows the same milk in another store. */
    private String heading(Node list) {
        int at = isPage(list) ? boxes.get(list)[0] : 0;
        if (lines.get(at).node != list || page[at] == list) return "";
        String known = headings.get(list);
        if (known != null) return known;
        StringBuilder out = new StringBuilder();
        for (int j = at - 1; j >= 0 && !(page[j] == page[at] && isPage(lines.get(j).node)); j--) if (page[j] == page[at] && tells(j) && !RUNS.matcher(lines.get(j).name).find()) out.append(", below ").append(lines.get(j).name);
        headings.put(list, known = out + heading(page[at]));
        return known;
    }

    /** The first and the last line of the row that a control stands in. Null when its own name says all that the row says. */
    private int[] span(int i) {
        Outline.Line l = lines.get(i);
        Node n = l.node, c = n;
        boolean twin = twin(i), list = isPage(page[i]) && !(page[i].children.size() == 1 && page[i].className.matches(".*(ScrollView|WebView)"));
        if (isPage(n) || isKey(i) && keys.get(page[i]) >= 10) return null;
        int tall = page[i].height();
        // The largest box that has no other control of this name; without such a control, a row of the list or a part of the page.
        while (c.parent != null && c != page[i] && c.parent != page[i] && !holdsTwin(c.parent, i) && (twin || list || c.parent.height() * 2 <= tall)) c = c.parent;
        int[] box = boxes.get(c), around = c == page[i] || c.parent == null ? box : boxes.get(c.parent);
        // Words that stand loose beside a box or a control can be the name of what is in it.
        int[] with = { loose(i, c, box[0] - 1, -1, around), loose(i, c, box[1] + 1, 1, around) };
        boolean loose = with[0] < box[0] || with[1] > box[1];
        if ((c != n || l.name.isEmpty()) && (read(i, box).names || isInNamed(i))) return with;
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

    /** The last line, from `j` on, of what stands beside `c` and is only words or figures, such as an account or a price, and no row of its own. */
    private int loose(int i, Node c, int j, int step, int[] around) {
        int last = j - step;
        while (j >= around[0] && j <= around[1]) {
            if (page[j] != page[i] || c.isInside(lines.get(j).node)) { j += step; continue; }
            boolean says = false;
            int[] box = box(j, c);
            for (int k = box[0]; k <= box[1]; k++) {
                if (lines.get(k).node.isActionable() || isPage(lines.get(k).node)) return last;
                says |= lines.get(k).name.codePoints().anyMatch(Character::isLetterOrDigit);
            }
            if (says) last = step < 0 ? box[0] : box[1];
            j = step < 0 ? box[0] - 1 : box[1] + 1;
        }
        return last;
    }

    private Text read(int i, int[] span) {
        List<Object> key = List.of(page[i], span[0], span[1]);
        Text text = read.get(key);
        if (text != null) return text;
        List<String> settled = new ArrayList<>(), all = new ArrayList<>();
        List<Integer> clocks = new ArrayList<>();
        boolean tells = false, names = false, runs = false;
        for (int j = span[0]; j <= span[1]; j++) runs |= page[j] == page[i] && isNamed(j, FOR_TIMERS, true);
        for (int j = span[0]; j <= span[1]; j++) if (page[j] == page[i]) {
            boolean told = tells(j);
            tells |= told;
            names |= told && !twin(j);
            for (String p : lines.get(j).parts) {
                Integer clock = runs ? seconds(p) : null;
                if (clock != null) clocks.add(clock);
                settled.add(clock != null || isQuantity(j, p) ? "#" : p);
                all.add(p);
            }
        }
        read.put(key, text = new Text(String.join(", ", settled), String.join(", ", all), tells, names, clocks));
        return text;
    }

    private boolean isQuantity(int j, String part) {
        return QUANTITY.matcher(part).matches() || COUNT.matcher(part).matches() && (isNamed(j - 1, QUANTITY_WORD, false) || isNamed(j - 1, LESS, true) && isNamed(j + 1, MORE, true));
    }

    /** What a timer shows, below zero when it is over, or null when it is none. In its last minute it may show the seconds alone. */
    private static Integer seconds(String part) {
        for (Pattern p : new Pattern[] { CLOCK, UNITS }) {
            Matcher m = p.matcher(part);
            if (part.length() > 40 || !m.matches()) continue;
            int all = 0;
            for (int g = 1; g <= 3; g++) all = all * 60 + (m.group(g) == null || m.group(g).length() > 4 ? 0 : Integer.parseInt(m.group(g)));
            return "-−".indexOf(part.charAt(0)) < 0 ? all : -all;
        }
        return null;
    }

    private boolean isKey(int i) {
        Outline.Line l = lines.get(i);
        return l.node.isActionable() && !twin(i) && !Outline.weighty(l.name) && (l.name.codePointCount(0, l.name.length()) == 1 || KEY.matcher(l.name).matches() || Outline.isSign(l.name));
    }

    /** Whether a control stands in something that is pressed as a whole and has a name of its own, as the switch in a row of settings. */
    private boolean isInNamed(int i) {
        for (Node p = lines.get(i).node.parent; p != null && p != page[i]; p = p.parent) {
            int at = boxes.get(p)[0];
            if (lines.get(at).node == p && p.isActionable() && lettered(lines.get(at).name) && !twin(at)) return true;
        }
        return false;
    }

    private boolean isNamed(int j, Pattern name, boolean control) {
        return j >= 0 && j < lines.size() && lines.get(j).node.isActionable() == control && name.matcher(lines.get(j).name).matches();
    }

    /** Whether a line is text that can say what a row is about. What a button is called says it of every row. */
    private boolean tells(int j) {
        Outline.Line l = lines.get(j);
        if (l.node.isActionable() || isPage(l.node)) return false;
        for (String p : l.parts) if (lettered(p) && seconds(p) == null && !QUANTITY.matcher(p).matches() && !QUANTITY_WORD.matcher(p).matches()) return true;
        return false;
    }

    private List<Object> key(int i, boolean settled) { return List.of(page[i], lines.get(i).label(), settled, settled ? read(i, spans[i]).settled : read(i, spans[i]).all); }
    private List<Object> called(int i) { return List.of(page[i], lines.get(i).label()); }
    private boolean twin(int i) { return before[i] >= 0 || after[i] < lines.size(); }
    private boolean holdsTwin(Node n, int i) { int[] box = boxes.get(n); return box[0] <= before[i] || box[1] >= after[i]; }
    private static boolean isPage(Node n) { return n.scrollable && !n.editable; }

    private static boolean lettered(String s) {
        for (int i = 0; i < s.length(); i += Character.charCount(s.codePointAt(i))) if (Character.isLetter(s.codePointAt(i))) return true;
        return false;
    }
}
