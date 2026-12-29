package dev.droidhand;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Turns the phone's tree into the short list an agent reads: one line per thing that can be
 * touched, with the words written on it, and one line per piece of text beside them. Boxes that
 * only arrange other things are left out.
 */
final class Outline {
    static final class Line {
        final Node node;
        final int depth;
        final String role;
        /** What the line is called, and each piece that name was joined from. */
        final String name;
        final List<String> parts;
        final String value;
        final String states;
        int number;
        /** Words shown in it that its name holds already, as in "File notes.txt 12/29/2026" around "notes.txt". */
        List<String> within = List.of();
        /** What the row says that it stands in, to tell it from others of its name. */
        String row = "";
        /** What the timers in the row show, in seconds, when the row leaves them out. */
        List<Integer> clocks = List.of();

        Line(Node node, int depth, String role, List<String> parts, String value, String states) {
            this.node = node;
            this.depth = depth;
            this.role = role;
            this.parts = parts;
            this.name = String.join(", ", parts);
            this.value = value;
            this.states = states;
        }

        /** What the control is called in messages. */
        String label() { return role + (name.isEmpty() ? node.id.isEmpty() ? "" : " #" + node.id : " " + quote(name)); }

        /** The whole line, without its number and place. */
        String says() { return label() + (value.isEmpty() ? "" : " = " + quote(value)) + (states.isEmpty() ? "" : " (" + states + ")"); }
    }

    private static final int MAX_NAME = 240;
    private static final int MAX_TEXT = 1500;
    /** A touchable box with more words than this holds a page, and its contents are listed instead. */
    private static final int MAX_PARTS = 8;
    private static final int MAX_DEPTH = 250;

    private final List<Line> lines = new ArrayList<>();

    static List<Line> of(Node root) {
        Outline o = new Outline();
        o.visit(root, 0, 0, null);
        o.nameSliders();
        return o.lines;
    }

    /** A slider mostly has no name of its own; it is called what stands just before it. */
    private void nameSliders() {
        for (int i = 1; i < lines.size(); i++) {
            Line l = lines.get(i);
            if (!l.role.equals("Slider") || !l.name.isEmpty()) continue;
            for (int b = i - 1; b >= 0 && b >= i - 3; b--) {
                Line t = lines.get(b);
                if (t.role.equals("Slider")) break;
                if (t.name.isEmpty() || l.node.top - t.node.bottom > 2 * l.node.height()) continue;
                lines.set(i, new Line(l.node, l.depth, l.role, t.parts, l.value, l.states));
                break;
            }
        }
    }

    /** Whether a value can be given to it: a field, a switch, a slider or something that opens. */
    static boolean settable(Line l) { return l.node.editable || l.node.isSlider() || l.node.expandable || l.states.matches("(looks )?(on|off|partly on|state not told)(,.*)?") || l.role.matches("ComboBox|MenuPopUpButton"); }

    /** `above` is the line this node lies in, if any. */
    private void visit(Node n, int depth, int level, Line above) {
        if (level > MAX_DEPTH) return;
        if (!n.visible) {
            if (n.web) for (Node c : n.children) visit(c, depth, level + 1, above);
            return;
        }
        int inner = depth;
        if (n.isActionable() && !(n.scrollable && !n.editable)) {
            inner = depth + 1;
            List<Node> words = new ArrayList<>();
            Node toggle = absorb(n, n, words);
            Set<String> parts = new LinkedHashSet<>();
            List<String> within = new ArrayList<>();
            for (String own : ownNames(n)) add(parts, own, MAX_NAME);
            if (words.size() <= MAX_PARTS) for (Node w : words) for (String s : ownNames(w)) {
                // "Off" beside a switch that is off.
                if (toggle != null && s.matches("(?i)on|off")) continue;
                if (add(parts, s, MAX_NAME) && !parts.contains(clean(s)) && !weighty(clean(s))) within.add(clean(s));
            }
            boolean bare = parts.isEmpty();
            boolean page = words.size() > MAX_PARTS;
            Node look = toggle != null && !n.checkable ? toggle : n;
            // A box that is touchable but says nothing and holds touchable things only adds a level.
            Line line = new Line(n, depth, role(n, look), new ArrayList<>(parts), value(n), states(n, look));
            line.within = within;
            boolean again = above != null && above.role.equals(line.role) && above.name.equals(line.name) && above.states.equals(line.states) && above.node.isActionable();
            // A row that says nothing is told all the same: it can be pressed, and a picture shows what it is.
            if (again || bare && holdsActionable(n) && !n.checkable && !n.editable && !(isRow(n) && !toldInside(n, n))) {
                inner = depth;
                line = above;
            } else lines.add(line);
            for (Node c : n.children) visitRest(c, inner, level + 1, page, toggle, line);
            return;
        }
        if (n.scrollable && !n.editable) {
            lines.add(new Line(n, depth, n.className.endsWith("WebView") ? "Web" : "List", ownNames(n), "", scrolls(n)));
            above = null;
            inner = depth + 1;
        } else if (n.className.endsWith("WebView") && !n.children.isEmpty()) {
            lines.add(new Line(n, depth, "Web", ownNames(n), "", ""));
            above = null;
            inner = depth + 1;
        } else {
            List<String> own = ownNames(n);
            boolean says = !own.isEmpty() && !repeats(n, own);
            if (says && above != null && !n.heading && n.roleHint.isEmpty() && above.name.toLowerCase(Locale.ROOT).contains(String.join(", ", own).toLowerCase(Locale.ROOT))) says = false;
            if (says || (n.hasRange && !n.isSlider())) {
                lines.add(above = new Line(n, depth, role(n, n), own, value(n), states(n, n)));
                if (!n.children.isEmpty()) inner = depth + 1;
            }
        }
        for (int i = 0; i < n.children.size(); i++) {
            int end = n.web ? sentence(n.children, i) : i;
            if (end - i < 2) { visit(n.children.get(i), inner, level + 1, above); continue; }
            Line text = joined(n.children.subList(i, end), inner);
            lines.add(text);
            for (Node c : n.children.subList(i, end)) visitRest(c, inner + 1, level + 1, false, null, text);
            i = end - 1;
        }
    }

    /**
     * The end of the run of words that begins at `from`. A web page hands out a sentence in pieces, one
     * for each link and each change of style in it. Without any plain words between them, things that
     * stand side by side are no sentence but a row of buttons.
     */
    private static int sentence(List<Node> nodes, int from) {
        int to = from, plain = 0;
        for (; to < nodes.size(); to++) {
            Node c = nodes.get(to);
            boolean word = c.visible && c.web && c.children.isEmpty() && !c.text.isEmpty() && !c.editable && !c.checkable && !c.heading && !c.className.endsWith("Button");
            boolean link = c.visible && c.web && !c.checkable && !c.editable && !c.heading && c.roleHint.equals("link") && !ownNames(c).isEmpty();
            if (!word && !link) break;
            if (word && !c.clickable) plain++;
        }
        return plain > 0 ? to : from;
    }

    private static Line joined(List<Node> run, int depth) {
        StringBuilder b = new StringBuilder();
        Node box = new Node();
        Node first = run.get(0);
        box.source = first.source; box.window = first.window; box.parent = first.parent; box.handle = first.handle; box.web = true; box.className = "TextView";
        box.left = first.left; box.top = first.top; box.right = first.right; box.bottom = first.bottom;
        for (Node n : run) {
            String raw = n.text.isEmpty() ? n.description : n.text, s = clean(raw);
            // Spaces at the seams are part of the pieces, and sometimes missing where the page shows one.
            boolean seam = b.length() > 0 && !s.isEmpty() && (Character.isWhitespace(raw.charAt(0)) || spaced(run, n)) && ",.;:!?)]".indexOf(s.charAt(0)) < 0;
            if (seam) b.append(' ');
            b.append(s);
            box.left = Math.min(box.left, n.left); box.top = Math.min(box.top, n.top);
            box.right = Math.max(box.right, n.right); box.bottom = Math.max(box.bottom, n.bottom);
        }
        box.text = b.toString();
        return new Line(box, depth, "Text", List.of(cut(box.text, MAX_TEXT)), "", "");
    }

    /** Whether the piece before `n` ends with a space. */
    private static boolean spaced(List<Node> run, Node n) {
        int i = run.indexOf(n);
        if (i <= 0) return false;
        Node p = run.get(i - 1);
        String raw = p.text.isEmpty() ? p.description : p.text;
        return !raw.isEmpty() && Character.isWhitespace(raw.charAt(raw.length() - 1));
    }

    /** Below a touchable box: its words are in its own line already, the touchable things are not. */
    private void visitRest(Node n, int depth, int level, boolean wordsToo, Node absorbed, Line above) {
        if (!n.visible || level > MAX_DEPTH) return;
        if (n == absorbed) return;
        if (wordsToo || n.isActionable() || n.scrollable) { visit(n, depth, level, above); return; }
        for (Node c : n.children) visitRest(c, depth, level + 1, false, absorbed, above);
    }

    /** Collects the words inside a touchable box, and finds the switch the box works. */
    private static Node absorb(Node top, Node n, List<Node> words) {
        Node toggle = null;
        for (Node c : n.children) {
            if (!c.visible) continue;
            if (c.checkable && !c.clickable && !top.checkable) {
                if (toggle == null) toggle = c;
                if (!ownNames(c).isEmpty()) words.add(c);
                continue;
            }
            if (c.isActionable() || c.scrollable) continue;
            if (!ownNames(c).isEmpty()) words.add(c);
            Node below = absorb(top, c, words);
            if (toggle == null) toggle = below;
        }
        return toggle;
    }

    /** Whether a box is one of several in a list, and not the box that holds the whole page. */
    private static boolean isRow(Node n) {
        for (Node p = n.parent; p != null; p = p.parent) if (p.scrollable) return n.height() > 0 && n.height() * 3 < p.height() && n.width() * 2 > p.width();
        return false;
    }

    /** Whether something wide in the row can be pressed and has words, so that the row needs no line of its own. */
    private static boolean toldInside(Node row, Node n) {
        for (Node c : n.children) {
            if (!c.visible) continue;
            if (c.isActionable() && c.width() * 2 > row.width()) {
                List<Node> words = new ArrayList<>();
                absorb(c, c, words);
                if (!words.isEmpty() || !ownNames(c).isEmpty()) return true;
            }
            if (toldInside(row, c)) return true;
        }
        return false;
    }

    private static boolean holdsActionable(Node n) {
        for (Node c : n.children) if (c.visible && (c.isActionable() || c.scrollable || holdsActionable(c))) return true;
        return false;
    }

    /** Whether the only thing below says the same, as web pages repeat a paragraph in its text run. */
    private static boolean repeats(Node n, List<String> own) {
        if (n.children.size() != 1 || n.roleHint.length() > 0 || n.heading) return false;
        return ownNames(n.children.get(0)).equals(own);
    }

    /** A control's own words: its text and, when that says something else, its description. */
    static List<String> ownNames(Node n) {
        Set<String> out = new LinkedHashSet<>();
        int max = n.isActionable() ? MAX_NAME : MAX_TEXT;
        if (n.editable) {
            // The words in a field are its value. A field is called what the app calls it.
            add(out, n.description, max);
            if (out.isEmpty()) add(out, n.hint, max);
            return new ArrayList<>(out);
        }
        add(out, n.description, max);
        add(out, n.text, max);
        return new ArrayList<>(out);
    }

    private static boolean add(Set<String> parts, String s, int max) {
        // One maker's menus tell the screen reader in Chinese whether a menu entry is chosen and how to press it.
        s = clean(s).replaceFirst(" - (未选中|已选中) - 点按两次即可切换$", "");
        if (s.isEmpty()) return false;
        int used = 0;
        String low = s.toLowerCase(Locale.ROOT);
        for (String p : parts) {
            if (p.toLowerCase(Locale.ROOT).contains(low)) return true;
            used += p.length() + 2;
        }
        if (used + 1 >= max) return false;
        parts.add(s.length() + used > max ? s.substring(0, Character.isHighSurrogate(s.charAt(max - used - 1)) ? max - used - 1 : max - used) + more(max == MAX_TEXT ? s.length() - max + used : 0) : s);
        return true;
    }

    /** One line without invisible marks, icon-font characters and runs of space. */
    static String clean(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder b = new StringBuilder(s.length());
        boolean gap = false;
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            i += Character.charCount(c);
            if (c <= ' ' || c == 0xa0 || c == 0x202f || Character.isSpaceChar(c)) { gap = b.length() > 0; continue; }
            // U+200D joins the parts of one emoji and U+200C belongs to Persian and Indian words.
            if (c == 0x200b || c == 0x200e || c == 0x200f || (c >= 0x202a && c <= 0x202e) || (c >= 0x2066 && c <= 0x2069) || c == 0xfeff || c == 0xfffc) continue;
            if (Character.getType(c) == Character.PRIVATE_USE || Character.isISOControl(c)) continue;
            if (gap) { b.append(' '); gap = false; }
            b.appendCodePoint(c);
        }
        return b.toString();
    }

    static String role(Node n, Node look) {
        String hint = n.roleHint.isEmpty() ? look.roleHint : n.roleHint;
        String c = look.className;
        c = c.substring(c.lastIndexOf('.') + 1);
        if (look.editable) return "Edit";
        if (look.isSlider()) return "Slider";
        if (c.endsWith("Switch") || c.endsWith("SwitchCompat") || c.equals("ToggleButton")) return "Switch";
        if (c.contains("CheckBox") || c.equals("CheckedTextView")) return "CheckBox";
        if (c.contains("RadioButton")) return "RadioButton";
        if (look.checkable) return "Switch";
        if (!hint.isEmpty() && hint.length() <= 24) return camel(hint);
        if (c.contains("Spinner")) return "ComboBox";
        if (c.endsWith("ProgressBar") || (n.hasRange && !n.isSlider())) return "Progress";
        if (n.heading) return "Heading";
        if (c.endsWith("Button") || c.endsWith("Chip")) return "Button";
        if (n.clickable || n.longClickable) return n.isImage() ? "Button" : c.endsWith("Tab") || c.endsWith("TabView") ? "Tab" : "Item";
        if (n.isImage()) return "Image";
        return "Text";
    }

    private static String scrolls(Node n) {
        List<String> s = new ArrayList<>();
        if (n.rows > 0) s.add(n.rows + " rows");
        s.add(n.web ? n.wide ? "scrolls, wider than the screen" : "scrolls" : n.moreAfter && n.moreBefore ? n.isSideways() ? "more on both sides" : "more both ways"
            : n.moreAfter ? n.isSideways() ? "more to the right" : "more below" : n.moreBefore ? n.isSideways() ? "more to the left, this is the end" : "more above, this is the end" : "scrolls");
        return String.join(", ", s);
    }

    private static String camel(String s) {
        StringBuilder b = new StringBuilder();
        boolean up = true;
        for (char c : s.toCharArray()) {
            if (!Character.isLetterOrDigit(c)) { up = true; continue; }
            b.append(up ? Character.toUpperCase(c) : c);
            up = false;
        }
        return b.length() == 0 ? "Item" : b.toString();
    }

    private static String value(Node n) {
        if (n.editable) return n.text.equals(n.hint) ? "" : cut(clean(n.text), MAX_TEXT);
        if (n.hasRange) {
            if (n.rangeType == 2 || (n.rangeMin == 0 && n.rangeMax == 1)) return Math.round(100 * (n.rangeValue - n.rangeMin) / Math.max(1e-6f, n.rangeMax - n.rangeMin)) + "%";
            if (n.rangeMax <= n.rangeMin) return "";
            return number(n.rangeValue) + " of " + number(n.rangeMin) + "–" + number(n.rangeMax);
        }
        return "";
    }

    static String number(float f) { return f == Math.rint(f) ? String.valueOf((long) f) : String.format(Locale.ROOT, "%.2f", f); }
    private static String cut(String s, int max) { return s.length() <= max ? s : s.substring(0, Character.isHighSurrogate(s.charAt(max - 1)) ? max - 1 : max) + more(s.length() - max); }

    /** A dialog in one line: its words, then its buttons. */
    static String summary(List<Line> lines) {
        StringBuilder says = new StringBuilder(), buttons = new StringBuilder();
        for (Line l : lines) {
            if (l.name.isEmpty()) continue;
            if (l.node.isActionable()) buttons.append(" [").append(l.name.length() > 40 ? l.name.substring(0, 40) + "…" : l.name).append(']');
            else if (says.length() < 160) says.append(says.length() == 0 ? "" : " ").append(l.name);
        }
        return (says.length() > 160 ? says.substring(0, 160) + "…" : says.toString()) + (buttons.length() > 200 ? buttons.substring(0, 200) + "…" : buttons.toString());
    }

    /** Says that a text was cut, and how to get the rest. */
    private static String more(int left) { return left == 0 ? "…" : "… (" + left + " more characters; read this control for all of it, or read a word for the lines with it)"; }

    /** The lines of a long text that have these words, or null when it is no text of many lines. */
    static List<String> linesWith(String text, String words) {
        if (text.length() <= 200 || text.indexOf('\n') < 0) return null;
        List<String> out = new ArrayList<>();
        for (String row : text.split("\n")) if (clean(row).toLowerCase(Locale.ROOT).contains(words)) out.add(clean(row));
        return out;
    }

    private static String states(Node n, Node look) {
        List<String> s = new ArrayList<>();
        String said = clean(look.state.isEmpty() ? n.state : look.state);
        if (look.checkable) s.add((look.lookedAt ? "looks " : "") + (look.checked == 1 ? "on" : look.checked == 2 ? "partly on" : look.checked < 0 ? "state not told" : "off"));
        if (n.selected && !(look.checkable && look.checked == 1)) s.add("selected");
        if (n.expandable) s.add("closed");
        if (n.collapsible) s.add("open");
        if (n.password) s.add("password");
        if (n.editable && n.focused) s.add("has the cursor");
        if (!n.enabled) s.add("disabled");
        if (n.covered && n.isActionable()) s.add("covered");
        if (!said.isEmpty() && !(look.checkable && said.length() <= 12) && !said.equalsIgnoreCase("selected")) s.add(cut(said, 80));
        if (!n.error.isEmpty()) s.add("error: " + cut(clean(n.error), 120));
        return String.join(", ", s);
    }

    static String quote(String s) {
        StringBuilder b = new StringBuilder(s.length() + 2).append('"');
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') b.append('\\');
            b.append(c);
        }
        return b.append('"').toString();
    }

    /**
     * Gives every line its number. A line keeps the number while the app keeps the control and the
     * control keeps its role and name and stands in a row that says the same: lists reuse one box
     * for another row, and the number must not follow the box to that row.
     */
    static final class Numbers {
        private static final class Known {
            final int number;
            long round, at;
            List<Integer> clocks;
            Known(int number) { this.number = number; }
        }

        private final Map<List<Object>, Known> known = new HashMap<>();
        private int last;
        private long round;

        /** `now` in milliseconds tells whether a timer is still the same one. */
        void assign(List<Line> lines, long now) {
            // Between two pages there is a moment without a window.
            if (lines.isEmpty()) return;
            round++;
            known.values().removeIf(e -> e.round < round - 1);
            Beside.tell(lines);
            // A list may recycle the same button (for example, Delete) inside a different row.
            Map<Node, Integer> parents = new java.util.IdentityHashMap<>();
            for (Line l : lines) {
                Node n = l.node;
                Integer parent = null;
                for (Node p = n.parent; p != null && !p.scrollable && parent == null; p = p.parent) parent = parents.get(p);
                List<Object> key = List.of(n.window, n.source, parent == null ? 0 : parent, l.label(), l.row);
                Known entry = known.get(key);
                // Two lines never share a number, whatever the app says about itself.
                if (entry != null && entry.round == round) { l.number = ++last; parents.put(n, l.number); continue; }
                if (entry == null || !ranOn(entry.clocks, l.clocks, now - entry.at)) known.put(key, entry = new Known(++last));
                entry.round = round;
                entry.at = now;
                entry.clocks = l.clocks;
                l.number = entry.number;
                parents.put(n, l.number);
            }
        }

        /** Whether each timer stood still or went on as long as the time that has passed. */
        private static boolean ranOn(List<Integer> then, List<Integer> now, long ms) {
            if (then.size() != now.size()) return false;
            for (int i = 0; i < now.size(); i++) {
                int went = Math.abs(now.get(i) - then.get(i));
                if (went > 0 && Math.abs(went - ms / 1000.0) > 2) return false;
            }
            return true;
        }
    }

    /** Scope the search before ranking names: another row may have a better match. */
    static List<Line> inRow(List<Line> lines, Node row, String name) {
        List<Line> inside = new ArrayList<>();
        for (Line l : lines) if (l.node != row && l.node.isInside(row)) inside.add(l);
        return named(inside, name);
    }

    /** Waits and scrolls need visible text, not a control alias or the contents of a hidden page. */
    static boolean shows(List<Line> lines, String text, boolean skipFields) {
        String want = clean(text).toLowerCase(Locale.ROOT);
        if (want.isEmpty()) return false;
        for (Line l : lines) {
            Node n = l.node;
            if (skipFields && n.editable) continue;
            if (!((l.name + "\n" + l.value + "\n" + l.states).toLowerCase(Locale.ROOT).contains(want)
                || n.text.length() > 1000 && clean(n.text).toLowerCase(Locale.ROOT).contains(want))) continue;
            if (!n.isBehind()) return true;
        }
        return false;
    }

    /** The words alone, without the commas and stops between them. "1.5" is not "15", "a_b" not "ab" and "Zoom +" not "Zoom -". */
    private static String plain(String s) { return s.toLowerCase(Locale.ROOT).replaceAll("[\\s,;·•|]+|[.:…]+(?=\\s|$)", " ").replaceAll(" +", " ").trim(); }

    /** Whether `want` stands in a text as words of their own. */
    static boolean hasWords(String text, String want) {
        for (int at = text.indexOf(want); at >= 0; at = text.indexOf(want, at + 1)) if (ends(text, at) && ends(text, at + want.length())) return true;
        return false;
    }

    /** Whether a line says `name` as something of its own. In "copy_of_plan.txt" and "plan.txt.bak" it is a part of another name. */
    static boolean mentions(List<Line> lines, String name) {
        java.util.regex.Pattern alone = java.util.regex.Pattern.compile("(?<![_./@-])" + java.util.regex.Pattern.quote(clean(name).toLowerCase(Locale.ROOT)) + "(?![_/@-]|\\.[\\p{L}\\p{N}])");
        for (Line l : lines) {
            String says = (l.name + "\n" + l.value + "\n" + l.states).toLowerCase(Locale.ROOT);
            for (java.util.regex.Matcher m = alone.matcher(says); m.find(); ) if (ends(says, m.start()) && ends(says, m.end())) return true;
        }
        return false;
    }

    /** Whether a word can begin or end at this place. */
    static boolean ends(String text, int at) { return at <= 0 || at >= text.length() || !inWord(text.codePointBefore(at)) || !inWord(text.codePointAt(at)); }

    /** Some languages write their words without spaces between them. */
    private static boolean inWord(int c) {
        return Character.isLetterOrDigit(c) && !Character.UnicodeScript.of(c).name().matches("HAN|HIRAGANA|KATAKANA|THAI|LAO|KHMER|MYANMAR");
    }

    /** Signs on keys, and what apps call those keys for people who cannot see them. */
    private static final String[][] SIGNS = { { "+", "plus", "add" }, { "-", "−", "–", "minus", "subtract" }, { "×", "*", "x", "multiply", "times" }, { "÷", "/", "divide", "divided by" },
        { "=", "equals", "equal" }, { "%", "percent" }, { ".", "point", "decimal point", "dot", "decimal" }, { "ac", "c", "all clear", "clear", "clear all" }, { "⌫", "backspace", "delete" }, { "()", "( )", "left or right parenthesis", "parentheses" } };

    static boolean isSign(String name) {
        for (String[] signs : SIGNS) if (List.of(signs).contains(name.toLowerCase(Locale.ROOT))) return true;
        return false;
    }

    /** Lines a name can mean, best kind of match first: the whole name, one piece of it, words shown in it, an id, the sign for it. */
    static List<Line> named(List<Line> lines, String name) {
        // A line copied from a listing brings its place along.
        name = name.replaceFirst(" @\\d+,\\d+$", "");
        String want = clean(name).toLowerCase(Locale.ROOT);
        List<Line> found = exactly(lines, want, true);
        if (!found.isEmpty()) return found;
        for (String[] signs : SIGNS) {
            if (!List.of(signs).contains(want)) continue;
            for (String sign : signs) if (!(found = exactly(lines, sign, false)).isEmpty()) return found;
        }
        // The name as a listing shows it, with its kind before it.
        for (Line l : lines) if (l.label().toLowerCase(Locale.ROOT).equals(want)) found.add(l);
        if (!found.isEmpty()) return found;
        // The same words, set with other commas and spaces: "Folder Notes, 1 May" for "Folder Notes 1 May".
        String plain = plain(want);
        if (plain.length() > 3) for (Line l : lines) if (!weighty(l.name) && plain(l.name).equals(plain)) found.add(l);
        if (!found.isEmpty()) return found;
        // The one list or page there is.
        if (want.matches("list|web")) for (Line l : lines) if (l.role.equalsIgnoreCase(want)) found.add(l);
        if (found.size() == 1) return found;
        // One timer, several timers.
        if (want.length() > 3 && (found = exactly(lines, want.endsWith("s") ? want.substring(0, want.length() - 1) : want + "s", false)).size() == 1) return found;
        return new ArrayList<>();
    }

    private static List<Line> exactly(List<Line> lines, String want, boolean literal) {
        List<Line> whole = new ArrayList<>(), part = new ArrayList<>(), within = new ArrayList<>(), id = new ArrayList<>();
        for (Line l : lines) {
            if (l.name.toLowerCase(Locale.ROOT).equals(want)) {
                if (literal || !weighty(l.name)) whole.add(l);
            } else {
                if (weighty(l.name)) continue;
                for (String p : l.parts) if (p.toLowerCase(Locale.ROOT).equals(want)) { part.add(l); break; }
                for (String w : l.within) if (w.toLowerCase(Locale.ROOT).equals(want)) { within.add(l); break; }
                if (!l.node.id.isEmpty() && l.node.id.toLowerCase(Locale.ROOT).equals(want.startsWith("#") ? want.substring(1) : want)) id.add(l);
            }
        }
        // A switch and the words beside it can share a name, and then the switch is what is meant.
        List<Line> boxes = new ArrayList<>();
        for (List<Line> some : List.of(whole, part)) for (Line l : some) if (l.node.checkable) boxes.add(l);
        if (boxes.size() == 1 && whole.size() + part.size() == 2) return boxes;
        for (List<Line> tier : List.of(whole, part, within, id)) {
            if (tier.isEmpty()) continue;
            List<Line> touch = new ArrayList<>();
            for (Line l : tier) if (l.node.isActionable()) touch.add(l);
            // A tab that is open already cannot be pressed, and shares its name with the page's title.
            if (touch.isEmpty()) for (Line l : tier) if (!l.role.matches("Text|Heading|Image")) touch.add(l);
            return touch.isEmpty() ? tier : touch;
        }
        return new ArrayList<>();
    }

    /** What sends, buys, deletes or grants is pressed by its exact name only. */
    private static final java.util.regex.Pattern WEIGHTY = java.util.regex.Pattern.compile(
        "(?i)\\b(delete|remove|erase|clear|reset|uninstall|send|post|publish|share|pay|buy|order|purchase|subscribe|transfer|call|dial|block|report|allow|grant|accept|agree|sign out|log out|submit|confirm)\\b");

    static boolean weighty(String name) { return WEIGHTY.matcher(name).find(); }

    /** Whether two names share a word of some length. */
    static boolean akin(String a, String b) {
        for (String w : clean(a).toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) if (w.length() > 3 && (" " + clean(b).toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ") + " ").contains(" " + w + " ")) return true;
        return false;
    }

    /** The one control whose name begins with these words, when no name is exactly that. Null when it is not clear. */
    static Line nearly(List<Line> lines, String name) {
        String want = clean(name).toLowerCase(Locale.ROOT);
        if (want.length() < 3) return null;
        // "plan.txt.bak" is another file than "plan.txt".
        java.util.regex.Pattern words = java.util.regex.Pattern.compile("^" + java.util.regex.Pattern.quote(want) + "(?![\\p{L}\\p{N}])" + (want.matches(".*\\.\\p{L}[\\p{L}\\p{N}]*") ? "(?!\\.[\\p{L}\\p{N}])" : ""));
        Line one = null;
        for (Line l : lines) {
            if (!l.node.isActionable() || !words.matcher(l.name.toLowerCase(Locale.ROOT)).find()) continue;
            if (weighty(l.name)) continue;
            if (one != null) return null;
            one = l;
        }
        return one;
    }

    /**
     * Where to put the finger so that it lands on this control and not on something inside or
     * above it. Null when nothing of it is free. `above` are controls drawn later.
     */
    static int[] touchPoint(Node n, List<Node> above) {
        int w = n.width(), h = n.height();
        if (w <= 0 || h <= 0) return null;
        double[][] tries = { { .5, .5 }, { .25, .5 }, { .75, .5 }, { .12, .5 }, { .5, .25 }, { .5, .75 }, { .88, .5 }, { .1, .15 }, { .9, .85 } };
        for (double[] t : tries) {
            int x = n.left + (int) (w * t[0]), y = n.top + (int) (h * t[1]);
            boolean free = true;
            for (Node a : above) if (a.contains(x, y)) { free = false; break; }
            if (free) return new int[] { x, y };
        }
        return null;
    }
}
