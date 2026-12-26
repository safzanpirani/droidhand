package dev.droidhand;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * What stands beside each line of one look: the words by which the "Remove" of one row is told
 * from the "Remove" of the next. Some apps have a box for each row; others put the words and
 * the buttons of all rows side by side into one.
 */
final class Beside {
    /** Where the words of a row are: in a box around the control, and in so many lines before and after that box. */
    static final class Reach {
        final boolean boxed;
        final long box;
        final int before, after;

        Reach(Node box, Node control, int before, int after) {
            this.boxed = box != control;
            this.box = box.source;
            this.before = before;
            this.after = after;
        }
    }

    /** `names` have letters and say what a row is. `figures` may count on while the row stays the same. */
    static final class Words {
        final String names, figures, all;

        Words(List<String> parts) {
            List<String> letters = new ArrayList<>(), rest = new ArrayList<>();
            for (String p : parts) (lettered(p) ? letters : rest).add(p);
            names = String.join("\n", letters);
            figures = String.join("\n", rest);
            all = String.join(", ", parts);
        }
    }

    private final List<Outline.Line> lines;
    /** The first and the last line in each box. The lines are in the order of the tree, so all between them are in it too. */
    private final Map<Node, int[]> boxes = new IdentityHashMap<>();
    private final Map<Node, Boolean> many = new IdentityHashMap<>();
    /** The nearest lines before and after that are called the same: -1 and the number of lines when there are none. */
    private final int[] before, after;
    /** The largest box around each line that has twins which holds none of them. */
    private final Node[] own;
    /** The name of each line, with its window. */
    private final String[] called;
    private final Reach[] reach;
    private final Words[] words;
    private final Map<String, Integer> named = new HashMap<>(), said = new HashMap<>();

    Beside(List<Outline.Line> lines) {
        this.lines = lines;
        int size = lines.size();
        before = new int[size];
        after = new int[size];
        own = new Node[size];
        called = new String[size];
        reach = new Reach[size];
        words = new Words[size];
        Map<String, Integer> last = new HashMap<>();
        for (int i = 0; i < size; i++) {
            for (Node n = lines.get(i).node; n != null; n = n.parent) {
                int[] box = boxes.get(n);
                if (box == null) boxes.put(n, new int[] { i, i }); else box[1] = i;
            }
            called[i] = lines.get(i).node.window + "/" + lines.get(i).label();
            Integer twin = last.put(called[i], i);
            before[i] = twin == null ? -1 : twin;
            after[i] = size;
            if (twin != null) after[twin] = i;
        }
        for (int i = 0; i < size; i++) {
            Node c = lines.get(i).node;
            if (twin(i) && !holdsTwin(c, i)) while (c.parent != null && !c.parent.scrollable && !holdsTwin(c.parent, i)) c = c.parent;
            own[i] = c;
        }
        for (int i = 0; i < size; i++) words[i] = read(i, reach[i] = reach(i));
        count();
        // A box that says the same as the box of a twin, such as two keys with a number between them, does not tell the rows apart.
        for (int i = 0; i < size; i++) if (reach[i] != null && twin(i) && named.get(called[i] + "\n" + words[i].names) > 1) {
            words[i] = read(i, reach[i] = between(i));
        }
        count();
    }

    private void count() {
        named.clear();
        said.clear();
        for (int i = 0; i < words.length; i++) {
            named.merge(called[i] + "\n" + words[i].names, 1, Integer::sum);
            said.merge(called[i] + "\n" + words[i].all, 1, Integer::sum);
        }
    }

    Reach reach(int i, Reach was) { return was == null || twin(i) ? reach[i] : was; }
    Words words(int i) { return words[i]; }

    /** What stands beside a line within a reach that was chosen in this look or in an earlier one. Null when that box is gone. */
    Words words(int i, Reach r) { return r == reach[i] ? words[i] : read(i, r); }

    /** Whether no other line of the same name stands beside the same names. */
    boolean only(int i) { return named.get(called[i] + "\n" + words[i].names) == 1; }

    /** Whether nothing that is said tells this line from another one, so that only its place does. */
    boolean alike(int i) {
        Outline.Line l = lines.get(i);
        if (isPage(l)) return false;
        return said.get(called[i] + "\n" + words[i].all) > 1 || l.name.isEmpty() && words[i].all.isEmpty() && item(l.node) != null;
    }

    private Words read(int i, Reach r) {
        List<String> parts = new ArrayList<>();
        if (r == null) return new Words(parts);
        Node n = lines.get(i).node, c = box(i, r);
        if (c == null) return null;
        int[] box = boxes.get(c);
        for (int j = box[0]; j <= box[1]; j++) if (tells(i, j)) parts.addAll(lines.get(j).parts);
        for (int j = box[0] - 1, left = r.before; j >= 0 && left > 0; j--) if (isOther(n, j)) { parts.addAll(lines.get(j).parts); left--; }
        for (int j = box[1] + 1, left = r.after; j < lines.size() && left > 0; j++) if (isOther(n, j)) { parts.addAll(lines.get(j).parts); left--; }
        return new Words(parts);
    }

    private Node box(int i, Reach r) {
        Node c = lines.get(i).node;
        if (r.boxed) do c = c.parent; while (c != null && c.source != r.box);
        return c;
    }

    private Reach reach(int i) {
        Outline.Line l = lines.get(i);
        Node n = l.node;
        if (isPage(l) || holdsTwin(n, i)) return null;
        if (twin(i)) return says(own[i], i) ? new Reach(own[i], n, 0, 0) : between(i);
        Node item = item(n);
        if (item != null) return beside(i, item);
        int tall = root(n).height();
        for (Node c = n; c.parent != null && !c.parent.scrollable && c.height() * 2 <= tall; c = c.parent) if (isOneOfMany(c) && says(c, i)) return new Reach(c, n, 0, 0);
        return Outline.weighty(l.name) ? beside(i, n) : null;
    }

    /** With the lines that stand at the height of the control, without a gap in the order of the lines. */
    private Reach beside(int i, Node c) {
        int[] box = boxes.get(c);
        Node n = lines.get(i).node;
        int b = 0, a = 0;
        for (int j = box[0] - 1; j >= 0; j--) if (isOther(n, j)) { if (!level(n, j)) break; b++; }
        for (int j = box[1] + 1; j < lines.size(); j++) if (isOther(n, j)) { if (!level(n, j)) break; a++; }
        return new Reach(c, n, b, a);
    }

    /** With the lines between this one and the next of its name, on the side where the words of its row are. */
    private Reach between(int i) {
        Node n = lines.get(i).node, c = own[i], p = c.parent == null ? c : c.parent;
        int[] box = boxes.get(c), around = boxes.get(p);
        boolean from = before[i] >= around[0], to = after[i] <= around[1];
        int b = others(n, from ? boxes.get(own[before[i]])[1] + 1 : around[0], box[0] - 1), a = others(n, box[1] + 1, to ? boxes.get(own[after[i]])[0] - 1 : around[1]);
        // The first row begins somewhere below a title. It is taken to have as many lines as the next.
        if (!from) b = Math.min(b, to ? a : beside(i, c).before);
        if (!to) a = Math.min(a, from ? b : beside(i, c).after);
        int next = box[1] + 1, last = box[0] - 1;
        while (last >= around[0] && !isOther(n, last)) last--;
        if (last >= around[0] && level(n, last)) a = 0;
        else if (next <= around[1] && level(n, next)) b = 0;
        return new Reach(c, n, b, a);
    }

    private int others(Node n, int from, int to) {
        int count = 0;
        for (int j = from; j <= to; j++) if (isOther(n, j)) count++;
        return count;
    }

    /** Whether line `j` is of the same window and not a box around the control. */
    private boolean isOther(Node n, int j) { return lines.get(j).node.window == n.window && !n.isInside(lines.get(j).node); }

    private boolean level(Node n, int j) {
        Node o = lines.get(j).node;
        int m = (o.top + o.bottom) / 2, middle = (n.top + n.bottom) / 2;
        return !o.scrollable && (m >= n.top && m < n.bottom || middle >= o.top && middle < o.bottom);
    }

    /** Whether line `j` says more than line `i` says itself. A row without a name of its own is told by what is in it. */
    private boolean tells(int i, int j) {
        Outline.Line l = lines.get(i);
        return j != i && (l.name.isEmpty() || !lines.get(j).node.isInside(l.node));
    }

    private boolean says(Node c, int i) {
        int[] box = boxes.get(c);
        for (int j = box[0]; j <= box[1]; j++) if (tells(i, j) && lettered(lines.get(j).name)) return true;
        return false;
    }

    /** The item of a list that a control is in. Null when it is in no list, or the item is a page that fills it. */
    private static Node item(Node n) {
        while (n.parent != null && !n.parent.scrollable) n = n.parent;
        Node list = n.parent;
        if (list == null || list.children.size() == 1 && (list.className.endsWith("ScrollView") || list.className.endsWith("WebView"))) return null;
        return n.height() * 10 >= list.height() * 9 && n.width() * 10 >= list.width() * 9 ? null : n;
    }

    private boolean isOneOfMany(Node n) { return many.computeIfAbsent(n, Node::isOneOfMany); }
    private boolean twin(int i) { return before[i] >= 0 || after[i] < lines.size(); }
    private boolean holdsTwin(Node n, int i) { int[] box = boxes.get(n); return box[0] <= before[i] || box[1] >= after[i]; }
    private static boolean isPage(Outline.Line l) { return l.node.scrollable && !l.node.editable || l.role.equals("List") || l.role.equals("Web"); }
    private static Node root(Node n) { while (n.parent != null) n = n.parent; return n; }

    private static boolean lettered(String s) {
        for (int i = 0; i < s.length(); i += Character.charCount(s.codePointAt(i))) if (Character.isLetter(s.codePointAt(i))) return true;
        return false;
    }
}
