package com.chris.shieldhome;

import java.text.SimpleDateFormat;
import java.util.*;

/** TVmaze + weather HTTP. URL cache. */
class NetData {
    final MainActivity a;
    static final String UA = "ShieldHome/6", IP_URL = "https://ipwho.is/",
            MET_URL = "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=%s&lon=%s", MET_UA = "SignatureTV/99 https://github.com/thisiischris/SignatureTV-Launcher";
    static final int CONNECT_MS = 6000, READ_MS = 8000;
    static final long LOC_TTL_MS = 24 * 3600 * 1000L;
    /** v118: the next HOURLY_COUNT hourly entries after the current one, "epochMillis:tempF:code:day;..." (MainActivity.showHourly). */
    static final String WX_HOURLY = "wx_hourly";
    static final int HOURLY_COUNT = 5;
    static final long HOUR_MS = 3600 * 1000L;
    final Map<String, String> httpCache = new java.util.concurrent.ConcurrentHashMap<>();
    static final String[][] WEB_APPS = {{"Netflix","com.netflix.ninja"},{"Hulu","com.hulu.livingroomplus"},{"Disney+","com.disney.disneyplus"},{"Prime Video","com.amazon.amazonvideo.livingroom"},{"Amazon","com.amazon.amazonvideo.livingroom"},{"HBO Max","com.wbd.stream"},{"Max","com.wbd.stream"},{"Crunchyroll","com.crunchyroll.crunchyroid"},{"STARZ","com.bydeluxe.d3.android.program.starz"},{"Starz","com.bydeluxe.d3.android.program.starz"},{"Paramount+","com.cbs.ott"},{"Peacock","com.peacocktv.peacockandroid"},{"Apple TV+","com.apple.atve.androidtv.appletv"}};

    NetData(MainActivity a) { this.a = a; }

    String webPkg(String net) {
        if (net == null) return null;
        for (String[] w : WEB_APPS)
            if (net.equalsIgnoreCase(w[0])) {
                String pk = w[1];
                if (pk.startsWith("com.amazon") && !a.installed(pk) && a.installed(pk + ".nvidia")) pk = pk + ".nvidia";
                return a.installed(pk) ? pk : null;
            }
        return null;
    }

    void loadWhatsNew() {
        String cached = a.prefs().getString("wn_json", null);
        long at = a.prefs().getLong("wn_at", 0);
        if (cached != null && System.currentTimeMillis() - at < 6 * 3600 * 1000L) { a.hero.useWhatsNew(cached); return; }
        final int g = a.dataGen;
        a.pool.execute(() -> {
            String js = null;
            try { js = fetchWhatsNew(); } catch (Exception e) { android.util.Log.w("ShieldHome", "whatsnew " + e); }
            final String fj = js != null ? js : cached;
            if (js != null) a.prefs().edit().putString("wn_json", js).putLong("wn_at", System.currentTimeMillis()).apply();
            a.h.post(() -> { if (g == a.dataGen) a.hero.useWhatsNew(fj); });
        });
    }

    String httpGet(String url) throws Exception {
        String hit = httpCache.get(url);
        if (hit != null) return hit;
        String s = read(open(url, UA));
        httpCache.put(url, s);
        return s;
    }

    static java.net.HttpURLConnection open(String url, String ua) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        c.setConnectTimeout(CONNECT_MS);
        c.setReadTimeout(READ_MS);
        c.setRequestProperty("User-Agent", ua);
        return c;
    }

    static final int GZIP_MAGIC_0 = 0x1f, GZIP_MAGIC_1 = 0x8b;

    /** Body as UTF-8; gunzips only when the bytes start with the gzip magic, since some stacks decompress transparently yet still report Content-Encoding: gzip. */
    static String read(java.net.HttpURLConnection c) throws Exception {
        byte[] body;
        try (java.io.InputStream in = c.getInputStream()) { body = drain(in); }
        if (body.length >= 2 && (body[0] & 0xff) == GZIP_MAGIC_0 && (body[1] & 0xff) == GZIP_MAGIC_1)
            try (java.io.InputStream in = new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(body))) { body = drain(in); }
        return new String(body, "UTF-8");
    }

    static byte[] drain(java.io.InputStream in) throws java.io.IOException { return drain(in, Integer.MAX_VALUE); }

    /** All bytes, or an IOException once more than max arrive (Backup reads user-picked files). */
    static byte[] drain(java.io.InputStream in, int max) throws java.io.IOException {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) {
            bo.write(b, 0, n);
            if (bo.size() > max) throw new java.io.IOException("over " + max + " bytes");
        }
        return bo.toByteArray();
    }

    String fetchWhatsNew() throws Exception {
        SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        Map<String, List<org.json.JSONObject>> byPkg = new LinkedHashMap<>();
        Set<Integer> seen = new HashSet<>();
        long now = System.currentTimeMillis();
        for (int dd : new int[]{0, 1, -1, 2, 3, -2}) {
            String day = df.format(new Date(now + dd * 86400000L));
            org.json.JSONArray arr1 = new org.json.JSONArray(httpGet("https://api.tvmaze.com/schedule/web?date=" + day + "&country=US"));
            org.json.JSONArray arr2 = new org.json.JSONArray(httpGet("https://api.tvmaze.com/schedule/web?date=" + day));
            for (org.json.JSONArray arr : new org.json.JSONArray[]{arr1, arr2})
                for (int i = 0; i < arr.length(); i++) {
                    org.json.JSONObject ep = arr.getJSONObject(i);
                    org.json.JSONObject sh = ep.optJSONObject("_embedded");
                    if (sh == null) continue;
                    sh = sh.optJSONObject("show");
                    if (sh == null) continue;
                    org.json.JSONObject wc = sh.optJSONObject("webChannel");
                    String pkg = webPkg(wc == null ? null : wc.optString("name"));
                    if (pkg == null || !seen.add(sh.optInt("id"))) continue;
                    String lang = sh.optString("language", "");
                    if (!lang.isEmpty() && !"English".equals(lang)) continue;
                    org.json.JSONObject o = new org.json.JSONObject();
                    o.put("pkg", pkg).put("net", wc.optString("name")).put("show", sh.optString("name")).put("id", sh.optInt("id")).put("season", ep.optInt("season")).put("num", ep.optInt("number")).put("date", ep.optString("airdate")).put("dd", dd)
                            .put("summary", android.text.Html.fromHtml(sh.optString("summary", ""), 0).toString().trim())
                            .put("weight", sh.optJSONObject("rating") != null && !sh.getJSONObject("rating").isNull("average") ? sh.getJSONObject("rating").optDouble("average", 0) : 0)
                            .put("img", sh.optJSONObject("image") != null ? sh.getJSONObject("image").optString("original") : "");
                    if (!byPkg.containsKey(pkg)) byPkg.put(pkg, new ArrayList<>());
                    byPkg.get(pkg).add(o);
                }
            int total = 0;
            for (List<org.json.JSONObject> l : byPkg.values()) total += l.size();
            if (total >= 40) break;
        }
        for (List<org.json.JSONObject> l : byPkg.values())
            Collections.sort(l, (x, y) -> Double.compare(y.optDouble("weight"), x.optDouble("weight")));
        List<org.json.JSONObject> pick = new ArrayList<>();
        for (int r = 0; r < 4 && pick.size() < 10; r++)
            for (List<org.json.JSONObject> l : byPkg.values())
                if (l.size() > r && pick.size() < 10) pick.add(l.get(r));
        org.json.JSONArray out = new org.json.JSONArray();
        for (org.json.JSONObject o : pick) {
            try {
                org.json.JSONArray im = new org.json.JSONArray(httpGet("https://api.tvmaze.com/shows/" + o.getInt("id") + "/images"));
                String best = null;
                int bw = 0;
                for (int i = 0; i < im.length(); i++) {
                    org.json.JSONObject x = im.getJSONObject(i);
                    if (!"background".equals(x.optString("type"))) continue;
                    org.json.JSONObject res = x.optJSONObject("resolutions");
                    org.json.JSONObject org1 = res == null ? null : res.optJSONObject("original");
                    if (org1 == null) continue;
                    int w = org1.optInt("width");
                    if (w > bw && w <= 3000) { bw = w; best = org1.optString("url"); }
                }
                if (best != null) o.put("img", best);
            } catch (Exception e) {}
            out.put(o);
        }
        android.util.Log.i("ShieldHome", "whatsnew items=" + out.length() + " apps=" + byPkg.keySet());
        return out.toString();
    }

    void fetchWeather() {
        final int g = a.dataGen;
        a.pool.execute(() -> {
            try {
                android.content.SharedPreferences p = a.prefs();
                String lat = p.getString("wx_lat", null), lon = p.getString("wx_lon", null), city = p.getString("wx_city", "");
                if (lat == null || System.currentTimeMillis() - p.getLong("wx_loc_at", 0) > LOC_TTL_MS) {
                    try {
                        org.json.JSONObject j = new org.json.JSONObject(read(open(IP_URL, UA)));
                        if (!j.optBoolean("success", true)) throw new java.io.IOException("ipwho " + j.optString("message"));
                        lat = String.format(Locale.US, "%.4f", j.getDouble("latitude"));
                        lon = String.format(Locale.US, "%.4f", j.getDouble("longitude"));
                        city = j.optString("city", "");
                        p.edit().putString("wx_lat", lat).putString("wx_lon", lon).putLong("wx_loc_at", System.currentTimeMillis()).apply();
                    } catch (Exception e) { if (lat == null) throw e; android.util.Log.w("ShieldHome", "location " + e); }
                }
                org.json.JSONArray ts = new org.json.JSONObject(metForecast(lat, lon)).getJSONObject("properties").getJSONArray("timeseries");
                SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
                iso.setTimeZone(TimeZone.getTimeZone("UTC"));
                String now = iso.format(new Date());
                int cur = 0;
                while (cur + 1 < ts.length() && ts.getJSONObject(cur + 1).getString("time").compareTo(now) <= 0) cur++;
                org.json.JSONObject d = ts.getJSONObject(cur).getJSONObject("data");
                String sym = symbol(d, "next_1_hours", "next_6_hours", "next_12_hours");
                int code = code(sym);
                // Entries after cur start in the future; MET turns 6-hourly after about 2 days, so stop at the first gap over an hour.
                StringBuilder hourly = new StringBuilder();
                long prev = iso.parse(ts.getJSONObject(cur).getString("time")).getTime();
                for (int i = cur + 1, n = 0; i < ts.length() && n < HOURLY_COUNT; i++, n++) {
                    org.json.JSONObject e = ts.getJSONObject(i), ed = e.getJSONObject("data");
                    long t = iso.parse(e.getString("time")).getTime();
                    String hs = symbol(ed, "next_1_hours");
                    if (t - prev > HOUR_MS || hs.isEmpty()) break;
                    prev = t;
                    if (hourly.length() > 0) hourly.append(';');
                    hourly.append(t).append(':').append(fahrenheit(ed)).append(':').append(code(hs)).append(':').append(day(hs));
                }
                p.edit().putInt("wx_t", fahrenheit(d)).putInt("wx_code", code).putInt("wx_day", day(sym)).putString(WX_HOURLY, hourly.toString()).putString("wx_city", city).putLong("wx_at", System.currentTimeMillis()).apply();
                android.util.Log.i("ShieldHome", "weather ok code=" + code + " sym=" + sym);
                a.h.post(() -> { if (g == a.dataGen) a.showWeather(); });
            } catch (Exception e) { android.util.Log.w("ShieldHome", "weather " + e); }
        });
    }

    /** MET Locationforecast body, honouring Expires / If-Modified-Since; falls back to the cached body (same coordinates) on any failure. */
    String metForecast(String lat, String lon) throws Exception {
        android.content.SharedPreferences p = a.prefs();
        String ll = lat + "," + lon, body = ll.equals(p.getString("met_ll", null)) ? p.getString("met_body", null) : null, lm = p.getString("met_lm", null);
        if (body != null && System.currentTimeMillis() < p.getLong("met_exp", 0)) return body;
        java.net.HttpURLConnection c = null;
        try {
            c = open(String.format(Locale.US, MET_URL, lat, lon), MET_UA);
            c.setRequestProperty("Accept-Encoding", "gzip");
            if (body != null && lm != null) c.setRequestProperty("If-Modified-Since", lm);
            int code = c.getResponseCode();
            if (code == 203) android.util.Log.w("ShieldHome", "met 203: deprecated product version");
            if (code == 200 || code == 203 || (code == 304 && body != null)) {
                if (code != 304) body = read(c);
                String nlm = c.getHeaderField("Last-Modified");
                p.edit().putString("met_ll", ll).putString("met_body", body).putLong("met_exp", c.getHeaderFieldDate("Expires", 0))
                        .putString("met_lm", nlm != null ? nlm : code == 304 ? lm : null).apply();
                return body;
            }
            android.util.Log.w("ShieldHome", "met http " + code);
        } catch (Exception e) { android.util.Log.w("ShieldHome", "met " + e); }
        finally { if (c != null) c.disconnect(); }
        if (body == null) throw new java.io.IOException("met unavailable");
        return body;
    }

    /** symbol_code of the first period in keys that has one (e.g. next_1_hours), or "". */
    static String symbol(org.json.JSONObject d, String... keys) throws org.json.JSONException {
        for (String k : keys) {
            org.json.JSONObject s = d.optJSONObject(k);
            s = s == null ? null : s.optJSONObject("summary");
            if (s != null && s.has("symbol_code")) return s.getString("symbol_code");
        }
        return "";
    }
    static int code(String sym) { int us = sym.indexOf('_'); return wmo(us < 0 ? sym : sym.substring(0, us)); }
    static int day(String sym) { return sym.endsWith("_night") ? 0 : 1; }
    /** Entry air temperature in °F (wx_t and wx_hourly are stored in °F). */
    static int fahrenheit(org.json.JSONObject d) throws org.json.JSONException { return (int) Math.round(d.getJSONObject("instant").getJSONObject("details").getDouble("air_temperature") * 9 / 5 + 32); }

    /** MET symbol_code (suffix stripped) to the WMO code MainActivity.wxIcon maps to an icon. */
    static int wmo(String s) {
        if (s.contains("thunder")) return 95;
        if (s.contains("sleet")) return 66;
        if (s.contains("snowshowers")) return 85;
        if (s.contains("snow")) return 73;
        if (s.contains("rainshowers")) return 80;
        switch (s) {
            case "clearsky": return 0;
            case "fair": return 1;
            case "partlycloudy": return 2;
            case "fog": return 45;
            case "lightrain": return 61;
            case "rain": return 63;
            case "heavyrain": return 65;
            default: return 3;
        }
    }
}
