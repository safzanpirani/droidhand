package dev.droidhand;

import java.util.Collection;
import java.util.Locale;

/** Which app a name means when no app is called exactly so. */
final class AppNames {
    private AppNames() { }

    /** Whether this is written like an app's package, "com.example.notes", and not like a web address, which has its "com" at the end. */
    static boolean isPackage(String name) { return name.matches("(?i)(com|org|net|android)(\\.[a-z0-9_]+){2,}"); }

    /**
     * The one package that has every word of the name in it. Many apps carry a short name under their icon and the full one only in
     * their package: "Simple Calendar Pro" is com.simplemobiletools.calendar.pro and is called "Calendar". Null when it is not clear.
     */
    static String byPackage(Collection<String> packages, String name) {
        String[] words = name.trim().toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+");
        if (words.length < 2) return null;
        String one = null;
        for (String p : packages) {
            boolean all = true;
            for (String w : words) all &= w.length() > 2 && p.toLowerCase(Locale.ROOT).contains(w);
            if (!all || p.equals(one)) continue;
            if (one != null) return null;
            one = p;
        }
        return one;
    }
}
