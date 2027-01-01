package com.phoneguard.app;

public class CommandTest {
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    public static void main(String[] a) {
        String c = "Tiger4821";
        for (String ok : new String[]{"FIND Tiger4821", "find tiger4821", "FINDTIGER4821", "Find  Tiger 4821.",
                "tiger4821", " TIGER-4821 \n", "FIND: \u201cTiger4821\u201d"}) check(Command.matches(ok, c));
        for (String no : new String[]{"FIND tiger4822", "FIND", "", "please find tiger4821", "tiger482"})
            check(!Command.matches(no, c));
        for (String pin : new String[]{"4821", "123456", "98765432109876"}) check(Command.matches("LOCK " + pin, pin) && Command.matches("lock"+pin, pin) && Command.matches("FIND " + pin, pin)
                && Command.matches("find" + pin, pin) && !Command.matches(pin, pin) && Command.stops("stop " + pin, pin));
        for (String pin2 : new String[]{"4821","purpletiger"}) { check(Command.unlocks("unlock " + pin2, pin2) && Command.unlocks("UNLOCK"+pin2, pin2) && !Command.unlocks("find " + pin2, pin2) && !Command.matches("unlock " + pin2, pin2)); }
        check(!Command.matches("FIND 482", "4821") && !Command.matches("FIND 48210", "4821") && !Command.valid("123"));
        check(!Command.matches("", "") && !Command.matches(null, c));
        check(Command.isNumber("(555) 123-4567") && Command.isNumber("\u202a+1 555-123-4567\u202c"));
        check(!Command.isNumber("Mom") && !Command.isNumber("Mom 5551234567"));
        long t = 10000000L;
        check(Command.isNew(t, 0, t));
        check(!Command.isNew(t, t, t + 5000) && Command.stops("stop tiger 4821", c) && !Command.stops("find tiger4821", c) && !Command.matches("stop tiger4821", c));       // same message seen twice
        check(!Command.isNew(t, t - 100, t + 90000)); // re-posted later
        check(Command.isNew(t + 61000, t, t + 61000));
        check(Command.isNew(t, 0, t + 3600000) && !Command.isNew(t, 0, t + 90000000));      // stale
        System.out.println("command tests passed");
    }
}
