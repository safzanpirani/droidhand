package dev.droidhand;

/** Why a step was not done. `sent` says whether the phone may have received something. */
final class Refusal extends Exception {
    final String code;
    final String hint;
    final boolean sent;

    Refusal(String code, String message) { this(code, message, null, false); }
    Refusal(String code, String message, String hint) { this(code, message, hint, false); }
    Refusal(String code, String message, String hint, boolean sent) {
        super(message);
        this.code = code;
        this.hint = hint;
        this.sent = sent;
    }
}
