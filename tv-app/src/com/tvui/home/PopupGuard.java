package com.tvui.home;

/**
 * Decides which page changes the browser lets through, so streaming sites
 * can't throw pop-ups or send the page to an ad site.
 *
 * Within the same site everything is allowed. Moving to another site is
 * allowed only when the user typed it, tapped a real link to it (for 3 s
 * after the tap), or it is a server redirect within 3 s of an allowed
 * change. New windows open only for a tapped link.
 */
final class PopupGuard {
    static final long GRACE_MS = 3000, NOTE_MS = 5000;

    private String grantSite;
    private long grantUntil = -1, redirectUntil = -1, lastNote = Long.MIN_VALUE / 2;

    /** The user typed this address (or a bare domain) in the address bar. */
    void typed(String url, long now) {
        String u = url == null ? "" : url.trim();
        if (!u.matches("(?i)^https?://.*")) u = "https://" + u;
        grant(Sites.site(u), now);
    }

    /** The user pressed OK; linkUrl is the link under the pointer, or null when it wasn't on a link. */
    void tapped(String linkUrl, long now) {
        if (linkUrl != null) grant(Sites.site(linkUrl), now);
    }

    private void grant(String site, long now) {
        grantSite = site;
        grantUntil = site == null ? -1 : now + GRACE_MS;
    }

    /** True if the page may go from `from` to `to`. */
    boolean allowMain(String from, String to, boolean serverRedirect, long now) {
        boolean ok;
        if (from == null || Sites.site(from) == null || Sites.same(from, to)) ok = true;
        else if (grantSite != null && now <= grantUntil && grantSite.equals(Sites.site(to))) { ok = true; grantSite = null; }
        else ok = serverRedirect && now <= redirectUntil;
        if (ok) redirectUntil = now + GRACE_MS;
        return ok;
    }

    /** True if a request for a new window should open (in the same page). */
    boolean allowNewWindow(boolean userTappedLink) { return userTappedLink; }

    /** True when it's time to show "Blocked a pop-up" again. */
    boolean noteDue(long now) {
        if (now - lastNote < NOTE_MS) return false;
        lastNote = now;
        return true;
    }
}
