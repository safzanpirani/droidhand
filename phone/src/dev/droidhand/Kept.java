package dev.droidhand;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

/** What the steps of a batch read under a name, for later steps, also in another app. */
final class Kept {
    private final Map<String, String> values = new HashMap<>();
    /** Every name that a step of this batch reads something under, whether it has done so or not. */
    private final Set<String> names = new HashSet<>();

    void clear() { values.clear(); names.clear(); }
    void name(String name) { if (!name.isEmpty()) names.add(name); }

    void put(String name, String value, String from) throws Refusal {
        if (value.contains(Discreet.CODE) || value.contains(Discreet.CONTENT)) throw new Refusal("left_out", "a part of it is left out, so it cannot be used", "ask with private");
        if (value.isBlank()) throw new Refusal("not_found", from + " is empty, so there is nothing to carry on");
        values.put(name, value);
    }

    /**
     * A step with each {name} replaced. A name that nothing was read under is not typed as it stands.
     * `as` is the name that the step reads under itself: from now on only its own answer counts, also when it fails.
     */
    String fill(String step, String as, UnaryOperator<String> quoted) throws Refusal {
        try { return fill(step, quoted); } finally { values.remove(as); }
    }

    private String fill(String step, UnaryOperator<String> quoted) throws Refusal {
        StringBuilder out = new StringBuilder(step.length());
        for (int i = 0; i < step.length(); ) {
            int end = step.charAt(i) == '{' ? step.indexOf('}', i) : -1;
            String name = end < 0 ? "" : step.substring(i + 1, end);
            if (!names.contains(name)) { out.append(step.charAt(i++)); continue; }
            String value = values.get(name);
            if (value == null) throw new Refusal("not_found", "nothing was read under the name " + Outline.quote(name), "the step that reads it has to succeed before this one");
            out.append(quoted.apply(value));
            i = end + 1;
        }
        return out.toString();
    }

    /**
     * The one line whose value is meant by some words. What the words are the whole name of comes first,
     * also with a figure after them, as in "Total ₹450"; a "Subtotal" has another name.
     */
    static Outline.Line meant(List<Outline.Line> lines, String words) throws Refusal {
        String want = Outline.clean(words).toLowerCase(Locale.ROOT);
        if (want.isEmpty()) throw new Refusal("invalid_request", "a value needs a text or a target to be read from");
        List<Outline.Line> name = new ArrayList<>(), part = new ArrayList<>(), any = new ArrayList<>();
        for (Outline.Line l : lines) {
            String says = l.name + "\n" + l.value + "\n" + l.states + (l.node.text.length() > 1000 ? "\n" + Outline.clean(l.node.text) : "");
            boolean label = l.label().toLowerCase(Locale.ROOT).equals(want);
            if (!label && !Outline.hasWords(says.toLowerCase(Locale.ROOT), want) || l.node.isBehind()) continue;
            if (label || isCalled(l.name, want)) name.add(l);
            else if (l.parts.stream().anyMatch(p -> isCalled(p, want))) part.add(l);
            else any.add(l);
        }
        List<Outline.Line> found = !name.isEmpty() ? name : !part.isEmpty() ? part : any;
        if (found.isEmpty()) throw new Refusal("not_found", "nothing on the screen contains " + Outline.quote(words) + ", so there is nothing to carry on", "scroll to it first");
        Set<String> values = new HashSet<>();
        List<String> says = new ArrayList<>();
        for (Outline.Line l : found) if (values.add(value(l)) && says.size() < 5) says.add(l.label());
        if (values.size() > 1) throw new Refusal("ambiguous_target", "several lines contain " + Outline.quote(words) + ", so it is not clear which value is meant", "use the whole words of one: " + String.join("; ", says));
        return found.get(0);
    }

    /** Whether some line has the words, be it one or several. */
    static boolean isThere(List<Outline.Line> lines, String words) {
        try { return meant(lines, words) != null; } catch (Refusal e) { return !e.code.equals("not_found"); }
    }

    /** Whether a name is `want`, or that and a figure. */
    private static boolean isCalled(String name, String want) {
        String low = name.toLowerCase(Locale.ROOT);
        return low.startsWith(want) && Outline.ends(low, want.length()) && low.substring(want.length()).codePoints().noneMatch(Character::isLetter);
    }

    /** The value alone: what a field holds, else the words themselves. */
    static String value(Outline.Line l) {
        if (l.node.editable) return l.value.isEmpty() ? "" : l.node.text;
        return !l.value.isEmpty() ? l.value : l.node.text.isEmpty() ? l.name : l.node.text;
    }
}
