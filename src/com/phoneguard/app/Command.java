package com.phoneguard.app;

import java.util.Locale;

/** A command is FIND plus the PIN or code. Capitals, spaces and punctuation are ignored. */
final class Command {
    static String clean(CharSequence s) {
        return s == null ? "" : s.toString().replaceAll("[^\\p{L}\\p{Nd}]", "").toLowerCase(Locale.ROOT);
    }

    static final int MIN = 4;

    /** Numbers only, letters only or a mix, any length from 4. Guard limits wrong guesses. */
    static boolean valid(String code) { return clean(code).length() >= MIN; }

    /** Long codes with letters also work without FIND. A bare PIN does not: ordinary texts contain numbers. */
    private static boolean distinctive(String c) { return c.length() >= 8 && !c.matches("\\p{Nd}+"); }

    static boolean matches(CharSequence body, String code) {
        if (!valid(code)) return false;
        String b = clean(body), c = clean(code);
        return b.equals("find" + c) || b.equals("lock" + c) || (distinctive(c) && b.equals(c));
    }

    /** STOP plus the code ends live updates. */
    static boolean stops(CharSequence body, String code) {
        return valid(code) && clean(body).equals("stop" + clean(code));
    }

    /** UNLOCK plus the code ends freeze mode. */
    static boolean unlocks(CharSequence body, String code) {
        return valid(code) && clean(body).equals("unlock" + clean(code));
    }

    /** True when a notification title is a phone number rather than a contact name. */
    static boolean isNumber(String s) {
        return s != null && s.replaceAll("[^0-9]", "").length() >= 7
                && s.replaceAll("[\\p{Cf}\\s()+.0-9-]", "").isEmpty();
    }

    /** Ignores repeats of one message (SMS plus its notification, or a re-posted notification).
     * Up to a day old is fine: a phone that was offline must still lock when it comes back. */
    static boolean isNew(long messageTime, long lastRun, long now) {
        return messageTime - lastRun >= 15000 && now - messageTime < 86400000L;
    }
}
