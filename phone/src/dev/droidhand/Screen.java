package dev.droidhand;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.app.UiAutomation;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Region;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Bundle;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * What is on the phone's screen. Android lets one process at a time hold a UiAutomation, and an
 * app can ask whether accessibility is in use, so the connection is opened for a piece of work
 * and closed soon after it.
 */
final class Screen {
    /** One window as it was read. */
    static final class Pane {
        int id, type, layer;
        String title = "", app = "";
        boolean active, focused;
        final Rect bounds = new Rect();
        final Region touch = new Region();
        List<Outline.Line> lines = new ArrayList<>();
        Node top;
        /** Every node in the order the app draws them. */
        final List<Node> nodes = new ArrayList<>();
    }

    /** Everything read at one moment, front window first. */
    static final class View {
        final List<Pane> panes = new ArrayList<>();
        final List<Outline.Line> lines = new ArrayList<>();
        /** Titles of windows that a dialog lies over. They cannot be used until it is closed. */
        final List<String> behind = new ArrayList<>();
        /** Apps with a window here that the caller does not want to hear of. */
        final List<String> others = new ArrayList<>();
        /** Every window, also the ones that are not listed, front first. */
        final List<Pane> all = new ArrayList<>();
        String app = "", title = "";
        int width, height;
        boolean keyboard, locked;
        long at;
    }

    /** In the order in which they are read: on a page of 465 nodes 37 questions to the app instead of 80, and half the time. */
    private static final int PREFETCH = AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_DEPTH_FIRST | AccessibilityNodeInfo.FLAG_PREFETCH_UNINTERRUPTIBLE;
    /** A row that is not here yet brings the rows beside it. */
    private static final int MORE = AccessibilityNodeInfo.FLAG_PREFETCH_SIBLINGS | PREFETCH;
    static final String SYSTEM_UI = "com.android.systemui";

    final Context context;
    private final HandlerThread thread;
    private final Outline.Numbers numbers = new Outline.Numbers();
    private final Object change = new Object();
    private final Method source;
    private UiAutomation ui;
    private Fingers fingers;
    private long lastEvent, connectedAt;
    /** Until when things may still slide, for example to make room for the keyboard. */
    private volatile long sliding;
    private boolean shadeOpen, whole;
    /** The windows over the one that is being read. */
    private List<Pane> above = List.of();
    private final List<String> toasts = new ArrayList<>();
    private final PowerManager.WakeLock awake;
    private final String permissions;
    /** Whether the caller has asked for what a listing leaves out otherwise. */
    boolean open;
    /** Whether something is the name of an app on this phone. */
    java.util.function.Predicate<String> names = name -> false;
    /** Which apps the caller wants to have to do with. Null for all. */
    java.util.function.Predicate<String> only;

    Screen(Context context) throws Exception {
        this.context = context;
        android.content.pm.ResolveInfo dialog = context.getPackageManager().resolveActivity(
            new android.content.Intent("android.content.pm.action.REQUEST_PERMISSIONS"), android.content.pm.PackageManager.MATCH_SYSTEM_ONLY);
        permissions = dialog == null ? "" : dialog.activityInfo.packageName;
        thread = new HandlerThread("ui");
        thread.start();
        source = AccessibilityNodeInfo.class.getMethod("getSourceNodeId");
        awake = context.getSystemService(PowerManager.class).newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "droidhand:work");
        awake.setReferenceCounted(false);
    }

    UiAutomation ui() { return ui; }
    boolean connected() { return ui != null; }
    long lastTouch() { return fingers == null ? -1 : fingers.last(); }
    /** Why the person's touches are not noticed, or null. */
    String unwatched() { return fingers == null ? "not connected" : fingers.broken(); }

    void connect() throws Refusal { if (ui == null) connect(SystemClock.uptimeMillis() + 2000); }

    private void connect(long patience) throws Refusal {
        try {
            Constructor<?> connection = Class.forName("android.app.UiAutomationConnection").getDeclaredConstructor();
            connection.setAccessible(true);
            Constructor<UiAutomation> make = UiAutomation.class.getDeclaredConstructor(Looper.class, Class.forName("android.app.IUiAutomationConnection"));
            make.setAccessible(true);
            UiAutomation next = make.newInstance(thread.getLooper(), connection.newInstance());
            // The flag leaves the owner's own accessibility services running.
            Method connect = UiAutomation.class.getDeclaredMethod("connect", int.class);
            connect.setAccessible(true);
            connect.invoke(next, UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
            AccessibilityServiceInfo info = next.getServiceInfo();
            // Right after another connection has ended this one can be taken down with it.
            if (info == null) throw new ReflectiveOperationException("already registered");
            info.eventTypes = AccessibilityEvent.TYPES_ALL_MASK;
            info.notificationTimeout = 0;
            info.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS | AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            // Some apps mark parts as readable by accessibility tools only.
            try { AccessibilityServiceInfo.class.getMethod("setAccessibilityTool", boolean.class).invoke(info, true); } catch (ReflectiveOperationException ignored) { }
            next.setServiceInfo(info);
            ui = next;
        } catch (ReflectiveOperationException e) {
            Throwable why = e.getCause() == null ? e : e.getCause();
            if (String.valueOf(why.getMessage()).contains("already registered")) {
                // One that was just stopped takes a moment to let go.
                if (SystemClock.uptimeMillis() < patience) { SystemClock.sleep(50); connect(patience); return; }
                throw new Refusal("busy", "another automation tool holds this phone's screen", "stop it and try again; Android allows one at a time");
            }
            throw new Refusal("internal", "Android refused the screen connection: " + why);
        }
        lastEvent = connectedAt = SystemClock.uptimeMillis();
        ui.setOnAccessibilityEventListener(this::onEvent);
        fingers = new Fingers();
        long until = SystemClock.uptimeMillis() + 1500;
        while (ui.getWindows().isEmpty() && SystemClock.uptimeMillis() < until) SystemClock.sleep(10);
    }

    void release() {
        if (awake.isHeld()) awake.release();
        if (ui == null) return;
        try {
            ui.setOnAccessibilityEventListener(null);
            Method disconnect = UiAutomation.class.getDeclaredMethod("disconnect");
            disconnect.setAccessible(true);
            disconnect.invoke(ui);
        } catch (Exception e) {
            System.out.println("disconnect: " + e);
        }
        ui = null;
        if (fingers != null) fingers.close();
        fingers = null;
        synchronized (toasts) { toasts.clear(); }
    }

    /** Keeps the screen on for the pause in which the agent thinks. */
    void stayAwake(long ms) { if (interactive()) awake.acquire(ms); }

    boolean interactive() { return context.getSystemService(PowerManager.class).isInteractive(); }
    boolean locked() { return context.getSystemService(KeyguardManager.class).isDeviceLocked(); }
    boolean keyguard() { return context.getSystemService(KeyguardManager.class).isKeyguardLocked(); }

    private void onEvent(AccessibilityEvent e) {
        int type = e.getEventType();
        String from = String.valueOf(e.getPackageName());
        if (type == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            // A toast is on the screen for two seconds and in no window's tree.
            if (String.valueOf(e.getClassName()).startsWith("android.widget.Toast") && !e.getText().isEmpty()) {
                synchronized (toasts) { toasts.add(from + ": " + Outline.clean(String.join(" ", texts(e)))); if (toasts.size() > 5) toasts.remove(0); }
            } else return;
        }
        // That something was touched is not yet a change.
        if ((type & (AccessibilityEvent.TYPE_VIEW_CLICKED | AccessibilityEvent.TYPE_VIEW_LONG_CLICKED | AccessibilityEvent.TYPE_TOUCH_INTERACTION_START | AccessibilityEvent.TYPE_TOUCH_INTERACTION_END
            | AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED | AccessibilityEvent.TYPE_VIEW_HOVER_ENTER | AccessibilityEvent.TYPE_VIEW_HOVER_EXIT)) != 0) return;
        // The clock and the signal bars change all day long.
        if (from.equals(SYSTEM_UI) && !shadeOpen && type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return;
        if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED || type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) slides();
        synchronized (change) {
            lastEvent = SystemClock.uptimeMillis();
            change.notifyAll();
        }
    }

    private static List<String> texts(AccessibilityEvent e) {
        List<String> out = new ArrayList<>();
        for (CharSequence s : e.getText()) if (s != null) out.add(s.toString());
        return out;
    }

    List<String> takeToasts() {
        synchronized (toasts) {
            List<String> out = new ArrayList<>(toasts);
            toasts.clear();
            return out;
        }
    }

    long lastEvent() { synchronized (change) { return lastEvent; } }

    /** Waits for the next change, or until `until`. */
    void awaitEvent(long after, long until) throws InterruptedException {
        synchronized (change) {
            for (long now; lastEvent <= after && (now = SystemClock.uptimeMillis()) < until; ) change.wait(until - now);
        }
    }

    /**
     * Waits for the screen to come to rest after something was sent at `since`: first for the app
     * to react, then for `quiet` ms without a change. A screen that never rests ends at `max`.
     */
    void settle(long since, long react, long quiet, long max) throws InterruptedException {
        long end = since + max;
        awaitEvent(since, Math.min(end, since + react));
        while (true) {
            long now = SystemClock.uptimeMillis(), last = Math.max(lastEvent(), since);
            if (now >= end || now - last >= quiet) return;
            Thread.sleep(Math.min(end - now, quiet - (now - last)));
        }
    }

    float framesPerSecond() { return context.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getRefreshRate(); }

    Point size() {
        Point p = new Point();
        Display d = context.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        d.getRealSize(p);
        return p;
    }

    View read() { return read(false); }

    /** `whole` also reads what a web page has outside the screen. */
    View read(boolean whole) {
        this.whole = whole;
        if (Build.VERSION.SDK_INT >= 34) ui.clearCache();
        View v = new View();
        v.at = SystemClock.uptimeMillis();
        Point size = size();
        v.width = size.x;
        v.height = size.y;
        v.locked = keyguard();
        Pane front = null;
        List<AccessibilityWindowInfo> ws = ui.getWindows();
        for (AccessibilityWindowInfo w : ws) {
            Pane p = new Pane();
            p.id = w.getId();
            p.type = w.getType();
            p.layer = w.getLayer();
            p.active = w.isActive();
            p.focused = w.isFocused();
            p.title = w.getTitle() == null ? "" : Outline.clean(w.getTitle().toString());
            if (!open) p.title = Discreet.codes(p.title);
            w.getBoundsInScreen(p.bounds);
            w.getRegionInScreen(p.touch);
            above = new ArrayList<>(v.all);
            v.all.add(p);
            if (p.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) { v.keyboard = true; continue; }
            boolean system = p.type != AccessibilityWindowInfo.TYPE_APPLICATION;
            Rect touch = p.touch.getBounds();
            // Status bar, navigation bar, edge handles.
            if (system && (touch.height() < Math.max(size.x, size.y) / 14 || touch.width() < size.x / 8)) continue;
            if (!system && front != null && front.focused && front.type == p.type && Rect.intersects(front.bounds, p.bounds)) {
                if (!p.title.isEmpty()) v.behind.add(p.title);
                continue;
            }
            AccessibilityNodeInfo root = got(() -> w.getRoot(PREFETCH), () -> w.getRoot(0));
            if (root == null) continue;
            p.app = String.valueOf(root.getPackageName());
            if (only != null && !only.test(p.app)) {
                if (!v.others.contains(p.app)) v.others.add(p.app);
                continue;
            }
            Node top = node(root, null, p, 0);
            p.top = top;
            // Some browsers omit the contents of a normal tab.
            if (p.app.startsWith("com.android.chrome") || p.app.startsWith("com.chrome.")) for (Node n : p.nodes) if (n.children.isEmpty() && n.description.equals("Web View")) {
                n.description = "This page cannot be read in a normal tab. Open its address with an open step.";
            }
            if (!open) Discreet.hide(p.nodes, p.app, p.app.equals(SYSTEM_UI), names);
            p.lines = Outline.of(top);
            if (p.lines.isEmpty() && system) continue;
            v.panes.add(p);
            if (front == null || (!front.focused && p.focused)) front = p;
        }
        if (front != null) {
            v.app = front.app;
            v.title = front.title;
        }
        shadeOpen = front != null && front.app.equals(SYSTEM_UI) || v.others.contains(SYSTEM_UI);
        // The window that has the keyboard's attention comes first; bubbles and banners follow it.
        if (front != null && v.panes.remove(front)) v.panes.add(0, front);
        for (Pane p : v.panes) v.lines.addAll(p.lines);
        numbers.assign(v.lines, SystemClock.elapsedRealtime());
        return v;
    }

    /** Finds out, before a view is shown or a box is set, which boxes are ticked where an app does not say. It takes a picture, so not every look does it. */
    void ticks(View v) {
        boolean any = false;
        for (Pane p : v.panes) {
            if (!Ticks.fill(ui, p.nodes)) continue;
            p.lines = Outline.of(p.top);
            any = true;
        }
        if (!any) return;
        v.lines.clear();
        for (Pane p : v.panes) v.lines.addAll(p.lines);
        numbers.assign(v.lines, SystemClock.elapsedRealtime());
    }

    private Node node(AccessibilityNodeInfo i, Node parent, Pane pane, int depth) {
        Node n = new Node();
        n.handle = i;
        n.parent = parent;
        n.window = pane.id;
        try { n.source = (Long) source.invoke(i); } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
        n.className = string(i.getClassName());
        n.text = i.isShowingHintText() ? "" : string(i.getText());
        n.description = string(i.getContentDescription());
        n.hint = string(i.getHintText());
        if (Build.VERSION.SDK_INT >= 36 && n.description.isEmpty() && (n.text.isEmpty() || i.isEditable())) {
            // A web form field's label.
            n.description = string(i.getSupplementalDescription());
        }
        n.state = string(i.getStateDescription());
        n.error = string(i.getError());
        String id = i.getViewIdResourceName();
        n.id = id == null ? "" : id.substring(id.lastIndexOf('/') + 1);
        n.clickable = i.isClickable();
        n.longClickable = i.isLongClickable();
        n.web = i.getExtras().containsKey("AccessibilityNodeInfo.chromeRole");
        n.checkable = i.isCheckable();
        n.checked = Build.VERSION.SDK_INT >= 36 ? i.getChecked() : (i.isChecked() ? 1 : 0);
        if (!n.checkable && n.web && (n.className.endsWith("RadioButton") || n.className.endsWith("CheckBox"))) {
            // Some web views leave out whether a box is ticked.
            n.checkable = true;
            n.checked = -1;
        }
        n.editable = i.isEditable();
        n.scrollable = i.isScrollable();
        n.enabled = i.isEnabled();
        n.order = i.getDrawingOrder();
        n.visible = i.isVisibleToUser();
        n.selected = i.isSelected();
        n.focused = i.isFocused();
        n.password = i.isPassword();
        n.heading = i.isHeading();
        for (AccessibilityNodeInfo.AccessibilityAction a : i.getActionList()) {
            int what = a.getId();
            if (what == AccessibilityNodeInfo.ACTION_EXPAND) n.expandable = true;
            else if (what == AccessibilityNodeInfo.ACTION_COLLAPSE) n.collapsible = true;
            else if (what == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) n.moreAfter = true;
            else if (what == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) n.moreBefore = true;
        }
        // A web page may not report that there is something above it.
        if (n.web && n.scrollable) n.moreAfter = n.moreBefore = true;
        if (n.web && n.scrollable) n.wide = i.getExtras().getInt("AccessibilityNodeInfo.unclippedWidth") > 1.05 * pane.bounds.width();
        Bundle extras = i.getExtras();
        n.roleHint = string(extras.getCharSequence("AccessibilityNodeInfo.roleDescription"));
        n.hidePassword();
        AccessibilityNodeInfo.RangeInfo range = i.getRangeInfo();
        if (range != null) {
            n.hasRange = true;
            n.rangeType = range.getType();
            n.rangeMin = range.getMin();
            n.rangeMax = range.getMax();
            n.rangeValue = range.getCurrent();
        }
        AccessibilityNodeInfo.CollectionInfo rows = i.getCollectionInfo();
        if (rows != null) n.rows = Math.max(rows.getRowCount(), rows.getColumnCount() > 1 ? 0 : rows.getRowCount());
        if (rows != null) n.columns = rows.getColumnCount();
        Rect r = new Rect();
        i.getBoundsInScreen(r);
        n.left = r.left; n.top = r.top; n.right = r.right; n.bottom = r.bottom;
        // Android calls a thing hidden when a window lies over it, such as the keyboard or a question
        // about a password. It is still there and can be read, and an app can still press it.
        if (!n.visible && n.width() > 1 && n.height() > 1 && !(n.web && i.getExtras().getBoolean("AccessibilityNodeInfo.offscreen"))) {
            if (n.web) {
                // The browser's bars lie over the page in the same window.
                Node page = parent;
                while (page != null && !page.className.endsWith("WebView")) page = page.parent;
                if (page != null && page.visible) {
                    Bundle all = ((AccessibilityNodeInfo) page.handle).getExtras();
                    int from = all.getInt("AccessibilityNodeInfo.unclippedTop", page.top), to = all.getInt("AccessibilityNodeInfo.unclippedBottom", page.bottom);
                    int y = (n.top + n.bottom) / 2;
                    n.visible = n.covered = y >= from && y < to && y < pane.bounds.bottom;
                }
            }
        }
        if (n.visible || n.width() > 1 && n.height() > 1 && !(n.web && i.getExtras().getBoolean("AccessibilityNodeInfo.offscreen"))) {
            for (Pane over : above) if (over.touch.contains((n.left + n.right) / 2, (n.top + n.bottom) / 2)) {
                n.visible = n.covered = true;
                n.underKeys = over.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD;
                break;
            }
        }
        pane.nodes.add(n);
        // What is off the screen cannot be touched. In a web page a hidden box can hold visible things.
        // Boxes as high as the screen that scroll away with their page still hold the rest of it; they lie
        // near the top of the tree and hold few boxes. The other things outside the screen take time to read.
        int level = 0;
        if (n.web && !n.visible && !whole) for (Node up = parent; up != null && up.web; up = up.parent) level++;
        boolean inside = n.visible || n.web && (whole || !i.getExtras().getBoolean("AccessibilityNodeInfo.offscreen") || level <= 8 && i.getChildCount() <= 6);
        if (!n.password && depth < 200 && inside) for (int c = 0, count = i.getChildCount(); c < count; c++) {
            int at = c;
            AccessibilityNodeInfo child = got(() -> i.getChild(at, MORE), () -> i.getChild(at, 0));
            if (child != null) n.children.add(node(child, n, pane, depth + 1));
        }
        return n;
    }

    /**
     * A part of a page can go while Android hands it over, such as the time of a timer that was just
     * stopped. A build of Android for testers then stumbles over the gap itself. What was asked for is
     * asked for once more without the things around it, and the page is read again.
     */
    private AccessibilityNodeInfo got(Supplier<AccessibilityNodeInfo> withMore, Supplier<AccessibilityNodeInfo> alone) {
        try { return withMore.get(); } catch (NullPointerException gap) {
            synchronized (change) { lastEvent = SystemClock.uptimeMillis(); }
            return orGone(alone, null);
        }
    }

    /** What Android says of a control, or `gone` when it stumbles over one that is not there any more. */
    private static <T> T orGone(Supplier<T> ask, T gone) {
        try { return ask.get(); } catch (NullPointerException e) { return gone; }
    }

    /** Asks for a control anew. False when it is not there any more. */
    static boolean refresh(AccessibilityNodeInfo i) { return orGone(i::refresh, false); }

    boolean sliding() { return SystemClock.uptimeMillis() < sliding; }
    void slides() { sliding = SystemClock.uptimeMillis() + 450; }

    /** Whether the control is still where it was read. A web page that zooms or slides tells nobody. */
    boolean inPlace(Node n) {
        AccessibilityNodeInfo i = (AccessibilityNodeInfo) n.handle;
        Rect r = new Rect();
        for (int look = 0; look < (n.web || SystemClock.uptimeMillis() < sliding ? 2 : 1); look++) {
            if (look > 0) SystemClock.sleep(100);
            if (!refresh(i)) return false;
            i.getBoundsInScreen(r);
            if (Math.abs(r.left - n.left) > 2 || Math.abs(r.top - n.top) > 2 || Math.abs(r.right - n.right) > 2 || Math.abs(r.bottom - n.bottom) > 2) return false;
        }
        return true;
    }

    static String more(AccessibilityNodeInfo i) {
        if (i.isPassword()) return "password";
        if (Build.VERSION.SDK_INT < 36) return "checkable=" + i.isCheckable() + " checked=" + i.isChecked();
        StringBuilder b = new StringBuilder();
        b.append("label=").append(i.getLabeledByList().size()).append(" tip=").append(i.getTooltipText()).append(" ct=").append(i.getContainerTitle()).append(" pane=").append(i.getPaneTitle()).append(" checkable=").append(i.isCheckable()).append(" ").append(i.getChecked());
        for (AccessibilityNodeInfo l : i.getLabeledByList()) if (!l.isPassword()) b.append(" L:").append(l.getText()).append("/").append(l.getContentDescription());
        b.append(" sup=").append(i.getSupplementalDescription());
        for (String k : i.getExtras().keySet()) b.append(' ').append(k.substring(k.lastIndexOf('.') + 1)).append('=').append(i.getExtras().get(k));
        return b.toString();
    }

    private static String string(CharSequence s) { return s == null ? "" : s.toString(); }

    /** The package whose window has the focus, without reading the window. */
    String front() {
        for (AccessibilityWindowInfo w : ui.getWindows()) {
            if (w.isFocused() && w.getType() != AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                AccessibilityNodeInfo root = orGone(() -> w.getRoot(0), null);
                if (root != null) return String.valueOf(root.getPackageName());
            }
        }
        return "";
    }

    /** The page Android has in front. It names a new page as soon as that is started, long before it is drawn. */
    ComponentName top() {
        List<ActivityManager.RunningTaskInfo> t = context.getSystemService(ActivityManager.class).getRunningTasks(1);
        return t.isEmpty() ? null : t.get(0).topActivity;
    }

    /** Whether Android's own question about a permission is in front. */
    boolean asking() {
        ComponentName top = top();
        return Guard.asks(front(), top == null ? "" : top.getPackageName(), top == null ? "" : top.getClassName(), permissions, this::question);
    }

    /** Whether some window has the words of a question about a permission. */
    private boolean question() {
        for (AccessibilityWindowInfo w : ui.getWindows()) {
            if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
            AccessibilityNodeInfo root = orGone(() -> w.getRoot(0), null);
            if (root != null && Guard.permissionController(String.valueOf(root.getPackageName()), permissions)
                && !root.findAccessibilityNodeInfosByViewId("com.android.permissioncontroller:id/permission_message").isEmpty()) return true;
        }
        return false;
    }

    /** Whether the task in front is one that this app began; a page of another app may be on top of it. */
    boolean began(String packageName) {
        List<ActivityManager.RunningTaskInfo> t = context.getSystemService(ActivityManager.class).getRunningTasks(1);
        return !t.isEmpty() && t.get(0).baseActivity != null && t.get(0).baseActivity.getPackageName().equals(packageName);
    }

    List<ActivityManager.RunningTaskInfo> tasks() { return context.getSystemService(ActivityManager.class).getRunningTasks(60); }
}
