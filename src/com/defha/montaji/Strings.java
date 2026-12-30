package com.defha.montaji;

/** UI strings are Arabic-first; t() is the single funnel so an
 *  English table can be added later without touching callers. */
public final class Strings {
    private Strings() {}
    public static String t(String arabic) { return arabic; }
}
