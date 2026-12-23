package dev.droidhand;

import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a listing leaves out until the caller asks for it: codes that are good for one use, and what
 * notifications say. No list of banks and messengers is complete, so every notification keeps only
 * the name of its app, its time and its buttons.
 */
final class Discreet {
    static final String CODE = "[code left out]", CONTENT = "[content left out]";

    /** Four to eight digits, also in groups or after a letter, or a short mix of capitals and digits. */
    private static final Pattern SHAPE = Pattern.compile(
        "(?<![\\p{L}\\d.,:/+$€£₹#-])(?:[A-Z]-)?(?:\\d{4,8}|\\d{3}[ -]\\d{3}|\\d{4}[ -]\\d{4}|\\d{2}[ -]\\d{2}[ -]\\d{2}|(?=[A-Z]*\\d)(?=\\d*[A-Z])[A-Z\\d]{6,8})(?![\\p{L}\\d/%]|[.,:-]\\d)");
    /** Words that stand near nothing but such codes. */
    private static final Pattern SURE = Pattern.compile(
        "(?i)one[ -]?time|\\botps?\\b|passcode|2fa|verif\\w*|(security|login|log-in|sign-?in|access|auth\\w*|confirmation) code|bestätigungscode|c[oó]digo de|код подтвержд|验证码|校验码|驗證碼|認証|確認コード|인증|ओटीपी");
    private static final String WORD = "\\b(code|pin|tan|c[oó]digo|codice|kod|код|コード)\\b";
    private static final Pattern BEFORE = Pattern.compile("(?i)" + WORD + "\\W*(is|ist|est|es|lautet)?\\W*$"), BEFORE_FAR = Pattern.compile("(?i)" + WORD + "[^\\d]{0,25}$"),
        AFTER = Pattern.compile("(?i)^\\W*(is|ist)\\W+(your|the|ihr|dein)\\b"), AFTER_FAR = Pattern.compile("(?i)^[^\\d]{0,30}" + WORD);
    /** Codes of another kind: where somebody lives, what went wrong, what gets cheaper. */
    private static final Pattern OTHER = Pattern.compile("(?i)\\b(pin|post\\w*|zip|area|country|dialling|error|status|exit|promo\\w*|coupon|discount|product|item|colou?r|source|bar|qr)[ -]?code\\W*(is|:)?\\W*$");
    private static final Pattern KEEPS_CODES = Pattern.compile("(?i)authenticator|authy|otp|2fa|aegis|\\bente\\.auth|duosecurity");

    private Discreet() { }

    /** Leaves out what the nodes of one window say and nobody has asked for. `apps`: whether something is the name of an app here. */
    static void hide(List<Node> nodes, String app, boolean system, Predicate<String> apps) {
        boolean sure = false, keeper = KEEPS_CODES.matcher(app).find();
        for (Node n : nodes) sure |= SURE.matcher(n.text).find() || SURE.matcher(n.description).find() || SURE.matcher(n.hint).find();
        for (Node n : nodes) {
            n.text = codes(n.text, keeper, sure);
            n.description = codes(n.description, keeper, sure);
            n.state = codes(n.state, keeper, sure);
            n.hint = codes(n.hint, keeper, sure);
            n.error = codes(n.error, keeper, sure);
        }
        if (!system) return;
        for (Node n : nodes) if (isNotification(n) && (n.parent == null || !inNotification(n.parent)) && empty(n, apps)) {
            Node first = place(n);
            (first == null ? n : first).text = CONTENT;
        }
    }

    static String codes(String s) { return codes(s, false, false); }

    /** `keeper`: the app is made for such codes. `sure`: the window speaks of one, so a number alone is one. */
    private static String codes(String s, boolean keeper, boolean sure) {
        if (s.length() < 4) return s;
        Matcher m = SHAPE.matcher(s);
        StringBuilder out = null;
        int done = 0;
        while (m.find()) {
            String before = s.substring(Math.max(0, m.start() - 80), m.start()), after = s.substring(m.end(), Math.min(s.length(), m.end() + 80));
            boolean alone = s.trim().equals(m.group());
            boolean is = keeper || alone && sure || SURE.matcher(before).find() || SURE.matcher(after).find()
                || !OTHER.matcher(before).find() && (BEFORE.matcher(before).find() || AFTER.matcher(after).find()
                    || m.group().length() > 4 && (BEFORE_FAR.matcher(before).find() || AFTER_FAR.matcher(after).find()));
            if (!is) continue;
            if (out == null) out = new StringBuilder(s.length());
            out.append(s, done, m.start()).append(CODE);
            done = m.end();
        }
        return out == null ? s : out.append(s, done, s.length()).toString();
    }

    private static boolean isNotification(Node n) {
        return n.id.equals("expandableNotificationRow") || n.parent != null && n.parent.id.equals("notification_stack_scroller") && !n.id.matches("(?i).*(footer|header|section|shelf|clear|manage|history).*");
    }

    private static boolean inNotification(Node n) {
        for (; n != null; n = n.parent) if (isNotification(n)) return true;
        return false;
    }

    /** Takes the words out of a notification. True when there were any. */
    private static boolean empty(Node n, Predicate<String> apps) {
        boolean had = false;
        n.hint = n.error = n.state = n.roleHint = "";
        if (n.id.matches("action\\d*")) {
            n.text = SHAPE.matcher(n.text).replaceAll(CODE);
            n.description = SHAPE.matcher(n.description).replaceAll(CODE);
        } else if (!n.id.matches("app_name_text|time|expand_button|veto")) {
            boolean text = !apps.test(n.text), description = !apps.test(n.description);
            had = !((text ? n.text : "") + (description ? n.description : "") + n.state).isBlank();
            if (text) n.text = "";
            if (description) n.description = "";
        }
        for (Node c : n.children) had |= empty(c, apps);
        return had;
    }

    /** Where words stood: the first text of the notification that is empty now. */
    private static Node place(Node n) {
        if (n.visible && n.className.endsWith("TextView") && n.text.isEmpty() && !n.isActionable()) return n;
        for (Node c : n.children) {
            Node found = place(c);
            if (found != null) return found;
        }
        return null;
    }
}
