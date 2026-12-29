package dev.droidhand;

import android.app.ActivityManager;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction;
import android.view.accessibility.AccessibilityWindowInfo;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The requests, one at a time: look, act, wait, open, and lists of those. */
final class Work {
    /** The longest side of the space in which places are given, and of a picture. */
    static final int SPACE = 1280;
    private static final int MAX_LINES = 1500;
    /** A screen that has reported nothing for this long is at rest. */
    private static final long QUIET_MS = 50;
    private static final long KEYBOARD_MS = 1300;
    /** How long a control may take to appear. */
    private static final long APPEAR_MS = 3000;
    private Guard guard;
    /** How long the glass has to be left alone before a batch begins, and how long that is waited for. */
    private static final long STILL_MS = 3000, STILL_MAX_MS = 20_000;

    private final Screen screen;
    private final Apps apps;
    /** Tells numbers of this process from those of an earlier one. Short, because it stands in every line. */
    private final String epoch = String.format("s%06x", new java.security.SecureRandom().nextInt(1 << 24));
    private Screen.View view;
    /** Only numbers in the last listing are valid targets. */
    private final java.util.Set<Integer> shown = new java.util.HashSet<>();
    /** When the caller last got to see the screen. */
    private long shownAt;
    /** Names a search passed that share a word with the one it was for. */
    private final java.util.Set<String> passed = new java.util.LinkedHashSet<>();
    /** What a step did differently from what it was told, for its receipt. */
    private String note = "";
    /** The last app that was opened began at its first page. */
    private boolean fresh;
    /** The app that the step before has opened. */
    private String resumed;
    /** The text field that was pressed last. The app may take a moment to give it the cursor. */
    private AccessibilityNodeInfo pressed;
    /** The next step of the batch types into what this one presses. */
    private boolean typingNext;
    /** The field was chosen and not touched. */
    private boolean untouched;
    /** A step before this one has sent something, and the page may still be answering it. */
    private boolean follows;
    /** What the step before pressed, by the name it was given. */
    private String pressedAs, openedBy;
    /** The caller says that nobody can be using the phone. */
    private boolean nobody;
    /** What the caller has ruled out to be pressed. */
    private List<String> never = List.of();
    /** The last request had to do with one app only. */
    private boolean limited;
    /** When a field got the cursor. The keyboard follows half a second later and pushes the page up. */
    private long cursorAt = -10_000, cursorIn;
    /** The control that the next step of a batch is about. Once it is there and still, nothing else has to be waited for. */
    private String wanted;
    /** The control that is looked for is to be given a value. */
    private boolean setting;
    /** The step has waited for its own effect already. */
    private boolean rested;
    private Input input;
    /** Nanoseconds spent reading during a batch. */
    private long reading;
    private int reads;
    /** What keeps changing after a step has waited long enough, for the answer. */
    private String moving = "";
    byte[] body;

    Work(Screen screen, Apps apps) {
        this.screen = screen;
        this.apps = apps;
        screen.names = apps::knows;
    }

    JSONObject run(JSONObject op, long deadline, java.util.function.BooleanSupplier gone) throws Exception {
        body = null;
        String method = op.optString("method");
        if (method.equals("ping")) return ping();
        if (!screen.connected()) {
            view = null;
            pressed = null;
            shown.clear();
        }
        guard = new Guard(deadline, SystemClock.uptimeMillis() - 1500, gone);
        guard.check(SystemClock.elapsedRealtime(), -1);
        screen.connect();
        nobody = op.optBoolean("nobody_is_there");
        never = op.has("never") ? strings(op.getJSONArray("never")) : List.of();
        String only = op.optString("app").toLowerCase(Locale.ROOT);
        screen.only = only.isEmpty() ? null : app -> app.equals(only) || apps.label(app).toLowerCase(Locale.ROOT).equals(only);
        if (screen.only != null || limited) view = null;
        limited = screen.only != null;
        if (screen.open != op.optBoolean("private")) {
            screen.open = !screen.open;
            view = null;
        }
        input = new Input(screen.ui(), screen.framesPerSecond());
        screen.stayAwake(60_000);
        acted = follows = false;
        typingNext = false;
        wanted = resumed = openedBy = pressedAs = null;
        try {
            return runMethod(method, op);
        } catch (Refusal e) {
            throw receipt(e);
        } finally {
            kept.clear();
            earlier = null;
        }
    }

    /** What runs here, in fields and in words. It does not take the screen for that. */
    private JSONObject ping() throws JSONException {
        boolean held = screen.connected();
        JSONObject out = new JSONObject().put("version", Main.VERSION).put("protocol", 3).put("epoch", epoch).put("holds_screen", held).put("locked", screen.keyguard()).put("awake", screen.interactive());
        long touched = screen.lastTouch() < 0 ? -1 : (SystemClock.uptimeMillis() - screen.lastTouch()) / 1000;
        if (touched >= 0) out.put("touched_s_ago", touched);
        String says = !screen.interactive() ? "the screen is off" : screen.keyguard() ? "the phone is locked: its owner has to unlock it" : "the phone is ready";
        says += held ? "; droidhand holds the screen now" : "; droidhand takes the screen with the next request and lets go of it when idle";
        if (held) says += screen.unwatched() != null ? "; touches are not noticed: " + screen.unwatched() : touched >= 0 ? "; somebody touched it " + touched + " s ago" : "; nobody has touched it since then";
        return out.put("says", says);
    }

    private Refusal receipt(Refusal e) {
        return e.sent || !(acted || input.sent()) ? e : new Refusal(e.code, e.getMessage(), e.hint, true);
    }

    private JSONObject runMethod(String method, JSONObject op) throws Exception {
        switch (method) {
            case "tree": return tree();
            case "windows": return windows();
            case "observe": wake(); moving = ""; present(); return describe(view, op.optBoolean("changes"));
            case "act": return act(op);
            case "launch": return open(op.getString("path"));
            case "wait_change": return await(op);
            case "capture": wake(); return capture();
            case "batch": return batch(op);
            default: throw new Refusal("invalid_request", "unknown method " + method);
        }
    }

    // ── looking ─────────────────────────────────────────────────────────────

    /** The screen now. A read is thrown away when the screen changed under it, unless it says what the one before said: a picture that moves changes nothing. */
    private Screen.View look() {
        String last = view != null && SystemClock.uptimeMillis() - view.at < 3000 ? signature(view) : null;
        for (int i = 0; ; i++) {
            long before = screen.lastEvent(), from = System.nanoTime();
            Screen.View v = screen.read();
            reading += System.nanoTime() - from;
            reads++;
            for (Screen.Pane p : v.panes) for (Node n : p.nodes) if (n.editable && n.focused && n.source != cursorIn) {
                cursorIn = n.source;
                cursorAt = v.at;
            }
            if (v.panes.isEmpty() && i < 8) { SystemClock.sleep(60); continue; }
            if (screen.lastEvent() == before || i >= 2) return view = v;
            String is = signature(v);
            if (is.equals(last)) return view = v;
            last = is;
        }
    }

    /** The last look, unless something has changed since. */
    private Screen.View current() {
        return view != null && screen.lastEvent() < view.at && SystemClock.uptimeMillis() - view.at < 1000 ? view : look();
    }

    private void wake() throws Exception {
        if (screen.interactive()) return;
        input.key(KeyEvent.KEYCODE_WAKEUP, 0);
        long until = SystemClock.uptimeMillis() + 2000;
        while (!screen.interactive() && SystemClock.uptimeMillis() < until) SystemClock.sleep(20);
        // Only a lock without a secret opens this way.
        if (screen.keyguard() && !screen.locked()) new ProcessBuilder("wm", "dismiss-keyguard").start().waitFor();
        screen.settle(SystemClock.uptimeMillis(), 300, 150, 1500);
        screen.stayAwake(60_000);
    }

    private float scale(Screen.View v) { return Math.max(1f, Math.max(v.width, v.height) / (float) SPACE); }

    /** A line of the last listing, to recognise its control again. */
    private static final class Spot {
        final String label;
        final int x, y, window;
        final long source;
        Spot(Outline.Line l, float scale) {
            label = l.label();
            x = (int) ((l.node.left + l.node.right) / 2 / scale);
            y = (int) ((l.node.top + l.node.bottom) / 2 / scale);
            window = l.node.window;
            source = l.node.source;
        }
        boolean is(Outline.Line l, float scale) {
            Spot o = new Spot(l, scale);
            return o.label.equals(label) && (o.source == source && o.window == window || Math.abs(o.x - x) <= 4 && Math.abs(o.y - y) <= 4);
        }
    }

    private final java.util.LinkedHashMap<Integer, Spot> places = new java.util.LinkedHashMap<>(64, .75f, true) {
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<Integer, Spot> eldest) { return size() > 3000; }
    };
    /** The lines of the last listing by their numbers, and the app it was of. */
    private java.util.LinkedHashMap<Integer, String> told = new java.util.LinkedHashMap<>();
    private String toldApp = "";

    private JSONObject describe(Screen.View v) throws JSONException { return describe(v, false); }

    /** `changes`: only the lines that are new or read differently than in the last listing, when that is much shorter. */
    private JSONObject describe(Screen.View v, boolean changes) throws JSONException {
        shownAt = v.at;
        shown.clear();
        screen.ticks(v);
        float scale = scale(v);
        StringBuilder text = new StringBuilder(4096), news = new StringBuilder();
        java.util.LinkedHashMap<Integer, String> now = new java.util.LinkedHashMap<>();
        int count = 0;
        boolean several = v.panes.size() > 1;
        for (Screen.Pane p : v.panes) {
            if (p.lines.isEmpty()) continue;
            int indent = 0;
            if (several) {
                text.append("· Window ").append(Outline.quote(p.title.isEmpty() ? apps.label(p.app) : p.title)).append('\n');
                indent = 1;
            }
            for (Outline.Line l : p.lines) {
                if (count++ >= MAX_LINES) break;
                shown.add(l.number);
                places.put(l.number, new Spot(l, scale));
                int from = text.length();
                for (int i = 0; i < l.depth + indent; i++) text.append("  ");
                text.append('[').append(epoch).append(':').append(l.number).append("] ").append(l.label());
                if (!l.value.isEmpty()) text.append(" = ").append(Outline.quote(l.value));
                if (!l.states.isEmpty()) text.append(" (").append(l.states).append(')');
                String says = text.substring(from);
                now.put(l.number, says);
                Node n = l.node;
                int x = clamp((n.left + n.right) / 2, v.width), y = clamp((n.top + n.bottom) / 2, v.height);
                text.append(" @").append((int) (x / scale)).append(',').append((int) (y / scale)).append('\n');
                if (!says.equals(told.get(l.number))) news.append(text, from, text.length());
            }
        }
        int silent = 0;
        for (Outline.Line l : v.lines) if (l.name.isEmpty() && l.node.id.isEmpty() && l.role.equals("Item")) silent++;
        if (silent >= 3) text.append("(").append(silent).append(" items have no words that this app tells; a picture shows them)\n");
        for (String title : v.behind) text.append("· Window ").append(Outline.quote(title)).append(" (behind)\n");
        JSONObject out = new JSONObject().put("hwnd", task(v.app)).put("app", apps.label(v.app)).put("package", v.app).put("title", v.title);
        if (changes && v.app.equals(toldApp) && news.length() < text.length() / 2) {
            JSONArray gone = new JSONArray();
            for (Integer number : told.keySet()) if (!now.containsKey(number)) gone.put(number);
            out.put("only_changes", true).put("gone", gone);
            text = news;
        }
        told = now;
        toldApp = v.app;
        out.put("compact_text", text.toString()).put("truncated", count > MAX_LINES).put("locked", v.locked).put("keyboard", v.keyboard)
            .put("rect", rect(v)).put("scale", scale).put("moving", moving);
        if (!v.others.isEmpty()) {
            JSONArray others = new JSONArray();
            for (String app : v.others) others.put(apps.label(app));
            out.put("others", others);
        }
        List<String> toasts = screen.takeToasts();
        if (!screen.open) toasts.replaceAll(Discreet::codes);
        if (!toasts.isEmpty()) out.put("toasts", new JSONArray(toasts));
        if (screen.unwatched() != null) out.put("touches", "not watched: " + screen.unwatched());
        return out;
    }

    /** Every node as the phone reports it, for finding out why a listing looks the way it does. */
    private JSONObject tree() throws JSONException {
        StringBuilder b = new StringBuilder();
        for (Screen.Pane p : screen.read(true).panes) {
            b.append("== ").append(p.app).append(' ').append(p.title).append(" type ").append(p.type).append(" layer ").append(p.layer).append(' ').append(p.touch.getBounds()).append('\n');
            for (Node n : p.nodes) {
                for (Node up = n.parent; up != null; up = up.parent) b.append(' ');
                b.append(n.className).append(n.id.isEmpty() ? "" : " #" + n.id).append(n.roleHint.isEmpty() ? "" : " <" + n.roleHint + ">")
                    .append(n.text.isEmpty() ? "" : " t=" + Outline.quote(n.text.replace("\n", "\\n"))).append(n.description.isEmpty() ? "" : " d=" + Outline.quote(n.description.replace("\n", "\\n"))).append(n.hint.isEmpty() ? "" : " h=" + Outline.quote(n.hint)).append(n.state.isEmpty() ? "" : " s=" + Outline.quote(n.state))
                    .append(n.clickable ? " click" : "").append(n.longClickable ? " long" : "").append(n.checkable ? " check" : "").append(n.scrollable ? " scroll" : "").append(n.editable ? " edit" : "").append(n.visible ? "" : " hidden").append(n.web && screen.open ? " web " + Screen.more((AccessibilityNodeInfo) n.handle) : "")
                    .append(" [").append(n.left).append(',').append(n.top).append(' ').append(n.right).append(',').append(n.bottom).append("] ").append(n.children.size()).append('\n');
            }
        }
        return new JSONObject().put("tree", screen.open ? b.toString() : Discreet.codes(b.toString()));
    }

    private static int clamp(int v, int max) { return Math.max(0, Math.min(max - 1, v)); }
    private static JSONObject rect(Screen.View v) throws JSONException { return new JSONObject().put("x", 0).put("y", 0).put("width", v.width).put("height", v.height); }

    private int task(String packageName) {
        for (ActivityManager.RunningTaskInfo t : screen.tasks()) if (t.topActivity != null && t.topActivity.getPackageName().equals(packageName)) return t.taskId;
        return 0;
    }

    private JSONObject windows() throws Exception {
        String front = screen.front();
        JSONArray list = new JSONArray();
        android.graphics.Point size = screen.size();
        for (ActivityManager.RunningTaskInfo t : screen.tasks()) {
            ComponentName top = t.topActivity == null ? t.baseActivity : t.topActivity;
            if (top == null) continue;
            String page = top.getShortClassName();
            list.put(new JSONObject().put("hwnd", t.taskId).put("pid", t.taskId).put("process_name", apps.label(top.getPackageName())).put("package", top.getPackageName())
                .put("title", page.substring(page.lastIndexOf('.') + 1)).put("is_foreground", top.getPackageName().equals(front))
                .put("rect", new JSONObject().put("x", 0).put("y", 0).put("width", size.x).put("height", size.y)));
        }
        return new JSONObject().put("windows", list).put("front", front.isEmpty() ? "" : apps.label(front)).put("locked", screen.keyguard()).put("awake", screen.interactive());
    }

    private JSONObject capture() throws Exception {
        Screen.View v = current();
        Bitmap b = screen.ui().takeScreenshot();
        if (b == null) throw new Refusal("capture_failed", "Android gave no picture", "the app may forbid pictures; its controls can still be read");
        Bitmap soft = b.copy(Bitmap.Config.ARGB_8888, false);
        float scale = scale(v);
        Bitmap small = Bitmap.createScaledBitmap(soft, Math.round(soft.getWidth() / scale), Math.round(soft.getHeight() / scale), true);
        ByteArrayOutputStream out = new ByteArrayOutputStream(200_000);
        small.compress(Bitmap.CompressFormat.JPEG, 80, out);
        b.recycle();
        soft.recycle();
        body = out.toByteArray();
        return new JSONObject().put("hwnd", task(v.app)).put("format", "jpeg").put("width", small.getWidth()).put("height", small.getHeight()).put("physical_rect", rect(v));
    }

    // ── several steps ───────────────────────────────────────────────────────

    /** Values that earlier steps read under a name, for later steps, also in another app. */
    private final Kept kept = new Kept();
    /** An app was opened or a field was set without a touch or a key. */
    private boolean acted;

    /** The step with {name} replaced by what was read under that name. */
    private JSONObject filled(JSONObject step) throws JSONException, Refusal {
        String json = step.toString(), full = kept.fill(json, step.optString("step").equals("read") ? step.optString("as") : "", value -> {
            String quoted = JSONObject.quote(value);
            return quoted.substring(1, quoted.length() - 1);
        });
        return full.equals(json) ? step : new JSONObject(full);
    }

    /**
     * Whether something is so: a control holds or shows a text or a state, or a text is on the screen.
     * Yes has to be seen twice in a row. No waits a moment, because an app may be about to show it.
     */
    private JSONObject expect(JSONObject step) throws Exception {
        String text = step.getString("text"), want = Outline.clean(text).toLowerCase(Locale.ROOT);
        boolean gone = step.optBoolean("gone");
        String shows = "";
        boolean more = false;
        int yes = 0;
        for (long until = SystemClock.uptimeMillis() + step.optLong("timeout_ms", 1500); ; SystemClock.sleep(60)) {
            Screen.View v = look();
            screen.ticks(v);
            boolean so = false;
            if (step.has("target")) {
                Outline.Line l = find(step.getJSONObject("target"));
                shows = l.says();
                boolean state = want.matches("on|off|selected|disabled|open|closed");
                so = state ? (", " + l.states.replaceFirst("^looks ", "") + ",").contains(", " + want + ",") : shows.toLowerCase(Locale.ROOT).contains(want);
            } else {
                so = contains(v, text);
                for (Outline.Line l : v.lines) if (so && l.says().toLowerCase(Locale.ROOT).contains(want)) { shows = l.says(); break; }
                more = goesOn(v);
            }
            yes = so != gone ? yes + 1 : 0;
            boolean late = SystemClock.uptimeMillis() > until;
            if (yes < 2 && !late) continue;
            // What a list has outside the screen was not looked at.
            String answer = yes > 0 && !(gone && more) ? "yes" : yes > 0 || !gone && more ? "unknown" : "no";
            if (!answer.equals("yes")) throw new Refusal("expected_" + answer, (answer.equals("no") ? "no, " : "unknown, ") + Outline.quote(text) + (gone ? " is gone" : "") + (answer.equals("unknown") ? ": the list has more than the screen shows" : "")
                + (shows.isEmpty() ? "" : ": " + shows));
            return new JSONObject().put("answer", answer).put("detail", "yes" + (shows.isEmpty() ? "" : ": " + shows));
        }
    }

    private JSONObject batch(JSONObject op) throws Exception {
        boolean sent = false;
        JSONArray steps = op.optJSONArray("steps");
        JSONArray done = new JSONArray();
        boolean ok = true, keepGoing = op.optBoolean("keep_going");
        long started = SystemClock.uptimeMillis();
        boolean needEarlier = false;
        for (int i = 0; steps != null && i < steps.length(); i++) {
            JSONObject step = steps.getJSONObject(i), condition = step.optJSONObject("condition");
            if (step.optString("step").matches("act|launch|front")) Guard.touches(screen.unwatched(), nobody);
            needEarlier |= condition != null && condition.optBoolean("new");
            if (step.optString("step").equals("read")) kept.name(step.optString("as"));
        }
        // While the person's finger is at work, a batch that wants to act waits for it to rest.
        for (long until = started + STILL_MAX_MS; steps != null && steps.length() > 0 && screen.lastTouch() > SystemClock.uptimeMillis() - STILL_MS && SystemClock.uptimeMillis() < until; ) SystemClock.sleep(100);
        started = SystemClock.uptimeMillis();
        guard.begin(started - STILL_MS);
        int failed = 0;
        for (int i = 0; steps != null && i < steps.length() && ok; i++) {
            JSONObject step = steps.getJSONObject(i), out = new JSONObject();
            // Whether something was sent is told for each step by itself.
            acted = false;
            follows = sent;
            input = new Input(screen.ui(), screen.framesPerSecond());
            long from = SystemClock.uptimeMillis(), readBefore = reading;
            int readsBefore = reads;
            moving = "";
            JSONObject next = i + 1 < steps.length() ? steps.getJSONObject(i + 1).optJSONObject("target") : null;
            JSONObject after = i + 1 < steps.length() ? steps.getJSONObject(i + 1).optJSONObject("kind") : null;
            resumed = i > 0 && steps.getJSONObject(i - 1).optString("step").matches("launch|front") && !fresh ? screen.front() : null;
            typingNext = next == null && after != null && after.optString("action").equals("type_text");
            wanted = next != null && next.optString("by").equals("locator") ? next.optString("name") : null;
            try {
                Object result;
                guard.check(SystemClock.elapsedRealtime(), screen.lastTouch());
                step = filled(step);
                if (needEarlier && step.optString("step").matches("act|launch|front")) earlier = look().lines;
                switch (step.optString("step")) {
                    case "front": result = front(step.getString("app")); break;
                    case "launch": result = open(step.getString("path")); break;
                    case "act": result = act(step); break;
                    case "wait": {
                        JSONObject waited = await(step), condition = step.optJSONObject("condition");
                        if (!waited.optBoolean("satisfied")) {
                            String what = condition.has("any") ? "none of " + condition.getJSONArray("any").toString() : Outline.quote(condition.getString("text"));
                            double seconds = Math.round(waited.getLong("waited_ms") / 100.0) / 10.0;
                            what += condition.optString("kind").equals("text_gone") ? " is still there" : condition.has("any") ? " appeared" : " did not appear";
                            throw new Refusal(waited.getBoolean("rested") ? "settled" : "timeout", what + " after " + seconds + " s" + (waited.getBoolean("rested") ? ", and the screen has come to rest" : ""), waited.getBoolean("rested") ? "look at what is there instead; full waits to the end" : null);
                        }
                        result = waited;
                        break;
                    }
                    case "read": result = values(step); break;
                    case "expect": result = expect(step); break;
                    case "observe": result = describe(look()); break;
                    default: throw new Refusal("invalid_request", "unknown step " + step.optString("step"));
                }
                out.put("ok", true).put("result", result);
            } catch (Refusal e) {
                // The steps of a list of small things that do not need each other.
                ok = keepGoing && !e.code.matches("human_interrupted|touches_not_watched|caller_gone|locked|permission_dialog|deadline");
                sent |= e.sent;
                out.put("ok", false).put("error", error(receipt(e)));
                if (failed == 0) failed = i + 1;
            }
            sent |= input.sent() || acted;
            done.put(out.put("ms", SystemClock.uptimeMillis() - from).put("read_ms", (reading - readBefore) / 1_000_000).put("reads", reads - readsBefore));
        }
        // Whether the phone got anything, and whether the same request may be sent once more as it is.
        String at = screen.front();
        if (mine.contains(at)) used.put(at, SystemClock.elapsedRealtime());
        JSONObject out = new JSONObject().put("steps", done).put("completed", failed == 0).put("ms", SystemClock.uptimeMillis() - started).put("sent", sent).put("may_repeat", !sent);
        if (failed > 0) out.put("failed_step", failed);
        if (op.optBoolean("apps", false)) {
            java.util.LinkedHashSet<String> open = new java.util.LinkedHashSet<>();
            for (ActivityManager.RunningTaskInfo t : screen.tasks()) if (t.topActivity != null && open.size() < 12) open.add(apps.label(t.topActivity.getPackageName()));
            out.put("apps", new JSONArray(open));
        }
        // Who did not ask for the screen needs it when something went wrong.
        if (done.length() == 0) present();
        if (failed == 0 && (acted || input.sent()) && done.length() > 0 && !op.optBoolean("observe")) {
            // Nobody asked for the screen. A question that came up would go unnoticed, and what was pressed is not done yet.
            JSONObject last = done.getJSONObject(done.length() - 1).optJSONObject("result");
            String asks = question(current());
            if (last != null && !asks.isEmpty()) last.put("detail", (last.optString("detail").isEmpty() ? "" : last.getString("detail") + "; ") + "a dialog is open now: " + asks);
        }
        if (failed > 0 || op.optBoolean("observe")) out.put("after", describe(current(), op.optBoolean("changes")));
        if (op.optBoolean("capture", false)) {
            try { out.put("capture", capture()); } catch (Refusal e) { out.put("capture", new JSONObject().put("error", e.getMessage())); }
        }
        return out;
    }

    /** Keys that enter nothing: they also work on a lock screen, and lead away from a question. */
    private static final String HARMLESS = "back|home|wake|sleep|volumeup|volumedown|mute|playpause|escape|esc|notifications";

    /** Asked before anything goes to the screen. */
    private void checkInput() throws Refusal { checkInput(null); }

    private void checkInput(Outline.Line line) throws Refusal {
        // To decline a permission needs nobody's leave.
        boolean declines = line != null && Guard.decline(line.node.id);
        Guard.screen(screen.locked() || screen.keyguard(), !declines && screen.asking());
        Guard.touches(screen.unwatched(), nobody);
        guard.check(SystemClock.elapsedRealtime(), screen.lastTouch());
    }

    static JSONObject error(Refusal e) throws JSONException {
        // `retryable` means the same as in winhand: nothing was sent.
        JSONObject o = new JSONObject().put("code", e.code).put("message", e.getMessage()).put("retryable", !e.sent).put("sent", e.sent);
        if (e.hint != null) o.put("hint", e.hint);
        return o;
    }

    /**
     * Brings something from the screen into the answer: a control and what is in it, the first rows of
     * a list, or the lines with certain words. A list goes on until enough rows have been read.
     */
    private JSONObject values(JSONObject step) throws Exception {
        String words = Outline.clean(step.optString("text")).toLowerCase(Locale.ROOT), name = step.optString("as");
        int count = step.optInt("count", 0);
        note = "";
        if (isClipboard(step.optJSONObject("target"))) {
            ClipData clip = screen.context.getSystemService(ClipboardManager.class).getPrimaryClip();
            CharSequence has = clip == null || clip.getItemCount() == 0 ? null : clip.getItemAt(0).coerceToText(screen.context);
            JSONObject out = new JSONObject().put("read", has == null ? "the clipboard is empty" : has.toString()).put("detail", "");
            return name.isEmpty() ? out : keep(out, name, has == null ? "" : has.toString(), "the clipboard");
        }
        screen.ticks(current());
        Outline.Line on = step.has("target") ? find(step.getJSONObject("target")) : null;
        Screen.View v = view;
        if (count > 0) return first(v, on, count, words, name);
        StringBuilder out = new StringBuilder();
        for (long until = SystemClock.uptimeMillis() + 800; on == null && !words.isEmpty() && !(name.isEmpty() ? contains(v, words) : Kept.isThere(v.lines, words)) && SystemClock.uptimeMillis() < until; ) {
            screen.awaitEvent(screen.lastEvent(), SystemClock.uptimeMillis() + 200);
            v = look();
        }
        int depth = -1;
        List<Outline.Line> within = new ArrayList<>();
        for (Outline.Line l : v.lines) {
            if (on != null) {
                if (l == on) depth = l.depth;
                else if (depth < 0) continue;
                else if (l.depth <= depth) break;
            }
            within.add(l);
            List<String> rows = words.isEmpty() || !name.isEmpty() || l.node.password ? null : Outline.linesWith(l.node.text, words);
            if (rows != null && !rows.isEmpty()) {
                // A whole file can be one control. Only its lines were asked for.
                out.append(l.role).append(l.node.id.isEmpty() ? "" : " #" + l.node.id).append(", ").append(rows.size()).append(rows.size() == 1 ? " line with it:\n" : " lines with it:\n");
                for (String row : rows) out.append("  ").append(row).append('\n');
                continue;
            }
            if (!words.isEmpty() && !l.says().toLowerCase(Locale.ROOT).contains(words)) continue;
            for (int i = Math.max(0, depth); i < l.depth; i++) out.append("  ");
            // A line is cut where it gets long; one that was asked for is given whole.
            String whole = l == on ? Outline.clean(l.node.text) : "";
            out.append(whole.length() > 200 ? l.role + " " + Outline.quote(whole) : l.says()).append('\n');
        }
        if (!name.isEmpty()) {
            // Under a name goes the value alone, and only when it is clear which one.
            Outline.Line one = on != null && words.isEmpty() ? on : Kept.meant(within, words);
            if (one.node.password) throw new Refusal("protected", "what a password field holds is not told");
            return keep(new JSONObject().put("read", out.toString().trim()).put("detail", note), name, Kept.value(one), one.label());
        }
        if (out.length() == 0 && !words.isEmpty()) for (Screen.Pane p : screen.read(true).panes) for (Node n : p.nodes) {
            String has = Outline.clean(n.text.isEmpty() ? n.description : n.text);
            if (n.web && !n.visible && n.children.isEmpty() && has.toLowerCase(Locale.ROOT).contains(words)) out.append(Outline.role(n, n)).append(' ').append(Outline.quote(has)).append(" (outside the screen)\n");
        }
        // That something is not there is an answer too, for example after deleting it.
        if (out.length() == 0) out.append("nothing on the screen contains it");
        return new JSONObject().put("read", out.toString().trim()).put("detail", note);
    }

    /** Carries a value on under a name and says so. */
    private JSONObject keep(JSONObject out, String name, String value, String from) throws JSONException, Refusal {
        kept.put(name, value, from);
        return out.put("value", value);
    }

    /** The first rows of a list, or of those with certain words. */
    private JSONObject first(Screen.View v, Outline.Line on, int count, String words, String name) throws Exception {
        // Results may still be on their way.
        for (long until = SystemClock.uptimeMillis() + APPEAR_MS; on == null && SystemClock.uptimeMillis() < until; ) {
            Node there = Rows.inner(v.lines, mainList(v));
            if (there != null && !Rows.of(v.lines, there, "").isEmpty()) break;
            screen.awaitEvent(screen.lastEvent(), SystemClock.uptimeMillis() + 250);
            v = look();
        }
        Node list = on == null ? Rows.inner(v.lines, mainList(v)) : on.node;
        while (list != null && !list.scrollable) list = list.parent;
        // A short page has rows and no list around them.
        boolean aside = list == null && goesOn(v);
        if (list == null) list = v.panes.isEmpty() ? new Node() : v.panes.get(0).top;
        Rows rows = new Rows();
        // Why there are fewer rows than were asked for. A list has ended only when it says so.
        String end = "that is all the list has", more = "the list goes on, and more rows could not be read", why = more;
        // On a slow phone a list follows the finger a little way only, and a turn brings no row that is new.
        long until = SystemClock.uptimeMillis() + 30_000;
        for (int idle = 0; ; ) {
            idle = rows.look(view.lines, list, words) > 0 || !rows.stood ? 0 : idle + 1;
            boolean ended = !list.moreAfter;
            if (ended) why = aside ? "the page goes on to the side" : list.scrollable && !list.moreBefore ? "the list does not tell whether it goes on" : end;
            if (rows.size() >= count || ended || idle > 2 || SystemClock.uptimeMillis() > until) break;
            long source = list.source;
            int window = list.window;
            if (!turn(list, true, .6)) {
                // A web page says that it goes on even at its end.
                why = list.web ? end : more;
                break;
            }
            list = null;
            why = more;
            for (Screen.Pane p : view.panes) for (Node n : p.nodes) if (n.source == source && n.window == window && n.scrollable) list = n;
            if (list == null) { why = "the list has gone from the screen"; break; }
        }
        StringBuilder read = new StringBuilder();
        int n = 0;
        for (String row : rows.first(count)) read.append(++n).append(". ").append(row).append('\n');
        String values = read.toString().trim();
        if (rows.jumped) read.append("(the list jumped, so rows between these may be missing)\n");
        if (n < count) read.append('(').append(why).append(")\n");
        JSONObject out = new JSONObject().put("read", read.toString().trim()).put("detail", note);
        if (name.isEmpty()) return out;
        if (rows.jumped || n < count && !why.equals(end)) throw new Refusal("not_found", "only " + n + " of " + count + " rows were read for certain: " + (rows.jumped ? "the list jumped" : why));
        return keep(out, name, values, "the list");
    }

    // ── opening ─────────────────────────────────────────────────────────────

    private JSONObject open(String what) throws Exception {
        wake();
        checkInput();
        String w = what.trim().toLowerCase(Locale.ROOT);
        if (w.equals("notifications") || w.equals("quick settings")) { panel(w); return new JSONObject().put("detail", "opened " + w).put("hwnd", 0); }
        android.content.Intent intent = apps.resolve(what);
        String before = screen.front();
        if (before.equals(Screen.SYSTEM_UI)) {
            // An app that starts below the open notifications stays hidden there.
            long shut = SystemClock.uptimeMillis();
            acted = true;
            new ProcessBuilder("cmd", "statusbar", "collapse").start().waitFor();
            screen.settle(shut, 400, 120, 1500);
            before = screen.front();
        }
        String target = intent.getComponent() == null ? intent.getPackage() : intent.getComponent().getPackageName();
        // An address opens a page of its own, and the way back would lead out of it.
        // An address or a page of Settings opens where it was asked for. Only an app that is opened by its name comes back where it was left.
        fresh = intent.getData() != null || !intent.hasCategory(android.content.Intent.CATEGORY_LAUNCHER);
        // Settings keeps nothing that could be lost, and its first page is where every way begins. Another
        // app begins there too when nobody but droidhand has used it since droidhand opened it.
        if ("com.android.settings".equals(target) || ours(target)) {
            fresh = true;
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
        }
        boolean address = intent.getData() != null;
        // Every address gets a page of its own in the list of recent apps. The one before is not needed any more.
        checkInput();
        if (address && page != 0) for (ActivityManager.RunningTaskInfo t : screen.tasks()) if (t.taskId == page) { remove(page); acted = true; }
        long at = SystemClock.uptimeMillis();
        apps.start(intent);
        // What the person touched before is no longer on the screen.
        shownAt = at;
        acted = true;
        pressed = null;
        // An address may open in any app, or in the app that is in front already.
        String front = before;
        for (long until = at + 8000; SystemClock.uptimeMillis() < until; SystemClock.sleep(25)) {
            front = screen.front();
            if (target != null ? front.equals(target) || SystemClock.uptimeMillis() > at + 300 && screen.began(target) : !front.equals(before) || SystemClock.uptimeMillis() > at + 1500 && screen.lastEvent() > at) break;
        }
        rest(at, new ComponentName("", ""));
        String browser = target == null && String.valueOf(intent.getScheme()).startsWith("http") ? apps.browser() : "";
        filled(browser, 6000);
        front = screen.front();
        if (address) page = 0;
        if (address && front.equals(browser)) for (ActivityManager.RunningTaskInfo t : screen.tasks()) {
            if (t.topActivity != null && t.topActivity.getPackageName().equals(browser) && t.topActivity.getClassName().contains("CustomTab")) { page = t.taskId; break; }
        }
        if (target != null) mine.add(target);
        boolean there = target == null || front.equals(target) || screen.began(target);
        return new JSONObject().put("hwnd", task(front)).put("app", apps.label(front)).put("package", front)
            .put("detail", there ? "opened " + apps.label(front) : "started " + what + ", but " + apps.label(front) + " is in front");
    }

    /** When droidhand last left each app, by the clock that Android's list of tasks uses. */
    private final java.util.Map<String, Long> used = new java.util.HashMap<>();

    /** The task of the last address that was opened as a page of its own. */
    private int page;
    private final java.util.Set<String> mine = new java.util.HashSet<>();

    private boolean ours(String packageName) {
        Long left = packageName == null ? null : used.get(packageName);
        if (left == null) return false;
        for (ActivityManager.RunningTaskInfo t : screen.tasks()) {
            if (t.baseActivity == null || !t.baseActivity.getPackageName().equals(packageName)) continue;
            try {
                return android.app.TaskInfo.class.getField("lastActiveTime").getLong(t) <= left + 5000 && screen.lastTouch() < 0 && screen.unwatched() == null;
            } catch (ReflectiveOperationException unknown) { return false; }
        }
        return false;
    }

    /** Brings an app forward unless it is there already. It is named as in a list of windows, or by its number there. */
    private JSONObject front(String app) throws Exception {
        wake();
        String front = screen.front(), want = Outline.clean(app).toLowerCase(Locale.ROOT);
        for (ActivityManager.RunningTaskInfo t : screen.tasks()) {
            if (!want.equals(String.valueOf(t.taskId))) continue;
            ComponentName top = t.topActivity == null ? t.baseActivity : t.topActivity;
            if (top == null) break;
            if (top.getPackageName().equals(front)) return new JSONObject().put("detail", "");
            return open(top.getPackageName());
        }
        for (Screen.Pane p : current().panes) {
            String name = apps.label(p.app).toLowerCase(Locale.ROOT);
            if (name.equals(want) || p.app.equals(want) || p.title.toLowerCase(Locale.ROOT).equals(want) || name.startsWith(want + " ")) return new JSONObject().put("detail", "");
        }
        return open(app);
    }

    /** Looks, and waits a moment while no window has the focus: Android tells of an app's window late after a start or a new connection. */
    private void present() throws Exception {
        for (long until = SystemClock.uptimeMillis() + 1500; ; SystemClock.sleep(50)) {
            boolean there = screen.only != null || look().locked;
            if (screen.only == null) for (Screen.Pane p : view.panes) there |= p.focused && !p.lines.isEmpty();
            if (there || SystemClock.uptimeMillis() >= until) { if (screen.only != null) look(); return; }
        }
    }

    /** Waits while a page that has just come up is still empty or only shows that it is loading. */
    private void filled(String browser, long max) throws Exception {
        for (long until = SystemClock.uptimeMillis() + max; SystemClock.uptimeMillis() < until; ) {
            Screen.View v = look();
            int says = 0;
            boolean emptyWeb = v.app.equals(browser);
            for (Outline.Line l : v.lines) if (!l.role.equals("Progress") && !l.name.isEmpty()) says++;
            for (Screen.Pane p : v.panes) for (Node n : p.nodes) if (n.className.endsWith("WebView") && n.visible) emptyWeb = n.children.isEmpty();
            if (says >= 3 && !emptyWeb) return;
            long now = SystemClock.uptimeMillis();
            screen.awaitEvent(now, Math.min(until, now + 300));
            screen.settle(now, 0, 100, 600);
        }
    }

    private void panel(String which) throws Exception {
        long at = SystemClock.uptimeMillis();
        acted = true;
        new ProcessBuilder("cmd", "statusbar", which.equals("notifications") ? "expand-notifications" : "expand-settings").start().waitFor();
        screen.settle(at, 500, 200, 2000);
        // On a slow phone it is not there yet.
        while (!screen.front().equals(Screen.SYSTEM_UI) && SystemClock.uptimeMillis() < at + 2500) SystemClock.sleep(40);
        screen.settle(SystemClock.uptimeMillis(), 0, 120, 1000);
    }

    // ── acting ──────────────────────────────────────────────────────────────

    private JSONObject act(JSONObject op) throws Exception {
        wake();
        JSONObject kind = op.getJSONObject("kind"), target = op.optJSONObject("target");
        String action = kind.getString("action");
        // Keys are judged one by one: some do no harm on a lock screen.
        if (!action.equals("hotkey")) Guard.screen(screen.locked() || screen.keyguard(), false);
        Guard.touches(screen.unwatched(), nobody);
        guard.check(SystemClock.elapsedRealtime(), screen.lastTouch());
        openedBy = pressedAs;
        pressedAs = null;
        Outline.Line hit = null;
        String was = null;
        Screen.View old = null;
        spotted = null;
        String stood = action.equals("scroll") ? places(current()) : "";
        long at = SystemClock.uptimeMillis();
        ComponentName before = screen.top();
        String detail = "";
        note = "";
        rested = false;
        switch (action) {
            case "invoke": {
                Outline.Line line = find(target);
                if (line != null && line != BACK) {
                    if (line.node.checkable && line.node.checked < 0) {
                        Node n = line.node;
                        screen.ticks(view);
                        for (Outline.Line l : view.lines) if (l.node == n) line = l;
                    }
                    hit = line;
                    was = state(line);
                    old = view;
                }
                press(line, target, 1, false);
                break;
            }
            case "click": press(find(target), target, kind.optInt("count", 1), kind.optString("button").equals("right")); break;
            case "type_text": detail = type(target, kind.getString("text"), false); break;
            case "set_value": detail = set(target, kind.getString("value")); break;
            case "hotkey": key(strings(kind.getJSONArray("keys"))); break;
            case "scroll": detail = scroll(target, kind); break;
            case "window_state": state(kind.getString("state")); break;
            default: throw new Refusal("invalid_request", "unknown action " + action);
        }
        if (action.matches("invoke|click")) pressedAs = target.optString("name");
        if (untouched) {
            untouched = false;
            return new JSONObject().put("detail", detail);
        }
        // Looking for the control may have taken seconds of scrolling. What the app has to answer is the press after it.
        at = Math.max(at, input.began());
        boolean changed = rested || rest(at, before);
        if (!changed && !rested && action.matches("invoke|click")) {
            // Some pages take their time to appear, such as the list of apps to share with.
            long seen = screen.lastEvent(), wait = at + 1500;
            screen.awaitEvent(Math.max(seen, at), wait);
            if (screen.lastEvent() > seen || !java.util.Objects.equals(before, screen.top())) changed = rest(at, before);
        }
        if (hit != null) arrived(hit, was, old);
        boolean quietly = false;
        for (Outline.Line l : view.lines) quietly |= l.node.checked < 0 && l.node.checkable;
        if (!changed && !quietly && detail.isEmpty() && action.matches("invoke|click")) detail = "nothing changed on the screen";
        if (!note.isEmpty()) detail = detail.isEmpty() ? note : note + "; " + detail;
        JSONObject out = new JSONObject().put("detail", detail);
        if (action.equals("scroll")) out.put("moved", !places(view).equals(stood));
        return out;
    }

    /** Looks whether the one press arrived. Whether it is worth another one is for the caller to say. */
    private void arrived(Outline.Line line, String was, Screen.View old) throws Exception {
        // A round button that is on stays on.
        if (was != null && !was.equals("state not told") && !(was.equals("on") && line.role.equals("RadioButton"))) {
            // The new state is drawn a moment after the press was heard.
            for (long until = SystemClock.uptimeMillis() + 900; ; SystemClock.sleep(60)) {
                look();
                if (line.node.web) screen.ticks(view);
                boolean same = false;
                // A box without a name may show another row by now, which says nothing about this one.
                for (Outline.Line l : view.lines) if (l.number == line.number || !l.name.isEmpty() && l.label().equals(line.label()) && l.node.source == line.node.source && l.node.window == line.node.window) same = was.equals(state(l));
                if (!same) return;
                if (SystemClock.uptimeMillis() > until) throw new Refusal("not_taken", "it was pressed and still is " + was, "press it again if it has to change", true);
            }
        }
        if (tipOnly(line.node.window, old)) throw new Refusal("not_taken", "the press closed what lay over the page and did nothing else", "press it again", true);
    }

    /** "on", "off" or what else a line says of the box or switch in it. Null when it has none. */
    private static String state(Outline.Line l) {
        String s = l.states.replaceFirst("^looks ", "");
        int comma = s.indexOf(',');
        s = comma < 0 ? s : s.substring(0, comma);
        return s.matches("on|off|partly on|state not told") ? s : null;
    }

    /** Whether all that a press in `window` did was to close another small window, such as a tip. An app that puts the keyboard away has heard the press. */
    private boolean tipOnly(int window, Screen.View old) {
        List<Integer> now = windows(view), then = windows(old);
        // The page that was there has to be there still.
        if (view.panes.isEmpty() || !view.panes.get(0).focused || !now.contains(window) || !then.containsAll(now)) return false;
        boolean closed = false;
        for (Screen.Pane p : old.all) closed |= p.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD && !now.contains(p.id);
        if (!closed) return false;
        String said = signature(old), is = signature(view);
        // What was said before begins or ends with what is said now, and the rest was the tip.
        return said.length() - is.length() < 400 && said.contains(is);
    }

    /**
     * After a step: waits for the app to react, for a page that Android has started to be drawn, and
     * for the screen to come to rest. A screen is at rest when nothing was reported for a moment, or
     * when it reports changes and still reads the same, as with a clock or a playing video.
     */
    private boolean rest(long since, ComponentName before) throws Exception {
        Screen.View old = view;
        String was = old == null ? "" : signature(old);
        long end = since + 4000;
        screen.awaitEvent(since, since + 200);
        ComponentName top = screen.top();
        boolean moved = before != null && !before.equals(top);
        String last = null, place = null;
        long same = 0;
        while (true) {
            screen.settle(since, 0, QUIET_MS, SystemClock.uptimeMillis() - since + 160);
            long now = SystemClock.uptimeMillis();
            Screen.View v = look();
            boolean app = false;
            for (Screen.Pane p : v.panes) if (p.focused && !p.lines.isEmpty()) app = true;
            // A page that was started but is not here yet.
            if (top != null && moved && app && !v.app.equals(top.getPackageName()) && now < since + 2500) app = false;
            String is = signature(v);
            // A dialog grows into its place; so does a page that slides in, and neither says so.
            if (old != null && !windows(v).equals(windows(old))) moved = true;
            boolean quiet = now - screen.lastEvent() >= QUIET_MS;
            if (!is.equals(last)) same = now;
            // Android tells late where a moving window is. One that fills the screen has arrived.
            boolean slides = !v.panes.isEmpty() && beyond(v) && now < since + 1500;
            boolean arrived = !slides && (!moved || is.equals(last) && (fills(v) || now - same >= 200));
            if (wanted != null && app && !slides && !is.equals(was)) {
                List<Outline.Line> there = Outline.named(v.lines, wanted);
                String spot = there.size() == 1 ? there.get(0).number + "@" + there.get(0).node.left + "," + there.get(0).node.top : null;
                if (spot != null && spot.equals(place)) return true;
                place = spot;
            }
            boolean still = app && arrived && (quiet || is.equals(last)), loading = loading(v, moved);
            if (still && !loading) return !is.equals(was);
            if (now >= (loading ? since + 3000 : app ? since + 2000 : end)) {
                moving = loading ? "still loading" : app ? changing(last, v) : "no app is in front yet";
                return !is.equals(was);
            }
            if (loading && still) screen.awaitEvent(screen.lastEvent(), now + 150);
            last = is;
            if (!app) screen.awaitEvent(screen.lastEvent(), now + 100);
            else if (moved) SystemClock.sleep(40);
        }
    }

    /** A page that shows a turning wheel, or has just come up with next to nothing on it. */
    private static boolean loading(Screen.View v, boolean moved) {
        int says = 0;
        for (Outline.Line l : v.lines) {
            if (l.role.equals("Progress") && l.value.isEmpty() && l.name.isEmpty()) return true;
            if (!l.name.isEmpty()) says++;
        }
        // A browser may draw a progress bar under the address.
        for (Screen.Pane p : v.panes) for (Node n : p.nodes) if (n.visible && n.id.equals("progress_bar_animating_view")) return true;
        if (moved && says < 2) return true;
        // A list over most of the screen that has no rows yet.
        Node list = mainList(v);
        if (list == null || list.web || size(list) < (long) v.width * v.height * 2 / 5) return false;
        for (Outline.Line l : v.lines) if (l.node != list && !l.name.isEmpty() && l.node.isInside(list)) return false;
        return true;
    }

    /** The first line that reads differently from the look before. */
    private static String changing(String last, Screen.View v) {
        for (Outline.Line l : v.lines) if (last != null && !last.contains(l.name + l.value + l.states)) return l.label() + " keeps changing";
        return "the screen keeps moving";
    }

    /** Whether the front window lies partly outside the screen: it is still sliding in. */
    private static boolean beyond(Screen.View v) {
        Rect r = v.panes.get(0).bounds;
        return r.left < -8 || r.top < -8 || r.right > v.width + 8 || r.bottom > v.height + 8;
    }

    private static boolean fills(Screen.View v) {
        if (v.panes.isEmpty()) return false;
        Rect r = v.panes.get(0).bounds;
        return r.left == 0 && r.top == 0 && r.right == v.width && r.bottom == v.height;
    }

    /** What a dialog in front says, with its buttons. Empty when an app's whole page is in front. */
    private static String question(Screen.View v) {
        if (v.panes.isEmpty() || v.locked) return "";
        Screen.Pane p = v.panes.get(0);
        if (!p.focused || p.type != AccessibilityWindowInfo.TYPE_APPLICATION || p.bounds.width() >= v.width * .97 && p.bounds.height() >= v.height * .85) return "";
        return Outline.quote(Outline.summary(p.lines));
    }

    private static List<Integer> windows(Screen.View v) {
        List<Integer> ids = new ArrayList<>();
        for (Screen.Pane p : v.all) ids.add(p.id);
        return ids;
    }

    /** What the screen says and where. */
    private static String signature(Screen.View v) {
        StringBuilder b = new StringBuilder(2000);
        for (Outline.Line l : v.lines) b.append(l.name).append(l.value).append(l.states).append(l.node.left).append(',').append(l.node.top).append('\n');
        return b.toString();
    }

    /** Where things are, for telling whether a list has moved. A clock that runs on it is no move. */
    private static String places(Screen.View v) {
        StringBuilder b = new StringBuilder(2000);
        for (Outline.Line l : v.lines) b.append(l.name).append(l.node.left).append(',').append(l.node.top).append('\n');
        return b.toString();
    }

    private static List<String> strings(JSONArray a) throws JSONException {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        return out;
    }

    /** The control a step is about, as it is on the screen now. Null for a point. */
    private Outline.Line find(JSONObject target) throws Exception {
        if (target == null) throw new Refusal("invalid_request", "this step needs a control");
        String by = target.optString("by");
        if (by.equals("point") || by.equals("place")) return null;
        if (by.equals("token")) {
            String token = target.getString("token");
            int colon = token.indexOf(':');
            if (!token.substring(0, Math.max(0, colon)).equals(epoch)) throw new Refusal("stale_token", "that number is from before droidhand restarted", "look again");
            int number = Integer.parseInt(token.substring(colon + 1));
            look();
            if (shown.contains(number)) for (Outline.Line l : view.lines) if (l.number == number) return l;
            Spot was = places.get(number);
            Outline.Line now = null;
            int same = 0;
            if (was != null) for (Outline.Line l : view.lines) if (was.is(l, scale(view))) { now = l; same++; }
            throw new Refusal("stale_token", "control " + number + " is not on the screen now", same != 1 ? "look again; it may have scrolled away, or its name or its row has changed"
                : (shown.contains(now.number) ? epoch + ":" + now.number + " is " : "there is ") + now.label() + " now" + (now.row.isEmpty() ? "" : ", in a row that says " + Outline.quote(now.row)) + "; look whether it is the one you mean");
        }
        String name = target.optString("name");
        passed.clear();
        cutShort = false;
        giveUpAt = SystemClock.uptimeMillis() + SEEK_MS;
        if (Outline.clean(name).isEmpty()) throw new Refusal("invalid_request", "this step needs a control");
        if (!target.optString("within").isEmpty()) return inRow(target.getString("within"), name);
        List<Outline.Line> found = Outline.named(current().lines, name);
        if (found.isEmpty()) found = Outline.named(look().lines, name);
        long until = SystemClock.uptimeMillis() + APPEAR_MS;
        if (found.isEmpty()) {
            Outline.Line line = Outline.nearly(view.lines, name);
            java.util.Set<Node> meant = new java.util.HashSet<>();
            if (line == null) for (Outline.Line l : view.lines) {
                // A label that runs on into what its field holds.
                if (l.role.equals("Text") && !Outline.weighty(l.name) && l.name.toLowerCase(Locale.ROOT).startsWith(Outline.clean(name).toLowerCase(Locale.ROOT)) && labelled(l) != l) { if (meant.add(labelled(l).node) && line == null) line = l; }
            }
            if (meant.size() > 1) throw new Refusal("ambiguous_target", "several labels begin with " + Outline.quote(name), "use the whole name of one");
            if (line == null && name.matches("(?i)(go )?back|navigate up")) {
                for (String up : new String[] { "Navigate up", "Back", "Up", "Close" }) if (Outline.named(view.lines, up).size() == 1) return Outline.named(view.lines, up).get(0);
                return BACK;
            }
            if (line == null && view.keyboard) {
                // The keyboard takes half the screen, and what is wanted is no field on the other half.
                long at = SystemClock.uptimeMillis();
                checkInput();
                input.key(KeyEvent.KEYCODE_BACK, 0);
                rest(at, screen.top());
                found = Outline.named(view.lines, name);
            }
            // An app comes back where it was left. What is wanted right after opening it is on its way back.
            for (int i = 0; i < 3 && line == null && found.isEmpty() && resumed != null && resumed.equals(view.app); i++) {
                long at = SystemClock.uptimeMillis();
                checkInput();
                input.key(KeyEvent.KEYCODE_BACK, 0);
                rest(at, screen.top());
                if (!view.app.equals(resumed)) {
                    // What another app has under that name is not what was meant.
                    if (!apps.opens(resumed)) throw new Refusal("not_found", "no control is named " + Outline.quote(name) + ", and the way back led to " + apps.label(view.app), "look again");
                    i = 3;
                    open(resumed);
                }
                found = Outline.named(view.lines, name);
                if (!found.isEmpty()) note = "went back to the page that has it";
            }
            for (int tries = 0; line == null && found.isEmpty() && tries < 3; tries++) {
                line = seek(name);
                String ended = places(view);
                // It may still be on its way.
                while (line == null && found.isEmpty() && (SystemClock.uptimeMillis() < until || tries == 0 && loading(view, false) && SystemClock.uptimeMillis() < until + 4000)) {
                    screen.awaitEvent(SystemClock.uptimeMillis(), SystemClock.uptimeMillis() + 300);
                    found = Outline.named(look().lines, name);
                }
                // A page that has filled meanwhile is looked through again.
                if (places(view).equals(ended)) break;
            }
            if (line == null && found.isEmpty() && !cutShort) line = beside(name, null, false);
            if (line != null) {
                if (Outline.named(List.of(line), name).isEmpty()) note = "took " + line.label();
                return line;
            }
        }
        if (found.isEmpty()) throw new Refusal("not_found", "no control is named " + Outline.quote(name) + (cutShort ? " as far as the search came, and the list goes on" : ""), passed.isEmpty() ? null : "the list has " + String.join(", ", passed));
        if (found.size() > 1 && setting) {
            List<Outline.Line> takes = new ArrayList<>();
            for (Outline.Line l : found) if (Outline.settable(l)) takes.add(l);
            if (takes.size() == 1) return takes.get(0);
        }
        if (found.size() > 1) throw new Refusal("ambiguous_target", "several controls are named " + Outline.quote(name));
        return found.get(0);
    }

    /** Stands for the phone's own way back, where the page has no button for it. */
    private static final Outline.Line BACK = new Outline.Line(new Node(), 0, "Button", List.of("Back"), "", "");

    private void press(Outline.Line line, JSONObject target, int times, boolean hold) throws Exception {
        long spring = springsBack - SystemClock.uptimeMillis();
        if (spring > 0) SystemClock.sleep(spring);
        checkInput(line);
        if (line == BACK) {
            input.key(KeyEvent.KEYCODE_BACK, 0);
            note = "with the phone's back key";
            return;
        }
        if (line == null) {
            pressed = null;
            int[] p = point(target);
            Screen.View latest = look();
            if (spotted != null) {
                Node row = picturedRow(target.getString("within"), pictured);
                if (!row.contains(p[0], p[1]) || !screen.inPlace(row)) throw new Refusal("moving", "the pictured row moved", "look again");
                String over = named(latest, p[0], p[1], row);
                if (over != null) throw new Refusal("covered", "the pictured word is covered by " + over);
            }
            String there = named(latest, p[0], p[1], null);
            if (there != null) allow(there);
            checkInput();
            if (hold) input.press(p[0], p[1]); else input.tap(p[0], p[1], times, 20);
            return;
        }
        // A moving page or a recycled row is not a reason to substitute a different control.
        String spot = "";
        int sought = 0;
        long enabledBy = SystemClock.uptimeMillis() + 1000, seekBy = SystemClock.uptimeMillis() + SEEK_MS;
        for (int i = 0; ; i++) {
            look();
            Outline.Line now = again(line, target);
            // A page that fills up can jump back to its beginning, and a list on a slow screen arrives late. A name is then looked for again, a number is not.
            if (now == null && sought < 3 && SystemClock.uptimeMillis() < seekBy && target != null && target.optString("by").equals("locator") && target.optString("within").isEmpty()
                && !view.panes.isEmpty() && view.panes.get(0).id == line.node.window && !Outline.weighty(line.name)) {
                sought++;
                now = find(target);
                if (now == BACK || now != null && now.node.window != line.node.window) now = null;
            }
            if (now == null) throw new Refusal("stale_token", line.label() + " has just gone from the screen, or its row has changed", "look again");
            line = now;
            // A button such as Save wakes up a moment after the text it waits for was typed.
            if (!line.node.enabled && follows && SystemClock.uptimeMillis() < enabledBy) {
                i--;
                SystemClock.sleep(60);
                continue;
            }
            // On a page where a clock runs or a video plays something is always reported. There it counts that the control stays where it is.
            String at = now.node.left + "," + now.node.top + "," + now.node.right + "," + now.node.bottom;
            if ((screen.lastEvent() <= view.at || at.equals(spot)) && screen.inPlace(line.node)) break;
            if (i >= 12) throw new Refusal("moving", line.label() + " does not hold still", "look again");
            spot = at;
            SystemClock.sleep(50);
        }
        checkInput(line);
        allow(line.name.isEmpty() ? line.node.id : line.name);
        if (Guard.decline(line.node.id)) {
            // Never inject a coordinate into a permission question, even for a refusal.
            if (hold || times != 1 || !line.node.enabled || !line.node.clickable) throw new Refusal("permission_dialog", "only a single decline is allowed");
            acted = true;
            if (!((AccessibilityNodeInfo) line.node.handle).performAction(AccessibilityNodeInfo.ACTION_CLICK)) throw new Refusal("not_taken", "Android did not confirm the decline");
            return;
        }
        if (typingNext && line.node.web && line.node.editable && line.node.enabled) {
            // The next step types into it. The text goes there without the cursor, so the browser does not
            // zoom in on the field and the keyboard does not cover half of the page.
            pressed = (AccessibilityNodeInfo) line.node.handle;
            untouched = true;
            return;
        }
        if (!hold && times == 1 && !line.node.web && !line.node.editable && line.node.clickable && line.node.enabled && (SystemClock.uptimeMillis() < cursorAt + KEYBOARD_MS || screen.sliding()) && free(view, line.node) != null) {
            // The page is making room for the keyboard or comes to its place. A press that the app
            // carries out itself does not depend on where the control is at this moment.
            pressed = null;
            // A timeout can look like a rejected action. Never follow it with a tap.
            acted = true;
            if (!((AccessibilityNodeInfo) line.node.handle).performAction(AccessibilityNodeInfo.ACTION_CLICK)) throw new Refusal("unknown_outcome", "the app did not confirm the press", "check the result before repeating it", true);
            return;
        }
        Node n = line.node;
        pressed = n.editable ? (AccessibilityNodeInfo) n.handle : null;
        if (!n.enabled) throw new Refusal("disabled", line.label() + " is disabled");
        Screen.View v = view;
        int[] p = free(v, n);
        if (p != null) {
            String there = named(v, p[0], p[1], null);
            if (there != null) allow(there);
            checkInput();
            if (hold) input.press(p[0], p[1]); else input.tap(p[0], p[1], times, 20);
            return;
        }
        String over = over(v, n);
        // The keyboard, or a browser's own bar over a page: the app presses the control itself, and nothing else can be hit.
        AccessibilityNodeInfo info = (AccessibilityNodeInfo) n.handle;
        int what = hold ? AccessibilityNodeInfo.ACTION_LONG_CLICK : AccessibilityNodeInfo.ACTION_CLICK;
        if ((n.underKeys || n.web && !n.isBehind()) && (hold ? n.longClickable : n.clickable)) {
            checkInput();
            if (!info.performAction(what)) throw new Refusal("unknown_outcome", "the app did not confirm the press", "check the result before repeating it", true);
            acted = true;
            return;
        }
        if (v.keyboard) {
            long at = SystemClock.uptimeMillis();
            checkInput();
            input.key(KeyEvent.KEYCODE_BACK, 0);
            rest(at, screen.top());
            for (Outline.Line l : look().lines) if (l.number == line.number && !view.keyboard) { press(l, target, times, hold); return; }
        }
        // A row at the edge of its list, below a bar: the list can bring it out from there.
        if (!cleared) for (Node list = n.parent; list != null; list = list.parent) {
            boolean down = (n.top + n.bottom) / 2 > (list.top + list.bottom) / 2;
            if (!list.scrollable || !(down ? list.moreAfter : list.moreBefore)) continue;
            cleared = true;
            try {
                if (!turn(list, down, .3)) break;
                rest(SystemClock.uptimeMillis(), screen.top());
                Outline.Line out = again(line, target);
                if (out != null) { press(out, target, times, hold); note = "scrolled it out from under " + over; return; }
            } finally { cleared = false; }
            break;
        }
        throw new Refusal("covered", line.label() + " is covered by " + over, "close what lies over it, or scroll");
    }

    /**
     * The same control in the last look. It may say something else by now, such as how full the battery
     * is. Who asked for it by name gets it when it still has that name.
     */
    private Outline.Line again(Outline.Line line, JSONObject target) {
        if (target != null && !target.optString("within").isEmpty()) {
            List<Outline.Line> rows = holding(target.optString("within"));
            if (rows.size() != 1) return null;
            List<Outline.Line> matches = Outline.inRow(view.lines, rows.get(0).node.row(view.height / 2), target.optString("name"));
            return matches.size() == 1 && matches.get(0).number == line.number ? matches.get(0) : null;
        }
        for (Outline.Line l : view.lines) if (l.number == line.number) return l;
        // What deletes or pays has to be in the same row still.
        if (Outline.weighty(line.name)) return null;
        String called = target == null || !target.optString("by").equals("locator") ? "" : target.optString("name");
        if (!called.isEmpty()) for (Outline.Line l : view.lines) {
            if (l.node.source == line.node.source && l.node.window == line.node.window && (!Outline.named(List.of(l), called).isEmpty() || Outline.nearly(List.of(l), called) != null)) return l;
        }
        return null;
    }

    /** The list was moved already to bring out what is to be pressed. */
    private boolean cleared;

    /** What lies over the middle of a control. */
    private String over(Screen.View v, Node n) {
        String name = named(v, (n.left + n.right) / 2, (n.top + n.bottom) / 2, n);
        return name == null ? "something else" : name;
    }

    /** What a finger would press at a place, other than `not` and what is in it. Null when nothing there is known. */
    private String named(Screen.View v, int x, int y, Node not) {
        for (Screen.Pane p : v.all) {
            if (!p.touch.contains(x, y)) continue;
            if (p.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) return "the keyboard";
            Node top = null;
            boolean later = false;
            for (Node o : p.nodes) {
                later = top != null;
                if (!o.visible || !o.isActionable() || !o.contains(x, y) || not != null && (o.isInside(not) || not.isInside(o))) continue;
                if (top == null || o.isInside(top) || !top.isInside(o) && o.isOver(top, later)) top = o;
            }
            if (top == null) return p.nodes.isEmpty() ? "a window of " + apps.label(p.app) : null;
            for (Node up = top; up != null; up = up.parent) for (Outline.Line l : p.lines) if (l.node == up) return l.label();
            return "a control without a name";
        }
        return null;
    }

    /** Refuses what the caller has ruled out for this request, such as "Pay". */
    private void allow(String name) throws Refusal {
        for (String word : never) {
            if (java.util.regex.Pattern.compile("(?<![\\p{L}\\p{N}])" + java.util.regex.Pattern.quote(Outline.clean(word)) + "(?![\\p{L}\\p{N}])", java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE).matcher(name).find()) {
                throw new Refusal("ruled_out", name + " is ruled out by never: " + Outline.quote(word));
            }
        }
    }

    // ── a control in a row ──────────────────────────────────────────────────

    /** Where a word was found in the picture, for a button that the app does not tell about. */
    private int[] spotted;
    private Outline.Line pictured;

    private Node picturedRow(String within, Outline.Line original) throws Refusal {
        List<Outline.Line> rows = holding(within);
        if (rows.size() != 1 || rows.get(0).number != original.number) throw new Refusal("stale_token", "the pictured row changed", "look again");
        Node row = rows.get(0).node.row(view.height / 2), was = original.node.row(view.height / 2);
        if (row.window != was.window || row.source != was.source || row.left != was.left || row.right != was.right || row.top != was.top || row.bottom != was.bottom) {
            throw new Refusal("moving", "the pictured row moved", "look again");
        }
        return row;
    }

    /**
     * The control `name` in the row that has the words `within`. Rows of a list have the same buttons,
     * and some apps draw a button without telling: then its word is looked for in the picture of the row.
     */
    private Outline.Line inRow(String within, String name) throws Exception {
        if (Outline.clean(within).isEmpty()) throw new Refusal("invalid_request", "within needs a row name");
        look();
        List<Outline.Line> rows = holding(within);
        for (long until = SystemClock.uptimeMillis() + APPEAR_MS; rows.isEmpty(); ) {
            seek(within);
            rows = holding(within);
            if (rows.isEmpty()) { screen.awaitEvent(SystemClock.uptimeMillis(), SystemClock.uptimeMillis() + 150); look(); rows = holding(within); }
            if (rows.isEmpty() && SystemClock.uptimeMillis() > until) throw new Refusal("not_found", "nothing on the screen says " + Outline.quote(within));
        }
        if (rows.size() > 1) throw new Refusal("ambiguous_target", "several rows say " + Outline.quote(within), "use words that only one row has");
        Node row = rows.get(0).node.row(view.height / 2);
        List<Outline.Line> found = Outline.inRow(view.lines, row, name);
        if (found.size() == 1) return found.get(0);
        if (found.size() > 1) throw new Refusal("ambiguous_target", "that row has several " + Outline.quote(name));
        // The row has to stand still, and lie on top, where the word is.
        rest(SystemClock.uptimeMillis(), screen.top());
        pictured = rows.get(0);
        row = picturedRow(within, pictured);
        if (!screen.inPlace(row)) throw new Refusal("moving", "that row does not hold still", "look again");
        Rect part = new Rect(row.left, row.top, row.right, row.bottom);
        if (!part.intersect(0, 0, view.width, view.height)) throw new Refusal("not_found", "that row is outside the screen", "scroll to it");
        Bitmap taken = screen.ui().takeScreenshot(), soft = taken == null ? null : taken.copy(Bitmap.Config.ARGB_8888, false);
        int[] p;
        try { p = soft == null ? null : Picture.find(soft, part, name, screen.context.getResources().getDisplayMetrics().density); }
        finally { if (soft != null) soft.recycle(); if (taken != null) taken.recycle(); }
        if (p == null) throw new Refusal("not_found", "the row with " + Outline.quote(within) + " has no " + Outline.quote(name) + ", neither as a control nor in the picture");
        String over = named(view, p[0], p[1], row);
        if (over != null) throw new Refusal("covered", Outline.quote(name) + " is covered by " + over, "close what lies over it, or scroll");
        allow(name);
        spotted = p;
        note = "found " + Outline.quote(name) + " in the picture of that row";
        return null;
    }

    /** The lines that have these words: the ones called so, else those that contain them; a "Milkshake" does not say "Milk". Of a row and what is in it only the row. */
    private List<Outline.Line> holding(String words) {
        List<Outline.Line> all = Outline.named(view.lines, words), out = new ArrayList<>();
        all.removeIf(l -> l.node.isBehind());
        String want = Outline.clean(words).toLowerCase(Locale.ROOT);
        if (all.isEmpty()) for (Outline.Line l : view.lines) if (!l.node.editable && !l.node.scrollable && Outline.hasWords(l.name.toLowerCase(Locale.ROOT), want) && !l.node.isBehind()) all.add(l);
        for (Outline.Line l : all) {
            boolean inner = false;
            for (Outline.Line o : all) inner |= o != l && l.node.isInside(o.node);
            if (!inner) out.add(l);
        }
        // Other lines may speak of it, such as the one that says what is in the cart.
        if (out.size() > 1 && out.stream().anyMatch(l -> l.name.toLowerCase(Locale.ROOT).startsWith(want))) out.removeIf(l -> !l.name.toLowerCase(Locale.ROOT).startsWith(want));
        if (out.size() > 1 && out.stream().anyMatch(l -> l.node.isActionable())) out.removeIf(l -> !l.node.isActionable());
        return out;
    }

    /** A free spot of the control: inside the screen, below no other window, and on nothing else that can be pressed. */
    private static int[] free(Screen.View v, Node n) {
        List<Node> above = new ArrayList<>();
        for (Screen.Pane p : v.all) {
            if (p.id != n.window) {
                Rect r = p.touch.getBounds();
                if (r.isEmpty()) continue;
                Node cover = new Node();
                cover.left = r.left; cover.top = r.top; cover.right = r.right; cover.bottom = r.bottom;
                above.add(cover);
                continue;
            }
            boolean later = false;
            for (Node o : p.nodes) {
                if (o == n) { later = true; continue; }
                if (!o.visible || !o.isActionable() || n.isInside(o)) continue;
                if (o.isInside(n) || o.isOver(n, later)) above.add(o);
            }
            break;
        }
        int[] p = Outline.touchPoint(n, above);
        return p != null && p[0] >= 0 && p[1] >= 0 && p[0] < v.width && p[1] < v.height ? p : null;
    }

    private int[] point(JSONObject target) throws Exception {
        if (spotted != null) return spotted;
        android.graphics.Point size = screen.size();
        JSONObject frame = target.optJSONObject("expect_frame");
        if (frame != null && (frame.optInt("width") != size.x || frame.optInt("height") != size.y)) throw new Refusal("stale_capture", "the screen was turned since then", "look again");
        // The place was chosen from a screen that the person has touched since.
        if (screen.lastTouch() > shownAt && shownAt > 0) throw new Refusal("stale_capture", "the person has touched the screen since you saw it", "look again and choose the place anew");
        // A place is given as listings and pictures give it, a point in the phone's own pixels.
        double scale = target.optString("by").equals("place") ? Math.max(1.0, Math.max(size.x, size.y) / (double) SPACE) : 1;
        int x = (int) ((target.getInt("x") + (scale > 1 ? .5 : 0)) * scale), y = (int) ((target.getInt("y") + (scale > 1 ? .5 : 0)) * scale);
        if (x < 0 || y < 0 || x >= size.x || y >= size.y) throw new Refusal("out_of_bounds", "that place is outside the screen, which is " + (int) (size.x / scale) + " wide and " + (int) (size.y / scale) + " high");
        return new int[] { x, y };
    }

    private void key(List<String> keys) throws Exception {
        AccessibilityNodeInfo field = pressed;
        pressed = null;
        String k = String.join("+", keys).toLowerCase(Locale.ROOT).replaceAll("[ _-]", "");
        if (!k.matches(HARMLESS)) checkInput();
        // Space, or Return with other keys, presses whatever has the focus. Return alone is judged in enter().
        if (!never.isEmpty() && k.matches("(.*\\+)?space|.+\\+(enter|return)")) throw new Refusal("ruled_out", "that key can press a control that never rules out", "press the control by its name");
        switch (k) {
            case "recents": case "overview": case "appswitch": case "recentapps":
                input.key(KeyEvent.KEYCODE_APP_SWITCH, 0); break;
            case "notifications": panel("notifications"); break;
            case "quicksettings": panel("quick settings"); break;
            // Escape closes things on a computer; on a phone that is what back does.
            case "escape": case "esc": input.key(KeyEvent.KEYCODE_BACK, 0); break;
            case "enter": case "return": enter(field); break;
            default: if (!edit(k, field)) input.combo(keys);
        }
    }

    /** Selecting, copying and pasting in a field, which fields do better when they are asked than by keys. */
    private boolean edit(String combo, AccessibilityNodeInfo field) throws Exception {
        String k = combo.replaceFirst("^(ctrl|control|cmd|command)\\+", "");
        if (k.equals(combo) || !k.matches("[acxv]")) return false;
        AccessibilityNodeInfo f = field != null && Screen.refresh(field) ? field : cursor(null, SystemClock.uptimeMillis() - 700, 900);
        if (f == null) return false;
        pressed = f;
        if (k.equals("a")) {
            Bundle all = new Bundle();
            all.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0);
            all.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, content(f).length());
            return acted = f.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, all);
        }
        return acted = f.performAction(k.equals("c") ? AccessibilityNodeInfo.ACTION_COPY : k.equals("x") ? AccessibilityNodeInfo.ACTION_CUT : AccessibilityNodeInfo.ACTION_PASTE);
    }

    /** Return in a field does what the keyboard's own button says: search, go, next, a new line. */
    private void enter(AccessibilityNodeInfo field) throws Exception {
        if (field != null && Screen.refresh(field) && !field.isFocused() && field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)) { acted = true; focused(field, 400); }
        AccessibilityNodeInfo f = field != null && Screen.refresh(field) ? field : screen.ui().findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        checkInput();
        if (f != null && f.isEditable() && f.getActionList().contains(AccessibilityAction.ACTION_IME_ENTER)) {
            acted = true;
            if (!f.performAction(AccessibilityAction.ACTION_IME_ENTER.getId())) throw new Refusal("unknown_outcome", "the field did not confirm Enter", "check the result before repeating it", true);
            return;
        }
        // Without a text field it would press what has the focus.
        if (!never.isEmpty()) throw new Refusal("ruled_out", "no text field has the cursor, so Return could press a control that never rules out", "press the control by its name");
        input.key(KeyEvent.KEYCODE_ENTER, 0);
    }

    private static void remove(int task) throws ReflectiveOperationException {
        Object tasks = Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null);
        tasks.getClass().getMethod("removeTask", int.class).invoke(tasks, task);
    }

    private void state(String state) throws Exception {
        String front = screen.front();
        switch (state) {
            case "minimize": input.key(KeyEvent.KEYCODE_HOME, 0); return;
            case "close": {
                int id = task(front);
                if (id == 0) throw new Refusal("not_found", "no open app is in front");
                remove(id);
                acted = true;
                return;
            }
            case "focus": case "restore": case "maximize": return;
            default: throw new Refusal("invalid_request", "unknown window state " + state);
        }
    }

    // ── text ────────────────────────────────────────────────────────────────

    /** The text field a step is about: the named one, or the one that has the cursor. */
    private AccessibilityNodeInfo field(JSONObject target) throws Exception {
        if (target != null) {
            if (target.optString("within").isEmpty() && openedBy != null && !openedBy.isEmpty() && openedBy.equalsIgnoreCase(target.optString("name"))) {
                // The step before pressed something of this name, and that opened a page for typing where the field has another name.
                AccessibilityNodeInfo has = focus();
                int fields = 0;
                for (Outline.Line l : view.lines) if (l.node.editable) fields++;
                if (has != null && fields == 1) {
                    note = "into the only field, which has the cursor";
                    return pressed = has;
                }
            }
            Outline.Line line = find(target);
            checkInput();
            if (line != null && !line.node.isActionable()) line = labelled(line);
            AccessibilityNodeInfo info = line == null ? null : (AccessibilityNodeInfo) line.node.handle;
            if (info != null && info.isEditable()) {
                pressed = info;
                if (!info.isFocused()) cursorAt = SystemClock.uptimeMillis();
                // The cursor goes there without a touch, so no keyboard slides in and moves the page.
                if (info.isFocused()) return info;
                if (info.performAction(AccessibilityNodeInfo.ACTION_FOCUS)) {
                    acted = true;
                    if (focused(info, 300)) return info;
                }
                press(line, target, 1, false);
                focused(info, 1500);
                return info;
            }
            AccessibilityNodeInfo old = focus();
            long at = SystemClock.uptimeMillis();
            press(line, target, 1, false);
            // A search box is often a picture of a field that opens the real one.
            return cursor(old, at, 2500);
        }
        AccessibilityNodeInfo chosen = pressed;
        if (chosen != null && chosen.getExtras().containsKey("AccessibilityNodeInfo.chromeRole") && Screen.refresh(chosen)) return chosen;
        // A search page takes a moment to put the cursor into its field, and what was pressed may have
        // been a picture of one.
        AccessibilityNodeInfo has = cursor(null, SystemClock.uptimeMillis() - 700, 2000);
        if (has != null) return has;
        Outline.Line only = null;
        for (Outline.Line l : look().lines) if (l.node.editable && l.node.enabled) {
            if (only != null) return null;
            only = l;
        }
        if (only == null) return null;
        note = "into " + only.label() + ", the only field";
        long at = SystemClock.uptimeMillis();
        press(only, null, 1, false);
        AccessibilityNodeInfo f = cursor(null, at, 1500);
        return f == null ? (AccessibilityNodeInfo) only.node.handle : f;
    }

    /** The field with the cursor. Asked for it, some apps name nothing and still say so of the field itself. */
    private AccessibilityNodeInfo focus() {
        AccessibilityNodeInfo f = screen.ui().findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (f != null && f.isEditable()) return f;
        for (Screen.Pane p : look().panes) for (Node n : p.nodes) if (n.editable && n.focused) return (AccessibilityNodeInfo) n.handle;
        return null;
    }

    /** The field that gets the cursor after a touch at `at`. For a moment the field before still has it. */
    private AccessibilityNodeInfo cursor(AccessibilityNodeInfo old, long at, long ms) throws InterruptedException {
        for (long until = at + ms; SystemClock.uptimeMillis() < until; ) {
            AccessibilityNodeInfo f = focus();
            if (f != null && (!f.equals(old) || SystemClock.uptimeMillis() > at + 700)) {
                if (!f.equals(old)) cursorAt = SystemClock.uptimeMillis();
                return pressed = f;
            }
            screen.awaitEvent(SystemClock.uptimeMillis(), SystemClock.uptimeMillis() + 60);
        }
        return null;
    }

    private static boolean focused(AccessibilityNodeInfo i, long ms) {
        for (long until = SystemClock.uptimeMillis() + ms; ; SystemClock.sleep(15)) {
            if (Screen.refresh(i) && i.isFocused()) return true;
            if (SystemClock.uptimeMillis() > until) return false;
        }
    }

    /** Whether what has the focus fills much of the screen and holds nothing that can be pressed. */
    private boolean surface() {
        AccessibilityNodeInfo f = screen.ui().findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (f == null) return false;
        Node focus = null;
        for (Screen.Pane p : current().panes) for (Node n : p.nodes) if (n.handle.equals(f)) focus = n;
        if (focus == null || size(focus) < (long) view.width * view.height / 5) return false;
        for (Screen.Pane p : view.panes) for (Node n : p.nodes) if (n != focus && n.visible && n.isActionable() && n.isInside(focus)) return false;
        return true;
    }

    private static String content(AccessibilityNodeInfo f) { return f.isShowingHintText() || f.getText() == null ? "" : f.getText().toString(); }

    private String type(JSONObject target, String text, boolean replace) throws Exception {
        checkInput();
        AccessibilityNodeInfo f = field(target);
        checkInput();
        if (f == null) {
            if (target != null && !input.sent()) throw new Refusal("not_found", "that is not a text field");
            KeyEvent[] events = Input.forText(text);
            // On a page with buttons a space or a Return presses the one that has the focus, so keys go
            // only to something that is one large surface, such as a terminal or a game.
            if (events == null || !surface()) throw new Refusal("focus_not_verified", "no text field has the cursor", "name the field with on", input.sent());
            if (target != null) throw new Refusal("focus_not_verified", "pressing it did not put the cursor in a text field", "look at what it opened", true);
            input.send(events);
            return "as keys, because no text field has the cursor";
        }
        String old = content(f);
        int from = f.getTextSelectionStart(), to = f.getTextSelectionEnd();
        if (from < 0 || to < 0 || from > old.length() || to > old.length()) from = to = old.length();
        if (from > to) { int s = from; from = to; to = s; }
        String want = replace ? text : old.substring(0, from) + text + old.substring(to);
        // A field that opens no keyboard, as in a calculator, has keys of its own and wants keys:
        // it turns * into × and starts to reckon.
        if (!replace && text.length() <= 40 && text.matches("[\\d+*/×÷().,=%^ -]+") && !f.isPassword() && !f.getExtras().containsKey("AccessibilityNodeInfo.chromeRole") && !current().keyboard) {
            KeyEvent[] events = Input.forText(text);
            if (events != null) {
                input.send(events);
                String now = became(f, old, want, 500);
                if (now.equals(old)) throw new Refusal("unknown_outcome", "the field did not show the text", "look before you type again", true);
                // It may write the signs in its own way, but not other figures.
                if (!text.contains("=") && !now.replaceAll("\\D", "").equals(want.replaceAll("\\D", ""))) throw new Refusal("unknown_outcome", "the field now reads " + Outline.quote(Outline.clean(now)), "that is not what was typed; set the field anew", true);
                return said(f, now, want);
            }
        }
        // A password field shows dots for what it holds, so the text can only be added by pasting.
        boolean whole = replace || !f.isPassword() || old.isEmpty();
        if (whole && f.getActionList().contains(AccessibilityAction.ACTION_SET_TEXT)) {
            Bundle b = new Bundle();
            b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, want);
            acted = true;
            boolean took = f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
            String now = became(f, old, want, 700);
            if (took && !now.equals(old) || want.equals(old)) {
                if (!replace && to < old.length()) {
                    Bundle at2 = new Bundle();
                    at2.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, from + text.length());
                    at2.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, from + text.length());
                    f.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, at2);
                }
                return said(f, now, want);
            }
            if (took && f.isPassword()) return "";
            if (took) throw new Refusal("unknown_outcome", "the field did not show the text", "look before you type again", true);
        }
        if (f.isPassword()) throw new Refusal("not_delivered", "the password field cannot take text without the clipboard");
        if (replace) {
            if (!Screen.refresh(f)) throw new Refusal("stale_token", "the field disappeared");
            old = content(f);
            if (old.equals(want)) return "";
            Bundle all = new Bundle();
            all.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0);
            all.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, old.length());
            if (!old.isEmpty()) {
                checkInput();
                if (!f.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, all)) throw new Refusal("not_delivered", "the field did not select its text");
                acted = true;
            }
        }
        return paste(f, old, want, text);
    }

    private static String said(AccessibilityNodeInfo f, String now, String want) {
        return f.isPassword() || now.equals(want) ? "" : "the field now reads " + Outline.quote(Outline.clean(now));
    }

    /** What the field holds once it has changed, or what it held after `ms`. */
    private static String became(AccessibilityNodeInfo f, String old, String want, long ms) {
        String now = old;
        for (long until = SystemClock.uptimeMillis() + ms; SystemClock.uptimeMillis() < until; SystemClock.sleep(15)) {
            if (!Screen.refresh(f)) break;
            now = content(f);
            if (now.equals(want) || (!now.equals(old) && SystemClock.uptimeMillis() > until - ms / 2)) break;
        }
        return now;
    }

    /** Puts the text in through the clipboard and gives the owner's clipboard back. */
    private String paste(AccessibilityNodeInfo f, String old, String want, String text) throws Exception {
        ClipboardManager board = screen.context.getSystemService(ClipboardManager.class);
        ClipData before = board.getPrimaryClip();
        String label = "droidhand-" + java.util.UUID.randomUUID();
        ClipData ours = ClipData.newPlainText(label, text);
        PersistableBundle quiet = new PersistableBundle();
        // No preview bubble on the screen, and clipboard histories leave it alone.
        quiet.putBoolean("com.android.systemui.SUPPRESS_CLIPBOARD_OVERLAY", true);
        quiet.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
        ours.getDescription().setExtras(quiet);
        checkInput();
        acted = true;
        board.setPrimaryClip(ours);
        String now;
        try {
            if (!f.performAction(AccessibilityNodeInfo.ACTION_PASTE)) {
                checkInput();
                if (!Screen.refresh(f) || !f.isFocused()) throw new Refusal("focus_not_verified", "the field lost the cursor");
                input.key(KeyEvent.KEYCODE_PASTE, 0);
            }
            now = became(f, old, want, 1200);
        } finally {
            ClipDescription there = board.getPrimaryClipDescription();
            if (there != null && label.contentEquals(String.valueOf(there.getLabel()))) {
                if (before == null) board.clearPrimaryClip(); else board.setPrimaryClip(before);
            }
        }
        if (now.equals(old) && !old.equals(want)) throw new Refusal("unknown_outcome", "the field did not show the text", "look before you type again", true);
        return said(f, now, want);
    }

    /**
     * Some sliders say yes and stay where they are. They follow a finger, and how far they go for a
     * finger's breadth shows after the first try.
     */
    private String slide(Outline.Line line, float want) throws Exception {
        Node n = line.node;
        AccessibilityNodeInfo info = (AccessibilityNodeInfo) n.handle;
        boolean upright = n.height() > n.width() * 1.5;
        double length = upright ? n.height() : n.width(), all = n.rangeMax - n.rangeMin, gain = 1;
        for (int i = 0; i < 5; i++) {
            if (!Screen.refresh(info) || info.getRangeInfo() == null || all <= 0) break;
            double at = info.getRangeInfo().getCurrent(), off = (want - at) / all;
            if (Math.abs(off) <= .02) return "it is at " + Outline.number((float) at) + " now";
            double way = Math.max(-length * .9, Math.min(length * .9, off * length * gain));
            // The finger begins where it has room to go.
            double from = way > 0 ? length * .05 : length * .95;
            int x = (n.left + n.right) / 2, y = (n.top + n.bottom) / 2;
            checkInput();
            if (upright) input.drag(x, (int) (n.bottom - from), x, (int) (n.bottom - from - way), 250, false);
            else input.drag((int) (n.left + from), y, (int) (n.left + from + way), y, 250, false);
            SystemClock.sleep(200);
            if (!Screen.refresh(info) || info.getRangeInfo() == null) break;
            double went = (info.getRangeInfo().getCurrent() - at) / all;
            if (Math.abs(went) > .01) gain = Math.max(.2, Math.min(5, Math.abs(way / length / went)));
        }
        float now = Screen.refresh(info) && info.getRangeInfo() != null ? info.getRangeInfo().getCurrent() : Float.NaN;
        return Float.isNaN(now) ? "dragged; it does not say where it is now" : "it is at " + Outline.number(now) + " now";
    }

    /** A row's state can be that of the switch in it. */
    private static boolean isOn(Outline.Line l) { return l.states.matches("(looks )?on(,.*)?"); }

    /** The field that a piece of text beside or above it is the label of. */
    private Outline.Line labelled(Outline.Line label) {
        Outline.Line named = Outline.nearly(view.lines, label.name), near = null;
        if (named != null) return named;
        double best = view.height / 8.0;
        for (Outline.Line l : view.lines) if (l != label && l.node.isActionable() && l.node.isInside(label.node)) return l;
        for (Outline.Line l : view.lines) {
            Node n = l.node;
            if (!n.editable && !n.checkable && !n.isSlider() && !n.expandable) continue;
            // Beside it, or below it: the gap between the two boxes.
            double dx = Math.max(0, Math.max(n.left - label.node.right, label.node.left - n.right)), dy = Math.max(0, Math.max(n.top - label.node.bottom, label.node.top - n.bottom));
            if (dx + dy < best) { best = dx + dy; near = l; }
        }
        return near == null ? label : near;
    }

    private static boolean isClipboard(JSONObject target) { return target != null && target.optString("name").equalsIgnoreCase("clipboard"); }

    private String set(JSONObject target, String value) throws Exception {
        if (isClipboard(target)) {
            checkInput();
            ClipboardManager board = screen.context.getSystemService(ClipboardManager.class);
            if (value.isEmpty()) board.clearPrimaryClip(); else board.setPrimaryClip(ClipData.newPlainText("text", value));
            rested = acted = true;
            return "";
        }
        Outline.Line line;
        setting = true;
        try { line = find(target); } finally { setting = false; }
        checkInput();
        if (line == null) throw new Refusal("invalid_request", "set needs a control, not a place");
        if (!line.node.isActionable()) line = labelled(line);
        allow(line.name.isEmpty() ? line.node.id : line.name);
        Node n = line.node;
        AccessibilityNodeInfo info = (AccessibilityNodeInfo) n.handle;
        String v = value.trim().toLowerCase(Locale.ROOT);
        if (n.editable) {
            // Most fields take a text without having the cursor, and then no keyboard comes up.
            pressed = info;
            String had = content(info);
            Bundle b = new Bundle();
            b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
            acted = true;
            if (n.enabled && !n.password && info.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)) {
                String now = became(info, had, value, 300);
                if (now.equals(value) || !now.equals(had)) return said(info, now, value);
                throw new Refusal("unknown_outcome", "the field did not show the text", "look before you type again", true);
            }
            return type(target, value, true);
        }
        if (line.role.matches("Switch|CheckBox|RadioButton") || n.checkable) {
            boolean on = v.matches("on|true|yes|1|checked"), off = v.matches("off|false|no|0|unchecked");
            if (!on && !off) {
                // The hour and minute of a clock look like switches and turn into fields.
                AccessibilityNodeInfo old = screen.ui().findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
                long at = SystemClock.uptimeMillis();
                press(line, target, 1, false);
                if (cursor(old, at, 1200) != null) return type(null, value, true);
                throw new Refusal("invalid_request", line.label() + " is a switch: set it to on or off", null, true);
            }
            if (n.checkable && n.checked < 0) {
                screen.ticks(view);
                for (Outline.Line l : view.lines) if (l.node == n) line = l;
            }
            if (n.checkable && n.checked < 0) {
                press(line, target, 1, false);
                return "pressed once; the page does not say whether it is on now, so check it in a picture";
            }
            boolean is = isOn(line);
            if (is == on) return "it was " + v + " already";
            long at = SystemClock.uptimeMillis();
            ComponentName page = screen.top();
            press(line, target, 1, false);
            rest(at, page);
            rested = true;
            for (long until = SystemClock.uptimeMillis() + 1500; ; ) {
                boolean there = false, same = false;
                look();
                if (n.lookedAt) screen.ticks(view);
                for (Outline.Line l : view.lines) if (l.node.source == n.source && l.node.window == n.window) { there = true; same = l.number == line.number; if (isOn(l) == on) return ""; }
                // It opened something, for example a question whether to go on.
                if (!there) return "pressed; the screen changed, so check it";
                if (SystemClock.uptimeMillis() > until && !same) return "pressed; the row says something else now, so check it";
                if (SystemClock.uptimeMillis() > until) throw new Refusal("unknown_outcome", line.label() + " was pressed and still is " + (is ? "on" : "off"), "look before you press it again", true);
                SystemClock.sleep(60);
            }
        }
        if (n.isSlider() && v.endsWith("%") && !(n.hasRange && info.getActionList().contains(AccessibilityAction.ACTION_SET_PROGRESS))) {
            // A slider that does not take a value is touched at the place for it.
            try {
                double part = Math.max(0, Math.min(1, Double.parseDouble(v.substring(0, v.length() - 1).trim()) / 100));
                if (!screen.inPlace(n)) throw new Refusal("moving", line.label() + " does not hold still", "try again");
                checkInput();
                input.tap((int) (n.left + 1 + (n.width() - 2) * part), (n.top + n.bottom) / 2, 1, 20);
                return "touched at " + v + " of its length";
            } catch (NumberFormatException e) { throw new Refusal("invalid_request", line.label() + " needs a percentage"); }
        }
        if (n.isSlider() && !n.hasRange) throw new Refusal("invalid_request", line.label() + " does not tell its range", "set it to a percentage");
        if (n.hasRange && info.getActionList().contains(AccessibilityAction.ACTION_SET_PROGRESS)) {
            float to;
            try {
                to = v.endsWith("%") ? n.rangeMin + (n.rangeMax - n.rangeMin) * Float.parseFloat(v.substring(0, v.length() - 1).trim()) / 100 : Float.parseFloat(v);
            } catch (NumberFormatException e) { throw new Refusal("invalid_request", line.label() + " needs a number or a percentage"); }
            Bundle b = new Bundle();
            b.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, to);
            acted = true;
            boolean took = info.performAction(AccessibilityAction.ACTION_SET_PROGRESS.getId(), b);
            float want = Math.max(n.rangeMin, Math.min(n.rangeMax, to)), near = (n.rangeMax - n.rangeMin) / 50;
            for (long until = SystemClock.uptimeMillis() + 500; took && SystemClock.uptimeMillis() < until; SystemClock.sleep(40)) {
                if (Screen.refresh(info) && info.getRangeInfo() != null && Math.abs(info.getRangeInfo().getCurrent() - want) <= near) return "";
            }
            return slide(line, want);
        }
        // A list box: open it, then press the option.
        long at = SystemClock.uptimeMillis();
        press(line, target, 1, false);
        screen.settle(at, 500, 120, 1500);
        List<Outline.Line> options = Outline.named(look().lines, value);
        if (options.size() != 1) throw new Refusal(options.isEmpty() ? "not_found" : "ambiguous_target", line.label() + " was opened, but " + (options.isEmpty() ? "no option is" : "several options are") + " named " + Outline.quote(value), "look at what is open", true);
        press(options.get(0), null, 1, false);
        return "";
    }

    // ── lists and waiting ───────────────────────────────────────────────────

    /** The list a scroll without a name means: the largest one on the front window. */
    private static Node mainList(Screen.View v) { return mainList(v, true, true); }

    /** Whether a list on the front window has more than it shows, below or to the side. The other pages of a pager are not this page. */
    private static boolean goesOn(Screen.View v) {
        Node list = mainList(v);
        if (list != null && (list.moreAfter || list.moreBefore)) return true;
        Node aside = mainList(v, true, true, true);
        return aside != null && !aside.isPager() && (aside.moreAfter || aside.moreBefore);
    }

    /** The one that can still go `down` or `up`, if there is one. */
    private static Node mainList(Screen.View v, boolean down, boolean up) { return mainList(v, down, up, false); }

    /** `aside`: also what turns to the side. */
    private static Node mainList(Screen.View v, boolean down, boolean up, boolean aside) {
        Node best = null;
        for (Screen.Pane p : v.panes) {
            for (Node n : p.nodes) {
                if (!n.scrollable || !n.visible || n.editable || n.height() < v.height / 8 || !aside && (n.isPager() || n.isSideways())) continue;
                // Of two lists of a similar size the inner one moves its rows; the outer one turns pages.
                // A list that lies whole in a page that scrolls calls itself a list too, and cannot go anywhere.
                boolean goes = down && n.moreAfter || up && n.moreBefore, went = best != null && (down && best.moreAfter || up && best.moreBefore);
                if (best == null || goes && !went || goes == went && (size(n) > size(best) * 1.05 || n.isInside(best) && size(n) > size(best) * .6)) best = n;
            }
            if (best != null) return best;
        }
        return best;
    }

    private static long size(Node n) { return (long) n.width() * n.height(); }

    private String scroll(JSONObject target, JSONObject kind) throws Exception {
        String text = kind.optString("until");
        if (!text.isEmpty()) {
            if (Outline.shows(look().lines, text, false)) return Outline.quote(text) + " is on the screen";
            Outline.Line in = target == null ? null : find(target);
            Node row = in == null ? null : in.node;
            while (row != null && !row.scrollable) row = row.parent;
            giveUpAt = SystemClock.uptimeMillis() + SEEK_MS;
            if (row != null && row.isSideways()) beside(text, row, true); else seek(text, true);
            if (!Outline.shows(view.lines, text, false)) throw new Refusal("not_found", cutShort ? "the search did not come to " + Outline.quote(text) + ", and the list goes on" : "the list ended without " + Outline.quote(text));
            return "found " + Outline.quote(text);
        }
        double dx = kind.optDouble("delta_x", 0), dy = kind.optDouble("delta_y", 0);
        String way = kind.optString("direction");
        if (!way.isEmpty()) {
            // In screens; the deltas are the notches of a mouse wheel, where down is negative.
            double far = Math.min(20, Math.max(.05, kind.optDouble("amount", .8))) / .12;
            dx = way.equals("right") ? far : way.equals("left") ? -far : 0;
            dy = way.equals("up") ? far : way.equals("down") ? -far : 0;
        }
        if (dx == 0 && dy == 0) throw new Refusal("invalid_request", "a scroll needs a direction (down, up, left, right), or until with a text");
        Node n;
        if (target != null) {
            Outline.Line line = find(target);
            int[] p = line == null ? point(target) : null;
            n = line == null ? null : line.node;
            if (p != null) for (Screen.Pane pane : current().panes) for (Node o : pane.nodes) if (o.scrollable && o.contains(p[0], p[1])) n = o;
            for (Node up = n; up != null; up = up.parent) if (up.scrollable) { n = up; break; }
        } else n = mainList(current(), dy < 0 || dx > 0, dy > 0 || dx < 0, dx != 0);
        int left = 0, top = 0, right = view.width, bottom = view.height;
        if (n != null) { left = Math.max(0, n.left); top = Math.max(0, n.top); right = Math.min(right, n.right); bottom = Math.min(bottom, n.bottom); }
        boolean ends = n != null && (n.moreAfter || n.moreBefore);
        boolean forward = dy < 0 || dx > 0;
        if (ends && forward && !n.moreAfter) return "nothing moved: the list was at its end already";
        if (ends && !forward && !n.moreBefore) return "nothing moved: the list was at its beginning already";
        if (view.keyboard) for (Screen.Pane p : view.all) if (p.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) bottom = Math.min(bottom, p.touch.getBounds().top);
        double amount = Math.max(Math.abs(dx), Math.abs(dy)) * .12;
        for (boolean first = true; amount > .01; first = false) {
            double part = Math.min(amount, .7);
            if (!first && n == null) rest(SystemClock.uptimeMillis(), screen.top());
            if (n != null && dx == 0 && n.height() == bottom - top) {
                if (!turn(n, dy < 0, part)) break;
                for (Screen.Pane p : view.panes) for (Node o : p.nodes) if (o.source == n.source && o.window == n.window) n = o;
                if (forward ? !n.moreAfter && ends : !n.moreBefore && ends) break;
            } else swipe(left, top, right, bottom, dx, dy, part, n != null && n.web);
            amount -= part;
        }
        return "";
    }

    private void swipe(int left, int top, int right, int bottom, double dx, double dy, double part, boolean web) throws Refusal {
        checkInput();
        // Away from the edges, where a swipe means back, home or the notifications.
        left = Math.max(left, view.width / 12); right = Math.min(right, view.width - view.width / 12);
        top = Math.max(top, view.height / 11); bottom = Math.min(bottom, view.height - view.height / 16);
        int cx = (left + right) / 2, cy = (top + bottom) / 2;
        int h = (int) ((bottom - top) * part / 2), w = (int) ((right - left) * part / 2);
        if (dy != 0) input.drag(cx, dy < 0 ? cy + h : cy - h, cx, dy < 0 ? cy - h : cy + h, web ? 220 : 160, web);
        else input.drag(dx > 0 ? cx + w : cx - w, cy, dx > 0 ? cx - w : cx + w, cy, web ? 220 : 160, web);
    }

    /** Scrolls the main list until it shows a control with this name: to its end, then from its beginning. */
    private Outline.Line seek(String name) throws Exception { return seek(name, false); }

    private Outline.Line seek(String name, boolean textOnly) throws Exception {
        cutShort = false;
        Outline.Line far = far(name);
        if (far != null) return far;
        // The page was searched to its end already.
        Node page = mainList(view);
        if (page != null && page.web) return null;
        passed.clear();
        for (boolean down = true; ; down = false) {
            while (!(cutShort = SystemClock.uptimeMillis() >= giveUpAt)) {
                Node list = mainList(view, down, !down);
                if (list == null || !(down ? list.moreAfter : list.moreBefore)) break;
                checkInput();
                boolean went = turn(list, down, list.web ? .8 : .95);
                if (here(name)) {
                    // A list can move on a little after the finger is gone, and what was at its edge goes with it.
                    screen.settle(SystemClock.uptimeMillis(), 40, 60, 600);
                    look();
                    if (!here(name) && (list = mainList(view, !down, down)) != null) turn(list, !down, .3);
                }
                if (textOnly) {
                    if (Outline.shows(view.lines, name, false)) return null;
                    if (!went) break;
                    continue;
                }
                List<Outline.Line> found = Outline.named(view.lines, name);
                if (found.size() > 1) throw new Refusal("ambiguous_target", "several controls are named " + Outline.quote(name));
                if (!found.isEmpty()) return found.get(0);
                if (Outline.mentions(view.lines, name)) return null;
                for (Outline.Line l : view.lines) if (l.node.isActionable() && passed.size() < 5 && Outline.akin(name, l.name)) passed.add(l.name);
                if (!went) break;
            }
            if (!down || cutShort) return null;
        }
    }

    /** Looks through what goes on to the side: `only`, or every such row on the screen. To its end, then from its beginning. */
    private Outline.Line beside(String name, Node only, boolean textOnly) throws Exception {
        List<Node> rows = new ArrayList<>();
        if (only != null) rows.add(only);
        else for (Screen.Pane p : view.panes) for (Node n : p.nodes) if (n.scrollable && n.visible && !n.web && !n.editable && n.height() < view.height / 3 && (n.moreAfter || n.moreBefore) && n.isSideways()) rows.add(n);
        for (Node row : rows) for (boolean on : new boolean[] { true, false }) {
            for (int i = 0; ; i++) {
                Node now = null;
                for (Screen.Pane p : view.panes) for (Node n : p.nodes) if (n.source == row.source && n.window == row.window) now = n;
                if (now == null || !(on ? now.moreAfter : now.moreBefore)) break;
                // Some rows go round and round.
                if (i == 12 || SystemClock.uptimeMillis() >= giveUpAt) { cutShort = true; break; }
                String before = signature(view);
                swipe(now.left, now.top, now.right, now.bottom, on ? 1 : -1, 0, .7, false);
                screen.settle(SystemClock.uptimeMillis(), 40, 60, 600);
                look();
                if (textOnly && Outline.shows(view.lines, name, false)) return null;
                List<Outline.Line> found = textOnly ? List.of() : Outline.named(view.lines, name);
                if (found.size() > 1) throw new Refusal("ambiguous_target", "several controls are named " + Outline.quote(name));
                if (!found.isEmpty()) return found.get(0);
                if (signature(view).equals(before)) break;
            }
        }
        return null;
    }

    /** How long one search goes on, down and to the sides together. A request has 30 s when nothing else is said. */
    private static final long SEEK_MS = 20_000;
    private long giveUpAt;
    /** Whether the last search was given up before the list ended. */
    private boolean cutShort;

    private boolean here(String name) { return !Outline.named(view.lines, name).isEmpty() || Outline.mentions(view.lines, name); }

    /** A web page tells what it holds outside the screen, and moves there by itself. */
    private Outline.Line far(String name) throws Exception {
        boolean web = false;
        for (Outline.Line l : view.lines) web |= l.node.web;
        if (!web) return null;
        String want = Outline.clean(name).toLowerCase(Locale.ROOT);
        Node exact = null, part = null;
        for (Screen.Pane p : screen.read(true).panes) for (Node n : p.nodes) {
            if (n.visible || !n.web || n.bottom <= n.top && n.right <= n.left) continue;
            String has = Outline.clean(n.text + " " + n.description).toLowerCase(Locale.ROOT);
            if (exact == null && has.equals(want)) exact = n;
            if (part == null && has.contains(want) && n.children.isEmpty()) part = n;
        }
        Node to = exact == null ? part : exact;
        if (to == null) return null;
        long at = SystemClock.uptimeMillis();
        checkInput();
        if (!((AccessibilityNodeInfo) to.handle).performAction(AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId())) return null;
        acted = true;
        rest(at, screen.top());
        List<Outline.Line> found = Outline.named(look().lines, name);
        if (found.size() > 1) throw new Refusal("ambiguous_target", "several controls are named " + Outline.quote(name));
        return found.isEmpty() ? null : found.get(0);
    }

    /** Moves a list on by a part of its height and reads it. False when it did not move. */
    private boolean turn(Node list, boolean down, double part) throws Exception {
        boolean went = turned(list, down, part);
        Node now = mainList(view);
        if (now == null || !(down ? now.moreAfter : now.moreBefore)) springsBack = SystemClock.uptimeMillis() + SPRING_MS;
        return went;
    }

    /**
     * A list that is pulled past its end stretches and springs back. A touch during that only stops the spring: the app never
     * hears of a press. Nothing tells of the stretch, so a press after reaching an end waits until it is over.
     */
    private static final long SPRING_MS = 500;
    private long springsBack;

    private boolean turned(Node list, boolean down, double part) throws Exception {
        String before = signature(view);
        swipe(list.left, list.top, list.right, list.bottom, 0, down ? -1 : 1, part, list.web);
        // It stops where the finger stops; only the new rows have to be filled in.
        long done = SystemClock.uptimeMillis();
        // A web page tells where it is a little later than it goes there.
        if (list.web) screen.settle(done, 400, 80, 900); else screen.settle(done, 40, 30, 200);
        if (!signature(look()).equals(before)) return true;
        // On a slow phone the list follows the finger later. To go back then would undo it.
        for (long until = done + 1200; SystemClock.uptimeMillis() < until; ) {
            screen.awaitEvent(SystemClock.uptimeMillis(), until);
            if (!signature(look()).equals(before)) return true;
        }
        // Asked to go on, it would go on from where it last said it was.
        if (list.web) return false;
        // Something under the finger kept the swipe for itself. The list can also be asked.
        long at = SystemClock.uptimeMillis();
        checkInput();
        if (!((AccessibilityNodeInfo) list.handle).performAction(down ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) return false;
        acted = true;
        screen.settle(at, 200, 120, 1200);
        return !signature(look()).equals(before);
    }

    private static boolean contains(Screen.View v, String text) {
        String want = Outline.clean(text).toLowerCase(Locale.ROOT);
        for (Outline.Line l : v.lines) if ((l.name + "\n" + l.value + "\n" + l.states).toLowerCase(Locale.ROOT).contains(want)) return true;
        // A line is cut where it gets long.
        for (Screen.Pane p : v.panes) for (Node n : p.nodes) if (n.visible && n.text.length() > 1000 && Outline.clean(n.text).toLowerCase(Locale.ROOT).contains(want)) return true;
        return false;
    }

    private JSONObject await(JSONObject op) throws Exception {
        JSONObject condition = op.optJSONObject("condition");
        String kind = condition == null ? "stable" : condition.optString("kind", "stable");
        long at = SystemClock.uptimeMillis(), until = at + op.optLong("timeout_ms", 10_000);
        if (kind.equals("stable")) {
            screen.settle(at, 160, 90, Math.min(until - at, 3000));
            return new JSONObject().put("satisfied", true);
        }
        if (kind.equals("pause")) {
            // Every step has waited already. A short pause is meant for the screen, a long one for the clock.
            if (until - at > 3000) SystemClock.sleep(Math.min(60_000, until - at));
            else screen.settle(at, 60, QUIET_MS, until - at);
            return new JSONObject().put("satisfied", true);
        }
        List<String> texts = condition.has("any") ? strings(condition.getJSONArray("any")) : List.of(condition.getString("text"));
        boolean gone = kind.equals("text_gone"), fresh = condition.optBoolean("new"), full = op.optBoolean("full");
        if (fresh && (gone || earlier == null)) throw new Refusal("invalid_request", "new requires text_present after an action in this batch");
        if (texts.isEmpty()) throw new Refusal("invalid_request", "a wait needs text");
        for (String text : texts) if (Outline.clean(text).isEmpty()) throw new Refusal("invalid_request", "a wait needs text");
        // A screen that rests will hardly show it any more. Who is ready to wait long gets a longer rest.
        long rests = Math.max(2500, (until - at) / 4), since = at;
        String last = null;
        while (true) {
            guard.check(SystemClock.elapsedRealtime(), screen.lastTouch());
            long seen = screen.lastEvent();
            Screen.View v = look();
            for (String text : texts) if (Outline.shows(v.lines, text, fresh) != gone && (!fresh || !Outline.shows(earlier, text, true))) {
                return new JSONObject().put("satisfied", true).put("waited_ms", SystemClock.uptimeMillis() - at).put("matched", text).put("detail", texts.size() > 1 ? Outline.quote(text) + (gone ? " is gone" : " is there") : "");
            }
            long now = SystemClock.uptimeMillis();
            String is = signature(v);
            if (!is.equals(last) || loading(v, false)) { last = is; since = now; }
            if (now >= until || !full && now - since >= rests) return new JSONObject().put("satisfied", false).put("waited_ms", now - at).put("rested", now < until);
            // Every app forgets to report some change now and then, so look twice a second anyway.
            screen.awaitEvent(seen, Math.min(until, now + 500));
            SystemClock.sleep(30);
        }
    }

    /** What the screen said before the last step that did something. */
    private List<Outline.Line> earlier;
}
