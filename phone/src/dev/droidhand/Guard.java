package dev.droidhand;

import java.util.function.BooleanSupplier;

/** Asked before anything is sent. A request can wait behind another one; its deadline starts before it joins the queue. */
final class Guard {
    private final long deadline;
    private final BooleanSupplier gone;
    private long since;

    Guard(long deadline, long since, BooleanSupplier gone) {
        this.deadline = deadline;
        this.since = since;
        this.gone = gone;
    }

    void begin(long now) { since = now; }

    void check(long elapsed, long lastTouch) throws Refusal {
        if (gone.getAsBoolean()) throw new Refusal("caller_gone", "whoever asked for this has gone");
        if (elapsed >= deadline) throw new Refusal("deadline", "the request expired", "look again before continuing");
        if (lastTouch >= 0 && lastTouch >= since) throw new Refusal("human_interrupted", "the person is using the phone", "go on when they are done");
    }

    static boolean permissionController(String app, String resolved) {
        return !app.isEmpty() && (app.endsWith(".permissioncontroller") || app.equals(resolved));
    }

    /**
     * Whether Android asks for a permission. `front` is the package of the window with the focus, `app` and `page` are what Android has on top.
     * While focus moves they may disagree, and either warning counts. Settings' own page "Security & privacy", which Android 14 keeps in
     * the package that asks, asks nothing: there `question` looks whether the window in front is a question all the same.
     */
    static boolean asks(String front, String app, String page, String resolved, BooleanSupplier question) {
        boolean own = permissionController(app, resolved);
        if (own && page.contains(".safetycenter.")) return question.getAsBoolean();
        return own || permissionController(front, resolved) || page.contains("GrantPermissions");
    }

    static boolean decline(String id) {
        return id.equals("permission_deny_button") || id.equals("permission_deny_and_dont_ask_again_button") || id.equals("permission_no_upgrade_button");
    }

    /** `asking` is whether Android's own question about a permission is in front. */
    static void screen(boolean locked, boolean asking) throws Refusal {
        if (locked) throw new Refusal("locked", "the phone is locked", "its owner has to unlock it");
        if (asking) throw new Refusal("permission_dialog", "the phone asks its owner for a permission", "they answer it; droidhand can only decline it or go back");
    }

    /** `unwatched` is why the owner's touches are not noticed, or null. */
    static void touches(String unwatched, boolean nobody) throws Refusal {
        if (unwatched != null && !nobody) throw new Refusal("touches_not_watched", "droidhand cannot notice when somebody touches this phone (" + unwatched + ")", "say nobody_is_there if nobody can be using it");
    }
}
