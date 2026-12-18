package com.tvui.home;

import static com.tvui.home.Check.check;

import org.json.JSONArray;

public class PinListTest {
    public static void main(String[] a) throws Exception {
        String j = PinList.add(null, "https://www.ev01.net/home", "EV01");
        JSONArray p = new JSONArray(j);
        check(p.length() == 1 && p.getJSONObject(0).getString("url").equals("https://www.ev01.net/home"), "first pin");
        j = PinList.add(j, "https://example.org/", "");
        check(new JSONArray(j).getJSONObject(1).getString("title").equals("example.org"), "empty title falls back to site");
        j = PinList.add(j, "https://ev01.net/movies", "EV01 Movies");
        p = new JSONArray(j);
        check(p.length() == 2, "same site replaces, not duplicates");
        check(p.getJSONObject(0).getString("url").equals("https://ev01.net/movies"), "replaced pin keeps its place");
        j = PinList.remove(j, "https://ev01.net/movies");
        check(new JSONArray(j).length() == 1, "remove");
        check(PinList.add("not json", "https://x.com", "X").contains("x.com"), "broken store starts fresh");
        check(PinList.add(j, "about:blank", "nothing").equals(j), "non-web pages aren't pinned");
        Check.done();
    }
}
