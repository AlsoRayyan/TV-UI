package com.tvui.home;

/** The tests' one assertion: prints what failed and remembers it for the exit code. */
final class Check {
    static int failed;
    static void check(boolean ok, String what) { if (!ok) { failed++; System.out.println("  failed: " + what); } }
    static void done() { if (failed > 0) System.exit(1); }
}
