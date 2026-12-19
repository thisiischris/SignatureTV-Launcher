package com.chris.shieldhome;

import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.media.tv.TvContract;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import java.text.SimpleDateFormat;
import java.util.*;

/** Dev builds only (BuildFlags.DEV): the Pluto TV Live TV row, restored from v129. A Home Tab whose source is LauncherSettings.SRC_LIVE shows it.
 *  Release builds never construct this class, so R8 drops it from the Play build. */
class LiveTv {
    static final String PLUTO="tv.pluto.android", LABEL="Live TV";
    final MainActivity a; final CardsController c;
    LiveTv(MainActivity a, CardsController c){ this.a=a; this.c=c; }

    boolean available(){ return a.installed(PLUTO); }

    // ---------- TV provider data (read on the data worker in MainActivity.kickData) ----------
    volatile Map<String,Long> idsCache=new HashMap<>();
    /** Pluto's latest unfinished watch-next row {pkg, caption, thumb, intent, progress}, or null. */
    volatile Object[] resume;
    void queryProvider(){ idsCache=queryIds(); resume=queryResume(); }
    Map<String,Long> queryIds(){
        Map<String,Long> ids=new HashMap<>();
        try (Cursor cur=a.getContentResolver().query(TvContract.Channels.CONTENT_URI, null, null, null, null)){
            while (cur!=null && cur.moveToNext()){ if (!PLUTO.equals(TvData.s(cur,"package_name"))) continue; String nm=TvData.s(cur,"display_name"); if (nm!=null) ids.put(nm, TvData.l(cur,"_id")); }
        } catch (Exception e){ android.util.Log.w("ShieldHome","live channels "+e); }
        return ids;
    }
    Object[] queryResume(){
        try (Cursor cur=a.getContentResolver().query(TvContract.WatchNextPrograms.CONTENT_URI, null, null, null, TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS+" DESC")){
            while (cur!=null && cur.moveToNext()){
                if (!PLUTO.equals(TvData.s(cur,"package_name"))) continue;
                int type=(int)TvData.l(cur,"watch_next_type");
                if ((type!=TvData.WN_CONTINUE && type!=TvData.WN_NEXT) || TvData.finished(TvData.l(cur,"last_playback_position_millis"), TvData.l(cur,"duration_millis"))) continue;
                Object[] o=a.tv.prog(cur, true);
                if (o!=null && o[2]!=null) return o;
            }
        } catch (Exception e){ android.util.Log.w("ShieldHome","live resume "+e); }
        return null;
    }

    // ---------- Row ----------
    List<Object[]> caps=new ArrayList<>(); Map<String,String> now=new HashMap<>(), art=new HashMap<>(), logo=new HashMap<>(); final Map<String,long[]> span=new HashMap<>();
    final Map<String,String> slug=new java.util.concurrent.ConcurrentHashMap<>(); long guideAt=0;
    List<View> cache;

    /** Shows the Live TV row in the card row (called by CardsController.refreshCards on the Live TV tab). */
    void load(){
        c.cardsBindSig="L|";
        if (warming) finishWarm();
        if (cache!=null && !cache.isEmpty()){ showCache(); fillNow(); return; }
        a.cardRow.removeAllViews();
        a.cardRow.setPadding(0,0,(CardsController.VISIBLE_CARDS-1)*(a.p(CardsController.CARD_W)+a.p(CardsController.CARD_GAP)),0);
        if (a.cardScroll!=null) a.cardScroll.scrollTo(0,0);
        build(true);
    }
    void build(boolean attach){
        cache=new ArrayList<>(); caps.clear();
        if (!available()) return;
        put(appTile(), attach);
        put(resumeTile(), attach);
        int n=0; for (String[] p: picks()){ if (n++>=MAX_CHANNELS) break; put(channelTile(p[0], p[1], true), attach); }
        fillNow();
    }
    void put(View v, boolean attach){ cache.add(v); if (attach) c.addCard(v, cache.size()-1); }
    void showCache(){
        if (a.cardRow.getChildCount()==cache.size() && a.cardRow.getChildCount()>0 && a.cardRow.getChildAt(0)==cache.get(0)){ applyNow(); return; }
        a.cardRow.removeAllViews();
        int i=0; for (View v: cache){ if (v.getParent()!=null) ((ViewGroup)v.getParent()).removeView(v); c.addCard(v, i++); }
        applyNow();
    }
    void openApp(){ c.startSafe(intent(null), PLUTO); }

    // ---------- Pluto guide ----------
    // Pluto doesn't publish programs to TvContract, so read what's on now from Pluto's public guide.
    static final long GUIDE_FRESH_MS=10*60000L, GUIDE_RETRY_MS=60000L, GUIDE_OVERSIZE_RETRY_MS=6*60*60000L; static final int GUIDE_MAX_BYTES=16<<20;
    boolean busy; long triedAt; // main thread only
    void fillNow(){
        long t=System.currentTimeMillis();
        if (t-guideAt<GUIDE_FRESH_MS && !now.isEmpty()){ applyNow(); return; }
        if (busy || t-triedAt<GUIDE_RETRY_MS) return;
        busy=true; triedAt=t;
        a.pool.execute(()->{ java.net.HttpURLConnection con=null; try {
            SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US); f.setTimeZone(TimeZone.getTimeZone("UTC"));
            long ms=System.currentTimeMillis();
            con=(java.net.HttpURLConnection)new java.net.URL("https://api.pluto.tv/v2/channels?start="+f.format(new Date(ms))+"&stop="+f.format(new Date(ms+60000))).openConnection();
            con.setConnectTimeout(6000); con.setReadTimeout(20000);
            java.io.InputStream in=con.getInputStream(); java.io.ByteArrayOutputStream bo=new java.io.ByteArrayOutputStream(); byte[] buf=new byte[65536]; int r;
            while ((r=in.read(buf))>0){ bo.write(buf,0,r); if (bo.size()>GUIDE_MAX_BYTES){ a.h.post(()->triedAt=System.currentTimeMillis()+GUIDE_OVERSIZE_RETRY_MS-GUIDE_RETRY_MS); throw new java.io.IOException("guide over "+GUIDE_MAX_BYTES+" bytes"); } }
            in.close();
            org.json.JSONArray channels=new org.json.JSONArray(bo.toString("UTF-8"));
            final Map<String,String> m=new HashMap<>(), arts=new HashMap<>(), logos=new HashMap<>(); final Map<String,long[]> spans=new HashMap<>();
            Set<String> ban=new HashSet<>(); Map<String,Integer> shared=new HashMap<>();
            for (int i=0;i<channels.length();i++){ org.json.JSONObject ch=channels.optJSONObject(i); if (ch==null) continue;
                addBan(ban, ch.optJSONObject("featuredImage")); addBan(ban, ch.optJSONObject("logo")); addBan(ban, ch.optJSONObject("thumbnail")); addBan(ban, ch.optJSONObject("tile"));
                String lg=jsonPath(ch.optJSONObject("colorLogoPNG")); if (lg==null) lg=jsonPath(ch.optJSONObject("logo"));
                if (lg!=null) logos.put(ch.optString("name"), lg);
                org.json.JSONArray tl=ch.optJSONArray("timelines"); org.json.JSONObject t0=tl==null?null:tl.optJSONObject(0);
                if (t0!=null){ String first=guideArt(t0, ban); if (first!=null){ String b=bareUrl(first); shared.put(b, (shared.containsKey(b)?shared.get(b):0)+1); } }
            }
            for (Map.Entry<String,Integer> e: shared.entrySet()) if (e.getValue()>=4) ban.add(e.getKey()); // art shared by 4+ channels is a placeholder
            final List<String[]> picked=pickChannels(channels);
            for (int i=0;i<channels.length();i++){ org.json.JSONObject ch=channels.optJSONObject(i); if (ch==null) continue;
                org.json.JSONArray tl=ch.optJSONArray("timelines"); org.json.JSONObject t0=tl==null?null:tl.optJSONObject(0);
                if (t0!=null){ m.put(ch.optString("name"), t0.optString("title")); long[] se={guideTime(f, t0.optString("start")), guideTime(f, t0.optString("stop"))}; if (se[0]>0 && se[1]>se[0]) spans.put(ch.optString("name"), se); String img=guideArt(t0, ban); if (img!=null) arts.put(ch.optString("name"), img); }
                String sl=ch.optString("slug",null); if (sl!=null) slug.put(ch.optString("name"), sl); }
            android.util.Log.i("ShieldHome","live guide: "+m.size()+" channels art="+arts.size()+" logos="+logos.size());
            a.h.post(()->{ tifArt.clear(); tifAsked.clear(); now.clear(); now.putAll(m); art.clear(); art.putAll(arts); logo.clear(); logo.putAll(logos); span.clear(); span.putAll(spans); guideAt=System.currentTimeMillis(); applyNow(); setPicks(picked); });
        } catch (Exception e){ android.util.Log.w("ShieldHome","live guide "+e); }
        finally { if (con!=null) con.disconnect(); a.h.post(()->busy=false); } });
    }
    static long guideTime(SimpleDateFormat f, String iso){
        if (iso==null || iso.isEmpty()) return 0;
        try { return f.parse(iso.replaceAll("\\.\\d+Z$", "Z")).getTime(); } catch (Exception e){ return 0; }
    }
    /** How far now is through the current show, 0..1, or -1 if the guide gave no times. */
    float progress(String nm){
        long[] se=span.get(nm); if (se==null) return -1f;
        return Math.max(0f, Math.min(1f, (System.currentTimeMillis()-se[0])/(float)(se[1]-se[0])));
    }
    static String guideArt(org.json.JSONObject t0, Set<String> ban){
        org.json.JSONObject ep=t0.optJSONObject("episode"); if (ep==null) return null;
        org.json.JSONObject se=ep.optJSONObject("series");
        String[] cand={ jsonPath(ep.optJSONObject("poster16_9")), jsonPath(ep.optJSONObject("thumbnail")),
            se==null?null:jsonPath(se.optJSONObject("tile")), se==null?null:jsonPath(se.optJSONObject("featuredImage")), jsonPath(ep.optJSONObject("featuredImage")) };
        for (String u: cand) if (!genericArt(u, ban)) return u;
        return null;
    }
    static void addBan(Set<String> ban, org.json.JSONObject o){ String u=jsonPath(o); if (u!=null){ ban.add(u); ban.add(bareUrl(u)); } }
    static String bareUrl(String u){ if (u==null) return ""; int q=u.indexOf('?'); return q<0?u:u.substring(0,q); }
    static boolean genericArt(String u, Set<String> ban){
        if (u==null || u.isEmpty()) return true;
        String s=u.toLowerCase(Locale.US);
        if (s.contains("default") || s.contains("placeholder") || s.contains("/channels/")) return true;
        return ban!=null && (ban.contains(u) || ban.contains(bareUrl(s)) || ban.contains(bareUrl(u)));
    }
    static String jsonPath(org.json.JSONObject o){ if (o==null) return null; String p=o.optString("path",""); return p.isEmpty()?null:p; }

    // ---------- Channel mix ----------
    static final int MAX_CHANNELS=20;
    /** Guide categories in row order; channels are picked round-robin, one per category per pass. */
    static final String[] CATEGORIES={"News + Opinion","Sports","Movies","Comedy","Kids","Reality","Drama","True Crime","Classic TV","Home + Food",
        "Sci-Fi","Animals + Nature","History + Science","Entertainment","Competition Reality","Daytime + Game Shows","Westerns","Anime","Music Videos"};
    /** Shown until the first guide fetch picks the mix (slug, name). */
    static final String[][] DEFAULTS={{"cnn-headlines","CNN Headlines"},{"nbc-news-now","NBC News NOW"},{"abc-news-live","ABC News Live"},{"cbs-news","CBS News 24/7"}};
    /** Internal test feeds sit in real categories; skip names ending in "test" or "test N". */
    static final java.util.regex.Pattern TEST_MARK=java.util.regex.Pattern.compile("\\btest\\s*\\d*$", java.util.regex.Pattern.CASE_INSENSITIVE);
    static final String PREF_PICKS="live_picks", PICK_ROW="\n", PICK_COL="\t";
    List<String[]> picks(){
        List<String[]> out=new ArrayList<>();
        for (String ln: a.prefs().getString(PREF_PICKS, "").split(PICK_ROW)){ String[] f=ln.split(PICK_COL); if (f.length==2) out.add(f); }
        if (out.isEmpty()) Collections.addAll(out, DEFAULTS);
        return out;
    }
    static List<String[]> pickChannels(org.json.JSONArray channels){
        Map<String,List<org.json.JSONObject>> byCat=new HashMap<>();
        for (int i=0;i<channels.length();i++){ org.json.JSONObject ch=channels.optJSONObject(i); if (ch==null || ch.optString("slug").isEmpty() || TEST_MARK.matcher(ch.optString("name")).find()) continue;
            byCat.computeIfAbsent(ch.optString("category"), k->new ArrayList<>()).add(ch); }
        for (List<org.json.JSONObject> l: byCat.values()) l.sort((x,y)->Integer.compare(x.optInt("number",Integer.MAX_VALUE), y.optInt("number",Integer.MAX_VALUE)));
        List<String[]> out=new ArrayList<>();
        for (int pass=0; out.size()<MAX_CHANNELS; pass++){ boolean any=false;
            for (String cat: CATEGORIES){ List<org.json.JSONObject> l=byCat.get(cat); if (l==null || l.size()<=pass) continue; any=true;
                org.json.JSONObject ch=l.get(pass); out.add(new String[]{ch.optString("slug"), ch.optString("name")}); if (out.size()>=MAX_CHANNELS) break; }
            if (!any) break; }
        return out;
    }
    /** New mix from the guide: remember it and rebuild now unless the user is in the row (then it shows next time). */
    void setPicks(List<String[]> picked){
        if (picked.isEmpty()) return;
        StringBuilder b=new StringBuilder(); for (String[] p: picked){ if (b.length()>0) b.append(PICK_ROW); b.append(p[0]).append(PICK_COL).append(p[1]); }
        if (b.toString().equals(a.prefs().getString(PREF_PICKS, ""))) return;
        a.prefs().edit().putString(PREF_PICKS, b.toString()).apply();
        warming=false; a.h.removeCallbacks(warmStep);
        cache=null; c.cardsBindSig="";
        if (a.tab==SegBar.LIVE_TAB && a.cardRow!=null && !a.cardRow.hasFocus()) c.refreshCards();
        else if (a.tab!=SegBar.LIVE_TAB) prewarmSoon();
    }
    static String slugify(String n){ return n.toLowerCase(Locale.US).replace("+","").replaceAll("[^a-z0-9]+","-").replaceAll("(^-|-$)",""); }
    static Intent intent(String sl){ return new Intent(Intent.ACTION_VIEW, Uri.parse("https://pluto.tv/live-tv"+(sl==null?"":"/"+sl))).setPackage(PLUTO).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); }
    Long channelId(Map<String,Long> ids, String nm, String sl){
        Long id=ids.get(nm); if (id!=null) return id;
        for (Map.Entry<String,Long> e: ids.entrySet()){ String k=slugify(e.getKey()); if (k.equals(sl) || k.equals(slugify(nm))) return e.getValue(); }
        return null;
    }

    // ---------- Prewarm: build the row off-screen while idle, one tile per main-loop message, so the first switch is instant ----------
    static final long PREWARM_DELAY_MS=1500;
    boolean prewarmQueued, warming; List<String[]> warmPicks; int warmAt;
    void prewarmSoon(){
        if (prewarmQueued || warming || cache!=null) return;
        prewarmQueued=true;
        a.h.postDelayed(()->android.os.Looper.myQueue().addIdleHandler(()->{ prewarmQueued=false; prewarm(); return false; }), PREWARM_DELAY_MS);
    }
    void prewarm(){
        if (warming || cache!=null || a.tab==SegBar.LIVE_TAB || a.cardRow==null || !available()) return;
        cache=new ArrayList<>(); caps.clear(); warmPicks=picks(); warmAt=-2; warming=true;
        a.h.post(warmStep);
    }
    final Runnable warmStep=new Runnable(){ public void run(){ if (!warming) return; if (warmOne()) a.h.post(this); else endWarm(); }};
    boolean warmOne(){
        if (warmAt==-2) put(appTile(), false);
        else if (warmAt==-1) put(resumeTile(), false);
        else if (warmAt<Math.min(warmPicks.size(), MAX_CHANNELS)){ String[] p=warmPicks.get(warmAt); put(channelTile(p[0], p[1], true), false); }
        else return false;
        warmAt++; return true;
    }
    void finishWarm(){ a.h.removeCallbacks(warmStep); while (warmOne()) {} endWarm(); }
    void endWarm(){ if (!warming) return; warming=false; fillNow(); }

    // ---------- Tiles ----------
    static final String CAP_CONTINUE="Continue watching";
    static final int TILE_BG=Color.rgb(24,24,24);
    Drawable banner(){ try { Drawable d=a.pm.getApplicationBanner(PLUTO); return d!=null?d:a.pm.getApplicationIcon(PLUTO); } catch (Exception e){ return null; } }
    boolean hasBanner(){ try { return a.pm.getApplicationBanner(PLUTO)!=null; } catch (Exception e){ return false; } }
    View appTile(){ return c.card(banner(), null, !hasBanner(), PLUTO, "Pluto TV", null, -1, this::openApp); }
    View resumeTile(){
        Object[] r=resume;
        if (r==null) return c.card(banner(), null, !hasBanner(), PLUTO, CAP_CONTINUE, null, -1, ()->a.launchPkg(PLUTO));
        final Intent in=new Intent((Intent)r[3]).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        View v=c.card(banner(), null, false, PLUTO, (String)r[1], CAP_CONTINUE, (Float)r[4], ()->c.startSafe(in, PLUTO));
        ImageView image=(ImageView)((GlowFrame)v).inner.getChildAt(0);
        image.setBackgroundColor(TILE_BG);
        a.images.loadFirstAvailable(image, new String[]{(String)r[2], resumeGuideArt((String)r[1])}, false,
                image.getWidth()>0?image.getWidth():a.p(CardsController.CARD_W), image.getHeight()>0?image.getHeight():a.p(CardsController.CARD_H));
        return v;
    }
    String resumeGuideArt(String title){
        if (title==null || title.trim().isEmpty()) return null;
        for (Map.Entry<String,String> e: now.entrySet()) if (title.equalsIgnoreCase(e.getValue())) return art.get(e.getKey());
        return null;
    }
    View channelTile(String sl, String nm, boolean loadArt){
        final Intent in=intent(sl); Long id=channelId(idsCache, nm, sl);
        View v=c.card(null, null, false, PLUTO, nm, null, -1, ()->c.startSafe(in, PLUTO));
        ImageView big=(ImageView)((GlowFrame)v).inner.getChildAt(0);
        String ar=liveArt(nm, id), lg=logo.get(nm);
        if (ar!=null && loadArt) setArt(big, ar, true, false);
        else if (lg!=null && loadArt) setArt(big, lg, true, true);
        else if (ar!=null) big.setTag("pend:"+ar);
        else if (lg!=null) big.setTag("pendf:"+lg);
        caption(v, nm);
        float pr=progress(nm);
        FrameLayout bar=c.progressBar(Math.max(0f, pr)); bar.setVisibility(pr<0?View.GONE:View.VISIBLE);
        ((GlowFrame)v).inner.addView(bar, a.lp(a.p(CardsController.BAR_W), a.p(CardsController.BAR_H), Gravity.BOTTOM, a.p(CardsController.BAR_X), 0, 0, a.p(CardsController.BAR_Y)));
        caps.add(new Object[]{v, nm, big, id, bar});
        return v;
    }
    /** TV-provider "now" art per channel id, looked up on the pool; cleared with each guide refresh. */
    final Map<Long,String> tifArt=new java.util.concurrent.ConcurrentHashMap<>(); final Set<Long> tifAsked=java.util.concurrent.ConcurrentHashMap.newKeySet();
    String liveArt(String nm, Long id){
        String ar=art.get(nm); if (!genericArt(ar,null)) return ar;
        if (id==null) return null;
        ar=tifArt.get(id);
        if (ar==null && tifAsked.add(id)){
            try { a.pool.execute(()->{ String r=tifNowArt(id); if (r!=null){ tifArt.put(id, r); a.h.post(this::applyNow); } }); }
            catch (java.util.concurrent.RejectedExecutionException e){ tifAsked.remove(id); }
        }
        return genericArt(ar,null)?null:ar;
    }
    /** Focus caption: what's airing now over the channel name; the name alone if the guide has no title. */
    void caption(View v, String nm){
        String t=now.get(nm); boolean has=t!=null && !t.trim().isEmpty();
        String[] m=new String[]{PLUTO, has?t:nm, has?nm:null}, old=c.capMeta.get(v);
        c.capMeta.put(v, m);
        if (old!=null && !Arrays.equals(old, m) && v.isFocused() && a.cardScroll!=null) c.showCaption(v, a.cardScroll.getScrollX());
    }
    void applyNow(){
        for (Object[] o: caps){
            View v=(View)o[0]; String nm=(String)o[1]; ImageView iv=(ImageView)o[2]; Long id=(Long)o[3]; FrameLayout bar=(FrameLayout)o[4];
            float pr=progress(nm); bar.setVisibility(pr<0?View.GONE:View.VISIBLE); if (pr>=0) c.setProgress(bar, pr);
            String ar=liveArt(nm,id), lg=logo.get(nm);
            caption(v, nm);
            if (ar!=null) setArt(iv, ar, false, false); else if (lg!=null) setArt(iv, lg, false, true);
        }
        if (a.tab==SegBar.LIVE_TAB) c.updateCardAlphas();
    }
    void setArt(ImageView iv, String uri, boolean immediate, boolean fit){
        if (iv==null || uri==null) return;
        Object old=iv.getTag(); if (uri.equals(old) || ("pend:"+uri).equals(old) || ("pendf:"+uri).equals(old)) return;
        iv.setPadding(fit?a.p(22):0, fit?a.p(16):0, fit?a.p(22):0, fit?a.p(16):0);
        iv.setScaleType(fit?ImageView.ScaleType.FIT_CENTER:ImageView.ScaleType.CENTER_CROP);
        if (immediate || (a.tab==SegBar.LIVE_TAB && iv.getAlpha()>0)) a.loadInto(iv, uri, fit); else iv.setTag((fit?"pendf:":"pend:")+uri);
    }
    String tifNowArt(Long id){
        if (id==null) return null;
        long t=System.currentTimeMillis();
        try (Cursor cur=a.getContentResolver().query(TvContract.buildProgramsUriForChannel(id, t, t+60000), null, null, null, null)){
            if (cur!=null && cur.moveToFirst()){ String r=TvData.s(cur,"poster_art_uri"); return r!=null?r:TvData.s(cur,"thumbnail_uri"); }
        } catch (Exception e){}
        return null;
    }
}
