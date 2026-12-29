package dev.droidhand;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.IBinder;
import android.os.Bundle;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Installed apps by the name under their icon, and starting them. */
public final class Apps {
    private final Context context;
    private final Map<String, String> labels = new ConcurrentHashMap<>();
    /** Name under the icon to what it starts. */
    private volatile Map<String, List<ComponentName>> launchers;

    Apps(Context context) {
        this.context = context;
        // Reading two hundred names takes a second or two; nobody has to wait for it.
        Thread t = new Thread(() -> { try { names(); } catch (RuntimeException e) { System.out.println("app names: " + e); } }, "apps");
        t.setDaemon(true);
        t.start();
    }

    String label(String packageName) {
        return labels.computeIfAbsent(packageName, p -> {
            Map<String, List<ComponentName>> all = launchers;
            if (all != null) for (Map.Entry<String, List<ComponentName>> e : all.entrySet()) for (ComponentName c : e.getValue()) if (c.getPackageName().equals(p)) return e.getKey();
            try {
                PackageManager pm = context.getPackageManager();
                ApplicationInfo info = pm.getApplicationInfo(p, 0);
                return Outline.clean(String.valueOf(pm.getApplicationLabel(info)));
            } catch (PackageManager.NameNotFoundException e) {
                return p;
            }
        });
    }

    /**
     * Reading a name opens the app's own resources, and they stay in memory: 200 MB for two hundred
     * apps. So a process of its own reads them, says them and ends.
     */
    public static void main(String[] args) throws Exception {
        android.os.Looper.prepareMainLooper();
        PackageManager pm = ShellContext.create().getPackageManager();
        StringBuilder out = new StringBuilder();
        for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            out.append(r.activityInfo.packageName).append('/').append(r.activityInfo.name).append('\t').append(Outline.clean(String.valueOf(r.loadLabel(pm)))).append('\n');
        }
        System.out.print(out);
        System.out.flush();
        System.exit(0);
    }

    /** Whether an app is called so. Before the names have been read nothing is. */
    boolean knows(String name) { return launchers != null && launchers.containsKey(name); }

    private synchronized Map<String, List<ComponentName>> names() { return launchers != null ? launchers : (launchers = load()); }

    private static Map<String, List<ComponentName>> load() {
        Map<String, List<ComponentName>> out = new LinkedHashMap<>();
        try {
            Process p = new ProcessBuilder("app_process", "/", Apps.class.getName()).start();
            try (java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))) {
                for (String line; (line = in.readLine()) != null; ) {
                    int tab = line.indexOf('\t'), slash = line.indexOf('/');
                    if (slash > 0 && tab > slash) out.computeIfAbsent(line.substring(tab + 1), k -> new ArrayList<>()).add(new ComponentName(line.substring(0, slash), line.substring(slash + 1, tab)));
                }
            }
        } catch (java.io.IOException e) {
            System.out.println("app names: " + e);
        }
        return out;
    }

    /** What to start for a name, a package, a settings page or an address. */
    Intent resolve(String what) throws Refusal {
        String w = what.trim();
        if (w.matches("(?i)[a-z][a-z0-9+.-]*:.*") && !w.contains(" ")) return view(w);
        if (w.matches("(?i)www\\..+|[a-z0-9-]+(\\.[a-z0-9-]+)+/.*")) return view("https://" + w);
        if (w.startsWith("android.settings.")) return new Intent(w);
        PackageManager pm = context.getPackageManager();
        if (w.matches("[A-Za-z][\\w]*(\\.[A-Za-z_][\\w]*)+")) {
            Intent i = pm.getLaunchIntentForPackage(w);
            if (i != null) return i;
        }
        ComponentName found = find(w);
        if (found == null) { launchers = load(); found = find(w); }
        if (found != null) return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(found);
        if (AppNames.isPackage(w)) throw new Refusal("not_found", "no app with the package " + w + " can be opened", "use the name under its icon");
        if (w.matches("(?i)[a-z0-9-]+(\\.[a-z0-9-]+)+")) return view("https://" + w);
        List<String> near = new ArrayList<>();
        String low = w.toLowerCase(Locale.ROOT);
        for (String name : launchers.keySet()) for (String word : low.split("\\s+")) if (word.length() > 2 && name.toLowerCase(Locale.ROOT).contains(word) && !near.contains(name)) near.add(name);
        throw new Refusal("not_found", "no app is called " + Outline.quote(w), near.isEmpty() ? "use the name under its icon, its package, or an address" : "installed: " + String.join(", ", near.subList(0, Math.min(8, near.size()))));
    }

    /**
     * Some browsers expose the page to UiAutomation only in a custom tab.
     * Apps that are not browsers ignore the extra.
     */
    private static Intent view(String address) {
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(address)).addCategory(Intent.CATEGORY_BROWSABLE);
        if (address.regionMatches(true, 0, "http", 0, 4)) {
            Bundle session = new Bundle();
            session.putBinder("android.support.customtabs.extra.SESSION", null);
            i.putExtras(session);
        }
        return i;
    }

    /** Whether the app of this package can be opened from the home screen. */
    boolean opens(String app) { return context.getPackageManager().getLaunchIntentForPackage(app) != null; }

    /** The app that opens a plain address. */
    String browser() {
        ResolveInfo r = context.getPackageManager().resolveActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com")).addCategory(Intent.CATEGORY_BROWSABLE), PackageManager.MATCH_DEFAULT_ONLY);
        return r == null ? "" : r.activityInfo.packageName;
    }

    private ComponentName find(String name) throws Refusal {
        Map<String, List<ComponentName>> all = launchers;
        if (all == null) all = names();
        String want = Outline.clean(name).toLowerCase(Locale.ROOT);
        Map<String, List<ComponentName>> begins = new LinkedHashMap<>();
        List<ComponentName> exact = new ArrayList<>();
        for (Map.Entry<String, List<ComponentName>> e : all.entrySet()) {
            String have = e.getKey().toLowerCase(Locale.ROOT);
            if (have.equals(want)) exact.addAll(e.getValue());
            if (have.startsWith(want + " ")) begins.put(e.getKey(), e.getValue());
        }
        if (!exact.isEmpty()) return only(exact, name);
        if (begins.size() > 1) throw new Refusal("ambiguous_target", "several apps begin with " + Outline.quote(name), "installed: " + String.join(", ", begins.keySet()));
        for (Map.Entry<String, List<ComponentName>> e : begins.entrySet()) return only(e.getValue(), e.getKey());
        String bare = want.replaceFirst("^(google|microsoft|samsung|oneplus|amazon) ", "").replaceFirst(" app$", "");
        if (!bare.equals(want)) return find(bare);
        Map<String, List<String>> packages = new LinkedHashMap<>();
        all.forEach((label, some) -> { for (ComponentName c : some) packages.computeIfAbsent(label, k -> new ArrayList<>()).add(c.getPackageName()); });
        String one = AppNames.byPackage(packages, name);
        if (one != null) for (List<ComponentName> some : all.values()) for (ComponentName c : some) if (c.getPackageName().equals(one)) return c;
        return null;
    }

    /** The first page of the app that is called so. Two apps can have one name. */
    private static ComponentName only(List<ComponentName> called, String name) throws Refusal {
        java.util.Set<String> packages = new java.util.LinkedHashSet<>();
        for (ComponentName c : called) packages.add(c.getPackageName());
        if (packages.size() > 1) throw new Refusal("ambiguous_target", packages.size() + " apps are called " + Outline.quote(name), "open one by its package: " + String.join(", ", packages));
        return called.get(0);
    }

    /** Asks the activity manager itself: a Context needs an app behind it. See THIRD-PARTY-NOTICES.txt. */
    void start(Intent intent) throws Refusal {
        // Nobody waits for the page to slide in.
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        int code;
        try {
            Object am = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
            Class<?> thread = Class.forName("android.app.IApplicationThread"), profiler = Class.forName("android.app.ProfilerInfo");
            Method m = am.getClass().getMethod("startActivityAsUser", thread, String.class, Intent.class, String.class, IBinder.class, String.class,
                int.class, int.class, profiler, Bundle.class, int.class);
            code = (Integer) m.invoke(am, null, ShellContext.PACKAGE, intent, null, null, null, 0, 0, null, null, /* current user */ -2);
        } catch (ReflectiveOperationException e) {
            Throwable why = e.getCause() == null ? e : e.getCause();
            throw new Refusal("not_delivered", "Android refused to start it: " + why.getMessage());
        }
        if (code == -91 || code == -92) throw new Refusal("not_found", "no app opens " + intent.getDataString());
        if (code < 0) throw new Refusal("not_delivered", "Android refused to start it (code " + code + ")");
    }
}
