package dev.droidhand;

import android.app.UiAutomation;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Fingers and keys. Everything goes through the screen connection, as if the panel had sent it. */
final class Input {
    private static final Map<String, Integer> KEYS = new HashMap<>();
    static {
        String[] same = { "enter", "tab", "escape", "home", "back", "menu", "search", "space", "insert" };
        for (String k : same) KEYS.put(k, KeyEvent.keyCodeFromString("KEYCODE_" + k.toUpperCase(Locale.ROOT)));
        Object[][] other = { { "return", KeyEvent.KEYCODE_ENTER }, { "esc", KeyEvent.KEYCODE_ESCAPE }, { "delete", KeyEvent.KEYCODE_DEL },
            { "backspace", KeyEvent.KEYCODE_DEL }, { "forwarddelete", KeyEvent.KEYCODE_FORWARD_DEL }, { "del", KeyEvent.KEYCODE_FORWARD_DEL },
            { "up", KeyEvent.KEYCODE_DPAD_UP }, { "down", KeyEvent.KEYCODE_DPAD_DOWN }, { "left", KeyEvent.KEYCODE_DPAD_LEFT },
            { "right", KeyEvent.KEYCODE_DPAD_RIGHT }, { "pageup", KeyEvent.KEYCODE_PAGE_UP }, { "pagedown", KeyEvent.KEYCODE_PAGE_DOWN },
            { "end", KeyEvent.KEYCODE_MOVE_END }, { "linestart", KeyEvent.KEYCODE_MOVE_HOME }, { "plus", KeyEvent.KEYCODE_PLUS },
            { "volumeup", KeyEvent.KEYCODE_VOLUME_UP }, { "volumedown", KeyEvent.KEYCODE_VOLUME_DOWN }, { "mute", KeyEvent.KEYCODE_VOLUME_MUTE },
            { "playpause", KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE }, { "wake", KeyEvent.KEYCODE_WAKEUP }, { "sleep", KeyEvent.KEYCODE_SLEEP } };
        for (Object[] k : other) KEYS.put((String) k[0], (Integer) k[1]);
        for (int f = 1; f <= 12; f++) KEYS.put("f" + f, KeyEvent.KEYCODE_F1 + f - 1);
    }

    private final UiAutomation ui;
    private boolean sent;
    private long began;
    /** How long two pictures of the screen take, in ms. */
    private final long twoFrames;

    Input(UiAutomation ui, float framesPerSecond) { this.ui = ui; twoFrames = Math.min(200, (long) (2000 / Math.max(1, framesPerSecond)) + 1); }

    private static java.lang.reflect.Method inject;

    /** Without waiting for the animations that are running, which the public method does. */
    private boolean give(android.view.InputEvent e, boolean wait) {
        try {
            if (inject == null) inject = UiAutomation.class.getMethod("injectInputEvent", android.view.InputEvent.class, boolean.class, boolean.class);
            return (Boolean) inject.invoke(ui, e, wait, false);
        } catch (java.lang.reflect.InvocationTargetException failed) {
            // The call reached Android; issuing the same event again is unsafe.
            throw new IllegalStateException(failed.getCause());
        } catch (NoSuchMethodException | IllegalAccessException older) {
            return ui.injectInputEvent(e, wait);
        }
    }

    /** Whether anything has gone to the phone, for the receipt of a step that failed. */
    boolean sent() { return sent; }

    /** When the last touch or key began. */
    long began() { return began; }

    private void motion(long down, long at, int action, float x, float y) throws Refusal {
        MotionEvent.PointerProperties[] who = { new MotionEvent.PointerProperties() };
        who[0].id = 0;
        who[0].toolType = MotionEvent.TOOL_TYPE_FINGER;
        MotionEvent.PointerCoords[] where = { new MotionEvent.PointerCoords() };
        where[0].x = x;
        where[0].y = y;
        where[0].pressure = 1;
        where[0].size = 1;
        MotionEvent e = MotionEvent.obtain(down, at, action, 1, who, where, 0, 0, 1, 1, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
        // Only the lift waits for the app, so that a slow app does not stretch the touch.
        if (action == MotionEvent.ACTION_DOWN) began = SystemClock.uptimeMillis();
        boolean ok = give(e, action == MotionEvent.ACTION_UP);
        e.recycle();
        if (!ok) throw new Refusal("not_delivered", "Android did not take the touch", "the screen may be off, or the app refuses touches from tools", sent);
        sent = true;
    }

    void tap(int x, int y, int times, long hold) throws Refusal {
        for (int i = 0; i < times; i++) {
            if (i > 0) SystemClock.sleep(70);
            long down = SystemClock.uptimeMillis();
            motion(down, down, MotionEvent.ACTION_DOWN, x, y);
            SystemClock.sleep(hold);
            motion(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y);
        }
    }

    void press(int x, int y) throws Refusal { tap(x, y, 1, ViewConfiguration.getLongPressTimeout() + 150); }

    /** Farther than a finger may tremble without dragging, in pixels, on any screen. */
    private static final int HOLD = 42;

    /** Drags and rests before lifting, so that the list stops where the finger does. */
    void drag(int x1, int y1, int x2, int y2, long ms, boolean web) throws Refusal {
        long down = SystemClock.uptimeMillis(), from = down;
        motion(down, down, MotionEvent.ACTION_DOWN, x1, y1);
        if (web) {
            // A page may ask to see the first move before it scrolls, and what comes meanwhile is lost
            // to the distance a finger has to travel before a touch becomes a swipe.
            for (int i = 1; i <= 3; i++) {
                SystemClock.sleep(16);
                motion(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, x1 + Integer.signum(x2 - x1) * 14 * i, y1 + Integer.signum(y2 - y1) * 14 * i);
            }
            SystemClock.sleep(40);
            from = SystemClock.uptimeMillis();
        } else if (Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1)) > 3 * HOLD) {
            // A list takes hold of the finger at the first move it sees, and does not count that move. It sees all moves of a
            // frame as one, which on a slow screen is most of the way. So it gets a small one first, and time to see it.
            x1 += Integer.signum(x2 - x1) * HOLD;
            y1 += Integer.signum(y2 - y1) * HOLD;
            motion(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, x1, y1);
            SystemClock.sleep(twoFrames);
            from = SystemClock.uptimeMillis();
        }
        for (long now; (now = SystemClock.uptimeMillis()) - from < ms; SystemClock.sleep(8)) {
            // Slower and slower: Android reckons the speed from the last tenth of a second, and a list flies on with it.
            float rest = 1 - (now - from) / (float) ms, t = 1 - rest * rest;
            motion(down, now, MotionEvent.ACTION_MOVE, x1 + (x2 - x1) * t, y1 + (y2 - y1) * t);
        }
        motion(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, x2, y2);
        SystemClock.sleep(52);
        motion(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, x2, y2);
        motion(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x2, y2);
    }

    void key(int code, int meta) throws Refusal {
        long now = began = SystemClock.uptimeMillis();
        for (int action : new int[] { KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP }) {
            KeyEvent e = new KeyEvent(now, SystemClock.uptimeMillis(), action, code, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD);
            // A key that waits for a slow app before it is let go would repeat itself.
            if (!give(e, action == KeyEvent.ACTION_UP)) throw new Refusal("not_delivered", "Android did not take the key", null, sent);
            sent = true;
        }
    }

    /** Presses a combination such as ctrl+a. The Mac's cmd means ctrl here. */
    void combo(java.util.List<String> keys) throws Refusal {
        int meta = 0, code = -1;
        for (String raw : keys) {
            String k = raw.trim().toLowerCase(Locale.ROOT).replaceAll("[ _-]", "");
            switch (k) {
                case "ctrl": case "control": case "cmd": case "command": meta |= KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON; continue;
                case "shift": meta |= KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON; continue;
                case "alt": case "option": meta |= KeyEvent.META_ALT_ON | KeyEvent.META_ALT_LEFT_ON; continue;
                case "meta": case "win": case "super": meta |= KeyEvent.META_META_ON | KeyEvent.META_META_LEFT_ON; continue;
                default:
            }
            Integer known = KEYS.get(k);
            if (code >= 0) throw new Refusal("invalid_request", "one key at a time: " + String.join("+", keys));
            if (known != null) code = known;
            else if (k.length() == 1) {
                KeyEvent[] made = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(raw.trim().toCharArray());
                if (made == null) throw new Refusal("invalid_request", "there is no key for " + raw, "use type for text");
                for (KeyEvent e : made) if (e.getAction() == KeyEvent.ACTION_DOWN && !KeyEvent.isModifierKey(e.getKeyCode())) { code = e.getKeyCode(); meta |= e.getMetaState(); }
            } else throw new Refusal("invalid_request", "there is no key named " + raw, "known keys: back, home, recents, notifications, enter, tab, delete, up, down, left, right, pageup, pagedown, volumeup, volumedown");
        }
        if (code < 0) throw new Refusal("invalid_request", "only modifiers were given: " + String.join("+", keys));
        key(code, meta);
    }

    /** The key presses for a text, or null when the keyboard map lacks one of its characters. */
    static KeyEvent[] forText(String text) {
        return KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(text.toCharArray());
    }

    void send(KeyEvent[] events) throws Refusal {
        for (KeyEvent e : events) {
            long now = began = SystemClock.uptimeMillis();
            KeyEvent stamped = KeyEvent.changeTimeRepeat(e, now, 0);
            if (!give(stamped, e.getAction() == KeyEvent.ACTION_UP)) throw new Refusal("not_delivered", "Android did not take the keys", null, sent);
            sent = true;
        }
    }
}
