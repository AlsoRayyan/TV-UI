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

    private String grantSite, confirmLink;
    private long confirmAt, confirmSiteAt;
    private String confirmSite;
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
        if (site != null) redirectUntil = now + GRACE_MS; // the chosen address may redirect elsewhere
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

    /**
     * True if a new-window link the user tapped (link null: not a link) should
     * open in the page. Another site's link needs a second OK on the same link
     * within 5 s, since see-through ad links over players are the usual pop-under.
     */
    boolean allowNewWindowLink(String from, String link, long now) {
        if (link == null) return false;
        if (Sites.site(from) == null || Sites.same(from, link)) return true;
        boolean again = link.equals(confirmLink) && now - confirmAt <= NOTE_MS;
        confirmLink = again ? null : link;
        confirmAt = now;
        return again;
    }

    /**
     * A jump to another site that a page's script made after the user pressed
     * OK (not on a real link). The first is held; pressing OK again and landing
     * on the same site within 5 s lets it through. Ad jumps change site each time.
     */
    boolean confirmMain(String to, long now) {
        String site = Sites.site(to);
        if (site == null) return false;
        boolean again = site.equals(confirmSite) && now - confirmSiteAt <= NOTE_MS;
        confirmSite = again ? null : site;
        confirmSiteAt = now;
        if (again) redirectUntil = now + GRACE_MS;
        return again;
    }

    /** True when it's time to show "Blocked a pop-up" again. */
    boolean noteDue(long now) {
        if (now - lastNote < NOTE_MS) return false;
        lastNote = now;
        return true;
    }
}
