package com.chris.shieldhome;

import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.tv.TvContract;
import android.net.Uri;
import android.os.*;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;

public class MainActivity extends Activity {
    static final int REQ_WALL_PHOTO=7103;
    static final int REQ_TV_LISTINGS=7104;
    static final String PERM_TV_LISTINGS="android.permission.READ_TV_LISTINGS";
    // All geometry is in mockup pixels (1024x576 reference), scaled to the real screen.
    float u; PackageManager pm; FrameLayout root; LinearLayout cardRow; HorizontalScrollView cardScroll; FrameLayout cardWrap; View clk;
    SegBar tabBar; TextView tabPlay; int tab = 0; Handler h = new Handler(Looper.getMainLooper());
    static final int TILE = Color.argb(34, 255, 255, 255), FOCUS = Color.rgb(64, 156, 255), BG = Color.rgb(8, 8, 16);
    static final int HERO_SCRIM_RGB=0x050507; // darker than BG 0x080810 so the wash doesn't read as wallpaper
    static final float HERO_LEFT_FADE=0.24f;
    static final int TILE_R = 11, TILE_FG = Color.rgb(230,229,236); // TILE_FG: icon-tile label and drawn icon
    static final long HERO_ROTATE_MS = 16000;
    final android.view.animation.DecelerateInterpolator focusInterpolator = new android.view.animation.DecelerateInterpolator();
    static final float APP_FOCUS=1.12f, APP_HOLD=1.15f, APP_W=142.5f, APP_H=78.5f, APP_HG=19.8f, APP_VG=21f, APP_GRID_Y=467.5f; // v89: calmer focus growth (was 1.20/1.23; hold stays 0.03 above focus)
    /** v82: extra breathing room between app rows (half above, half below each row); APP_GRID_Y fixed so row 1 still peeks. */
    static final float APP_ROW_PAD=4f, APP_ROW_GAP=APP_VG+APP_ROW_PAD;
    static final String[] PLAY_PKGS = {"com.google.android.youtube.tv","com.netflix.ninja","com.disney.disneyplus","com.hulu.livingroomplus","com.wbd.stream","com.amazon.amazonvideo.livingroom","com.plexapp.android"};

    FrameLayout.LayoutParams lp(int w,int h,int g,int l,int t,int r,int b){ FrameLayout.LayoutParams x=new FrameLayout.LayoutParams(w,h,g); x.setMargins(l,t,r,b); return x; }
    java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(4);
    ImageLoader images; FocusController focus; TvData tv; NetData net; CardsController cards; HeroController hero; SearchDimController searchDim; AppGridController grid; FolderController folders; HomeLayout layout; PinLock pin; Backup backup;
    java.util.concurrent.Future<?> dataFut; int dataGen, heroLoadGen;
    List<String[]> appsCache, fullOrder=new ArrayList<>();
    List<Object[]> featuredCache, wnPickCache;
    boolean tvListingsPermissionAsked;
    
    String homeBindSig="";
    final Object heroLock=new Object(); Object[] heroOnScreen;
    void loadInto(final ImageView iv, String uri0, final boolean fit){
        if (images==null||uri0==null) return;
        images.load(iv, uri0, fit, iv.getWidth()>0?iv.getWidth():p(CardsController.CARD_W), iv.getHeight()>0?iv.getHeight():p(CardsController.CARD_H));
    }
    int p(float v){ return Math.round(v*u); }
    void ts(TextView t, float v){ t.setTextSize(TypedValue.COMPLEX_UNIT_PX, v*u); }

    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        pm = getPackageManager();
        unlock = new Unlock(this);
        images = new ImageLoader(this, pool, h);
        focus = new FocusController(this);
        tv = new TvData(this);
        net = new NetData(this);
        cards = new CardsController(this);
        live = BuildFlags.DEV ? new LiveTv(this, cards) : null; // Pluto Live TV row: dev builds only
        hero = new HeroController(this);
        searchDim = new SearchDimController(this);
        grid = new AppGridController(this);
        folders = new FolderController(this);
        settings = new SettingsController(this);
        launcher = new LauncherSettings(this);
        pin = new PinLock(this);
        backup = new Backup(this);
        wallpaper = new WallpaperController(this);
        layout = new HomeLayout(this);
        prefs().edit().remove("heromode").remove("featured").apply(); // v9: card mode removed
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        DisplayMetricsHolder();
        theme.load(prefs(), unlock.on());
        kickData(false);
        layout.build();
        wallpaper.build();
        settings.build();
        launcher.build();
        IntentFilter pf = new IntentFilter(); pf.addAction(Intent.ACTION_PACKAGE_REMOVED); pf.addAction(Intent.ACTION_PACKAGE_ADDED); pf.addAction(Intent.ACTION_PACKAGE_CHANGED); pf.addDataScheme("package");
        if (Build.VERSION.SDK_INT>=33) registerReceiver(pkgRx, pf, Context.RECEIVER_NOT_EXPORTED); else registerReceiver(pkgRx, pf);
        unlock.connect();
    }
    final BroadcastReceiver pkgRx = new BroadcastReceiver(){ @Override public void onReceive(Context c, Intent i){
        String pkg = i.getData()==null?null:i.getData().getSchemeSpecificPart(); boolean repl = i.getBooleanExtra(Intent.EXTRA_REPLACING,false);
        android.util.Log.i("ShieldHome","pkg "+i.getAction()+" "+pkg+" repl="+repl);
        final boolean removed = Intent.ACTION_PACKAGE_REMOVED.equals(i.getAction()) && !repl && pkg!=null;
        if (removed){
            folders.forget(pkg);
            wallpaper.apply();
            Runnable home = ()->{ appsCache=null; kickData(true); };
            if (!editMode && dragIdx<0) grid.fadeRemove(homeGrid, pkg, home); else home.run();
            return; }
        h.postDelayed(()->{ appsCache=null; kickData(true); wallpaper.apply(); }, 150); } };
    @Override protected void onDestroy(){
        dataGen++; heroLoadGen++;
        try { unregisterReceiver(pkgRx); } catch (Exception e){}
        if (wallpaper!=null) wallpaper.onDestroy();
        if (unlock!=null) unlock.onDestroy();
        pool.shutdownNow();
        if (searchDim!=null) searchDim.stopDimCallbacks();
        if (heroDots!=null) heroDots.stop();
        super.onDestroy();
    }
    void DisplayMetricsHolder(){ android.util.DisplayMetrics m = new android.util.DisplayMetrics(); getWindowManager().getDefaultDisplay().getRealMetrics(m); u = m.widthPixels/1024f; }
    @Override protected void onResume(){
        super.onResume();
        if (!tvListingsPermissionAsked){
            tvListingsPermissionAsked=true;
            if (checkSelfPermission(PERM_TV_LISTINGS)!=PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{PERM_TV_LISTINGS},REQ_TV_LISTINGS);
        }
        focus.prepare();
        if (appsCache==null){ if (dataFut==null) kickData(false); awaitData(); }
        bindFromCache();
        hero.resumeRotate();
        wallpaper.onResume();
        unlock.onResume();
        if (!editMode) grid.resetAllLifts(false, null);
        kickData(true);
        tick(); showWeather(); weatherTick(); applyDim();
    }
    @Override public void onRequestPermissionsResult(int requestCode,String[] permissions,int[] grantResults){
        super.onRequestPermissionsResult(requestCode,permissions,grantResults);
        if (requestCode==REQ_TV_LISTINGS && grantResults.length>0 && grantResults[0]==PackageManager.PERMISSION_GRANTED){ appsCache=null; kickData(true); }
    }
    @Override protected void onPause(){ if (editMode) grid.exitEdit(); folders.close(); pin.close(); super.onPause(); focus.save(); h.removeCallbacks(tickRun); hero.pauseRotate(); h.removeCallbacks(wxRun); } // wallpaper keeps playing through a Home press on home; it is released in onStop
    @Override protected void onStop(){ super.onStop(); wallpaper.onStop(); }
    /** v121: the file picked for a settings backup or restore (Backup). */
    @Override protected void onActivityResult(int req, int res, Intent data){ super.onActivityResult(req, res, data); if(req==REQ_WALL_PHOTO){wallpaper.photoResult(res,data);if(res==RESULT_OK&&launcher.sub!=null)launcher.closeSub();} backup.onResult(req, res, data); }
    boolean heroShown(){ return heroG!=null && heroG.getVisibility()==View.VISIBLE; }
    @Override protected void onNewIntent(Intent i){ super.onNewIntent(i); focus.homeLanding=true; focus.restoreNow(); }
    boolean editLp=false;
    @Override public void onWindowFocusChanged(boolean has){ super.onWindowFocusChanged(has); if (!has && dimSlide) closeDimSlide(); }
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        if (pin.showing()) return pin.key(e);
        if (launcher.open) return launcher.key(e);
        if (dimSlide) return grid.dimSlideKey(e);
        if (appMenu!=null) return grid.menuKey(e);
        // v17: in edit mode a long-press on a home row tile does nothing (no drag, no click on release)
        if (editMode && dragIdx<0 && homeGrid!=null && (e.getKeyCode()==KeyEvent.KEYCODE_DPAD_CENTER||e.getKeyCode()==KeyEvent.KEYCODE_ENTER||e.getKeyCode()==KeyEvent.KEYCODE_NUMPAD_ENTER)){
            View f=getCurrentFocus();
            if (f!=null && f.getParent()==homeGrid){
                if (e.getAction()==KeyEvent.ACTION_DOWN && (e.getRepeatCount()>0 || e.isLongPress())){ editLp=true; return true; }
                if (e.getAction()==KeyEvent.ACTION_UP && editLp){ editLp=false; f.setPressed(false); f.cancelLongPress(); android.util.Log.i("ShieldHome","edit long-press ignored"); return true; }
                if (e.getAction()==KeyEvent.ACTION_DOWN) editLp=false;
            }
        }
        if (focus!=null && focus.dispatch(e)) return true;
        return super.dispatchKeyEvent(e);
    }
    boolean superDispatchKey(KeyEvent e){ return super.dispatchKeyEvent(e); }
    @Override public void onBackPressed(){ focus.back(); }
    @Override public boolean onKeyDown(int k, KeyEvent e){ if (focus.keyDown(k,e)) return true; return super.onKeyDown(k,e); }
    @Override public boolean onKeyLongPress(int k, KeyEvent e){ if (focus.keyLong(k,e)) return true; return super.onKeyLongPress(k,e); }
    @Override public boolean onKeyUp(int k, KeyEvent e){ if (focus.keyUp(k,e)) return true; return super.onKeyUp(k,e); }
    void openAssistant(){ searchDim.openAssistant(); }
    boolean searchOpen, searchTyping;
    void expandSearch(){ searchDim.expandSearch(); }
    void maybeCollapseSearch(){ searchDim.maybeCollapseSearch(); }
    void showKb(){ searchDim.showKb(searchField); }
    void hideKb(){ searchDim.hideKb(searchField); }
    void launchSearch(String q){ searchDim.launchSearch(q); }
    void openSearchField(){ searchDim.openSearchField(); }
    void closeSearchField(){ searchDim.closeSearchField(); }
    void collapseSearch(){ searchDim.collapseSearch(); }

    static final String CLOCK_12="h:mm a", CLOCK_24="H:mm", HOUR_12="h a", HOUR_24="H:mm";
    final Runnable tickRun=this::tick;
    void tick(){ h.removeCallbacks(tickRun); showTime(); h.postDelayed(tickRun, 15000); }
    void showTime(){ timeLabel=new SimpleDateFormat(launcher.clock24()?CLOCK_24:CLOCK_12, Locale.US).format(new Date()); setStatus(); }
    /** Weather and time in one pill, separated by a middle dot; time alone until weather arrives or when weather is off in Launcher settings. */
    static final String STATUS_SEP="  \u00B7  ";
    void setStatus(){ setPill(statusPill, wxLabel.isEmpty() || !launcher.weatherOn()?timeLabel:wxLabel+STATUS_SEP+timeLabel); showHourly(); }
    /** v118: the hourly row under the status pill (NetData.WX_HOURLY), only entries still ahead; hidden when off, when weather is off or without data. */
    /** v126: the vertical hourly list shows 4 hours. */
    static final int HOURLY_SHOWN=4;
    void showHourly(){
        int shown=0;
        if (launcher.hourlyOn() && launcher.weatherOn()){
            SimpleDateFormat hf=new SimpleDateFormat(launcher.clock24()?HOUR_24:HOUR_12, Locale.US); long now=System.currentTimeMillis();
            for (String e: prefs().getString(NetData.WX_HOURLY,"").split(";")){
                String[] f=e.split(":"); if (f.length<4) continue;
                long t=Long.parseLong(f[0]); if (t<=now) continue;
                if (shown>=HOURLY_SHOWN) break;
                TextView[] row=hourlyRows[shown++];
                row[0].setText(hf.format(new Date(t))); row[1].setText(wxIcon(Integer.parseInt(f[2]), "1".equals(f[3]))); row[2].setText(launcher.temp(Integer.parseInt(f[1])));
            }
        }
        for(int i=0;i<HOURLY_SHOWN;i++) ((View)hourlyRows[i][0].getParent()).setVisibility(i<shown?View.VISIBLE:View.GONE);
        hourlyList.setVisibility(shown>0?View.VISIBLE:View.GONE);
    }
    /** v104: Launcher settings closed or changed: re-apply the status pill, the tab bar and (v120, hidden apps) the app grid. */
    void applyLauncher(){ grid.buildHomeGrid(); if(homeGrid!=null) invalidateTree(homeGrid); if(folders.appGrid!=null) invalidateTree(folders.appGrid); layout.applyStatus(); showTime(); showWeather(); applyTabs(); refreshCards(); if (theme.load(prefs(), unlock.on())) applyTheme(); }
    /** v117: theme/accent changed: recolour the background tint, search field and settings panel, then redraw every view (they read Theme while drawing). */
    void applyTheme(){ layout.applyTheme(); launcher.applyTheme(); invalidateTree(root); }
    void unlockChanged(){ folders.hiddenChanged(); applyLauncher(); wallpaper.apply(); if(launcher!=null)launcher.reload(); }
    static void invalidateTree(View v){ v.invalidate(); if (v instanceof ViewGroup) for (int i=0;i<((ViewGroup)v).getChildCount();i++) invalidateTree(((ViewGroup)v).getChildAt(i)); }
    int pillTextW(PillView v, String s){
        boolean cta=v==heroBtn; Paint pt=new Paint(); pt.setTextSize(p(cta?14:v.labelSize)); pt.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        float extra=cta?p(39):p(2*v.labelSize); // side padding = text size (12u at Normal, as before)
        if (cta && ("Play Now".equals(s) || "More Info".equals(s))) extra += (-pt.getFontMetrics().ascent)*0.78f + p(10);
        return Math.max(p(cta?34:28), Math.round(pt.measureText(s)+extra));
    }
    void setPill(PillView v, String s){ if (v==null) return; v.label=s; ViewGroup.LayoutParams lp=v.getLayoutParams(); if (lp!=null){ lp.width=pillTextW(v,s); if (v==heroBtn) lp.height=p(34); v.setLayoutParams(lp); } v.invalidate(); if (v==heroBtn) placeDots(); }
    void placeDots(){
        if (heroDots==null) return;
        int dw=heroDots.getWidth(), sw=heroG!=null?heroG.getWidth():(root!=null?root.getWidth():0);
        if (dw<=0 || sw<=0) return;
        heroDots.setTranslationX((sw-dw)/2f);
    }

    TextView text(String s, float size, int color, String font){ TextView t=new TextView(this); t.setText(s); ts(t,size); t.setTextColor(color); t.setTypeface(Typeface.create(font, Typeface.NORMAL)); t.setIncludeFontPadding(false); return t; }


    // ---------- Pills with drawn icons ----------






    // ---------- Focus helper: soft blue glow drawn outside the tile + scale ----------

    static final float FOCUS_SCALE=1.13f; // default focus growth (video cards, chrome)
    View focusable(final FrameLayout v, float radius, final Runnable click){ return focusable(v, radius, FOCUS_SCALE, click); }
    View focusable(final FrameLayout v, float radius, final float sc, final Runnable click){
        final GlowFrame g = new GlowFrame(this, this, v, p(radius));
        g.setFocusable(true); g.setClickable(true);
        g.setOnFocusChangeListener((x,f)->{
            if (x.getParent()==null) return;
            if (editMode){ if (x==dragV) x.setTranslationZ(p(18)); return; }
            if (x==menuOwner && !f) return;
            if (x==menuPop){ if (f) menuPop=null; return; }
            x.animate().scaleX(f?sc:1f).scaleY(f?sc:1f).translationX(0).translationY(0).rotation(0).setDuration(220).setInterpolator(focusInterpolator).start();
            x.setTranslationZ(f?p(12):0);
            if (f) g.sampleTint(); // app tiles too (v138): the icon highlight glows in the app's own colour
            if (g.glowAnimator!=null) g.glowAnimator.cancel();
            g.glowAnimator = android.animation.ValueAnimator.ofFloat(g.glow, f?1f:0f); g.glowAnimator.setDuration(220);
            g.glowAnimator.addUpdateListener(a->{ g.glow=(Float)a.getAnimatedValue(); g.syncHalo(); }); g.glowAnimator.start();
        });
        g.setOnClickListener(x->click.run());
        return g;
    }
    final Map<String,Bitmap> glowBmps = new HashMap<>();
    Bitmap shadowBmp(int w, int h, float r){
        String k="sh:"+w+"x"+h+":"+(int)r;
        Bitmap hit=glowBmps.get(k); if (hit!=null && !hit.isRecycled()) return hit;
        int pad=p(48);
        Bitmap bm=Bitmap.createBitmap(Math.max(1,w+pad*2), Math.max(1,h+pad*2), Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(bm);
        Paint bl=new Paint(Paint.ANTI_ALIAS_FLAG);
        bl.setColor(Color.BLACK); bl.setMaskFilter(new BlurMaskFilter(p(32), BlurMaskFilter.Blur.NORMAL));
        c.drawRoundRect(pad, pad, pad+w, pad+h, r, r, bl);
        glowBmps.put(k, bm); return bm;
    }
    /** v87: white soft-edged rounded rect (alpha mask) for the colour halo; tinted at draw time by GlowFrame. Tighter than the shadow so it reads as a rim glow. */
    static final float HALO_BLUR=14f, HALO_SPREAD=2f;
    Bitmap haloBmp(int w, int h, float r){
        String k="halo:"+w+"x"+h+":"+(int)r;
        Bitmap hit=glowBmps.get(k); if (hit!=null && !hit.isRecycled()) return hit;
        int pad=p(48), s=p(HALO_SPREAD);
        Bitmap bm=Bitmap.createBitmap(Math.max(1,w+pad*2), Math.max(1,h+pad*2), Bitmap.Config.ALPHA_8);
        Canvas c=new Canvas(bm);
        Paint bl=new Paint(Paint.ANTI_ALIAS_FLAG);
        bl.setColor(Color.WHITE); bl.setMaskFilter(new BlurMaskFilter(p(HALO_BLUR), BlurMaskFilter.Blur.NORMAL));
        c.drawRoundRect(pad-s, pad-s, pad+w+s, pad+h+s, r+s, r+s, bl);
        glowBmps.put(k, bm); return bm;
    }
    /** v138 app-icon backlight (alpha mask, tinted with the app's colour by GlowFrame): a soft rounded light slightly larger than
     *  the tile, drawn behind it. BACKLIGHT_* is the wide bloom, CORE_* the tighter, brighter light at the edges (units). */
    static final float BACKLIGHT_BLUR=26f, BACKLIGHT_SPREAD=6f, CORE_BLUR=9f, CORE_SPREAD=2.5f;
    /** Margin a backlight bitmap needs so the blur fades to nothing before its edge (Skia blurs reach about 1.8 x the radius); too small a margin cut the glow off in a faint square. */
    /** v138: room for the blur to fade fully to zero. At 1.8x the blur it still ended at ~8% light, which drew a hard-edged see-through box around the selected icon (most visible on the folder glass). */
    static final float BACKLIGHT_REACH=4f;
    int backlightPad(float blur, float spread){ return p(blur*BACKLIGHT_REACH+spread)+2; }
    Bitmap backlightBmp(int w, int h, float r, float blur, float spread){
        String k="backlight:"+w+"x"+h+":"+(int)r+":"+blur+":"+spread;
        Bitmap hit=glowBmps.get(k); if (hit!=null && !hit.isRecycled()) return hit;
        int pad=backlightPad(blur, spread), s=p(spread);
        Bitmap bm=Bitmap.createBitmap(Math.max(1,w+pad*2), Math.max(1,h+pad*2), Bitmap.Config.ALPHA_8);
        Canvas c=new Canvas(bm);
        Paint bl=new Paint(Paint.ANTI_ALIAS_FLAG);
        bl.setColor(Color.WHITE); bl.setMaskFilter(new BlurMaskFilter(p(blur), BlurMaskFilter.Blur.NORMAL));
        c.drawRoundRect(pad-s, pad-s, pad+w+s, pad+h+s, r+s, r+s, bl);
        glowBmps.put(k, bm); return bm;
    }
    /** v87: halo colour from a tiny sample of a tile: saturation-weighted average (so logos/accents win over white or dark fills), then lifted to a bright, slightly softened glow. */
    int glowColor(Bitmap bm){ return glowColor(bm, 0.03); }
    /** minColor: share of saturated weight needed to use the colour accent over the plain average (app icons pass a lower bar so a small logo still sets the colour). */
    int glowColor(Bitmap bm, double minColor){
        int w=bm.getWidth(), h=bm.getHeight(); int[] px=new int[w*h]; bm.getPixels(px, 0, w, 0, 0, w, h);
        double wr=0, wg=0, wb=0, wsum=0, ar=0, ag=0, ab=0; int n=0; float[] hsv=new float[3];
        for (int c: px){
            if (Color.alpha(c)<128) continue;
            int r=Color.red(c), g=Color.green(c), b=Color.blue(c);
            ar+=r; ag+=g; ab+=b; n++;
            Color.colorToHSV(c, hsv); if (hsv[2]<0.15f) continue;
            double wt=hsv[1]*hsv[1]*hsv[2]; wr+=r*wt; wg+=g*wt; wb+=b*wt; wsum+=wt;
        }
        if (n==0) return Color.WHITE;
        int base = wsum>n*minColor ? Color.rgb((int)(wr/wsum), (int)(wg/wsum), (int)(wb/wsum)) : Color.rgb((int)(ar/n), (int)(ag/n), (int)(ab/n));
        Color.colorToHSV(base, hsv);
        hsv[1]=Math.min(hsv[1], 0.80f); hsv[2]=Math.max(hsv[2], 0.92f);
        return Color.HSVToColor(hsv);
    }
    /** Rounded tile background (TILE fill, hairline edge); returned so banner/icon tiles can recolour it. */
    GradientDrawable tileBg(FrameLayout f){ f.setClipToOutline(true); GradientDrawable bg = new GradientDrawable(); bg.setCornerRadius(p(TILE_R)); bg.setColor(TILE); bg.setStroke(1, Color.argb(30,255,255,255)); f.setBackground(bg); return bg; }
    /** Icon-and-label tile body: centred icon on top, label below (system Settings and apps without a banner). */
    void iconLabel(FrameLayout f, Drawable icon, String label){
        ImageView iv = new ImageView(this); iv.setScaleType(ImageView.ScaleType.FIT_CENTER); iv.setImageDrawable(icon);
        f.addView(iv, lp(p(30), p(30), Gravity.CENTER_HORIZONTAL|Gravity.TOP, 0, p(9), 0, 0));
        tileLabel(f, label);
    }
    /** Single-line label along the bottom of a tile (icon tiles and folder tiles). */
    void tileLabel(FrameLayout f, String label){
        TextView t = text(label, 11, TILE_FG, "sans-serif"); t.setSingleLine(); t.setEllipsize(android.text.TextUtils.TruncateAt.END); t.setGravity(Gravity.CENTER);
        f.addView(t, lp(-1, -2, Gravity.BOTTOM, p(6), 0, p(6), p(8)));
    }
    /** TV banner of an app's launcher activity (or the app's), null when it has none. */
    Drawable appBanner(ComponentName cn){ try { Drawable b = pm.getActivityBanner(cn); return b!=null ? b : pm.getApplicationBanner(cn.getPackageName()); } catch (Exception e) { return null; } }
    Drawable appIcon(ComponentName cn){ try { return pm.getActivityIcon(cn); } catch (Exception e) { return null; } }
    void launchApp(String pkg, String cls){ try { startActivity(new Intent(Intent.ACTION_MAIN).setComponent(new ComponentName(pkg, cls)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception e) {} }
    View appTile(final String pkg, final String cls, String label){
        FrameLayout f = new FrameLayout(this); GradientDrawable bg = tileBg(f);
        ComponentName cn = new ComponentName(pkg, cls);
        Drawable banner = appBanner(cn);
        if (banner != null){
            ImageView iv = new ImageView(this); iv.setScaleType(ImageView.ScaleType.CENTER_CROP); iv.setImageDrawable(banner);
            bg.setColor(brandColor(banner, true)); bg.setStroke(0, 0);
            f.addView(iv, new FrameLayout.LayoutParams(-1,-1));
            View sheen = new View(this); sheen.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{Color.argb(28,255,255,255), Color.TRANSPARENT, Color.argb(40,0,0,0)}));
            f.addView(sheen, new FrameLayout.LayoutParams(-1,-1));
        } else {
            Drawable icon = appIcon(cn);
            bg.setColor(brandColor(icon, false));
            iconLabel(f, icon, label);
        }
        View gv = focusable(f, TILE_R, APP_FOCUS, ()->launchApp(pkg, cls));
        gv.setTag(pkg); return gv;
    }
    // Banner: use its edge colour so the banner blends into the tile. Icon: dominant (most saturated common) colour, darkened.
    int brandColor(Drawable d, boolean edge){
        if (d==null) return TILE;
        try {
            Bitmap bm = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888); Canvas c = new Canvas(bm); d.setBounds(0,0,64,36); d.draw(c);
            if (edge){ long r=0,g=0,b=0; int n=0;
                for (int x=0;x<64;x++) for (int y: new int[]{0,1,34,35}){ int px=bm.getPixel(x,y); if (Color.alpha(px)<128) continue; r+=Color.red(px); g+=Color.green(px); b+=Color.blue(px); n++; }
                for (int y=0;y<36;y++) for (int x: new int[]{0,1,62,63}){ int px=bm.getPixel(x,y); if (Color.alpha(px)<128) continue; r+=Color.red(px); g+=Color.green(px); b+=Color.blue(px); n++; }
                if (n==0) return TILE; return Color.rgb((int)(r/n),(int)(g/n),(int)(b/n));
            }
            Map<Integer,Integer> hist = new HashMap<>(); int best=0, bestN=0;
            for (int x=0;x<64;x++) for (int y=0;y<36;y++){ int px=bm.getPixel(x,y); if (Color.alpha(px)<200) continue; float[] hsv=new float[3]; Color.colorToHSV(px,hsv); if (hsv[1]<0.25f||hsv[2]<0.2f) continue;
                int k = ((int)(hsv[0]/20)); int v=(hist.containsKey(k)?hist.get(k):0)+1; hist.put(k,v); if (v>bestN){bestN=v; best=px;} }
            if (bestN==0) return TILE; float[] hsv=new float[3]; Color.colorToHSV(best,hsv); hsv[2]=Math.min(hsv[2],0.45f); hsv[1]=Math.min(hsv[1],0.75f); return Color.HSVToColor(hsv);
        } catch (Exception e) { return TILE; }
    }

    // ---------- Usage ----------
    Map<String,Long> usage = new HashMap<>();

    GridLayout homeGrid; boolean drawerOpen, editMode; int dragIdx=-1; View dragV; View[] tiles;
    final android.view.animation.Interpolator dragIp=new android.view.animation.PathInterpolator(0.16f,1f,0.3f,1f);
    final android.view.animation.Interpolator drawerIp=new android.view.animation.PathInterpolator(0.4f,0f,0.2f,1f);
    float[] tgtX, tgtY; boolean glideOn; int slotW, slotH, liftY;
    LinearLayout appMenu; View menuOwner, menuPop, dimV; boolean pressHeld;
    android.content.SharedPreferences prefs(){ return getSharedPreferences("home", MODE_PRIVATE); }
    Bitmap vigMask; final Map<String,Bitmap> heroMasked=new HashMap<>();
    // ---------- Featured hero ----------
    ImageView heroArt, heroBadge; TextView heroTitle, heroSub; LinearLayout heroMeta; List<Object[]> heroItems = new ArrayList<>(); int heroIdx=0;
    static String firstSentence(String s){
        if (s==null || s.isEmpty()) return s==null?"":s;
        int n=s.length();
        for (int i=0;i<n;i++){
            char c=s.charAt(i);
            if (c!='.' && c!='?' && c!='!') continue;
            if (i<n-1 && s.charAt(i+1)!=' ') continue;
            if (c=='?' || c=='!') return s.substring(0,i+1);
            int b=i; while (b>0 && Character.isLetter(s.charAt(b-1))) b--;
            String w=s.substring(b,i), lw=w.toLowerCase(Locale.US);
            if (w.length()>3) return s.substring(0,i+1);
            boolean cap=w.length()==1 && Character.isUpperCase(w.charAt(0));
            boolean dotted=w.length()==1 && b>0 && s.charAt(b-1)=='.';
            boolean title=lw.equals("dr")||lw.equals("mr")||lw.equals("mrs")||lw.equals("ms")||lw.equals("jr")||lw.equals("sr")||lw.equals("st")||lw.equals("vs");
            if (!cap && !title && !dotted) return s.substring(0,i+1);
        }
        return s;
    }
    ImageView heroArt2; Map<String,Bitmap> glyphs=new HashMap<>();
    long heroGate;


    void kickData(boolean postBind){
        final int g=++dataGen;
        dataFut=pool.submit(()->{
            Map<String,Long> nextUse=tv.queryUsage();
            List<String[]> apps=tv.queryApps();
            usage=nextUse;
            List<Object[]> feat=tv.collectFeatured(tv.queryPreviewFeatured()), wn=tv.collectWatchNext();
            if (feat!=null) feat.removeIf(o->folders.hiddenPkg(o[0])); if (wn!=null) wn.removeIf(o->folders.hiddenPkg(o[0]));
            featuredCache=feat; wnPickCache=wn;
            if (live!=null) live.queryProvider();
            Set<String> tabPkgs=new HashSet<>(); // v138: refresh home-tab guides here so tab switches read a cache
            for (int i=0;i<SegBar.PILL_COUNT;i++){ String src=prefs().getString(launcher.pillKey(i,"src"), LauncherSettings.SRC_LIVE); if (!LauncherSettings.SRC_LIVE.equals(src)) tabPkgs.add(src); }
            tv.refreshGuides(tabPkgs);
            prefetchThumbs(wn, tabPkgs);
            appsCache=apps;
            if (postBind) h.post(()->{ if (g==dataGen) bindFromCache(); });
            return null;
        });
    }
    /** v138: warms the image cache with the first cards of Play Next and every home tab, so switching tabs shows art at once. */
    static final int PREFETCH_PER_TAB=8;
    void prefetchThumbs(List<Object[]> wn, Set<String> tabPkgs){
        int w=p(CardsController.CARD_W), ht=p(CardsController.CARD_H);
        List<String> uris=new ArrayList<>();
        if (wn!=null) for (int i=0;i<Math.min(PREFETCH_PER_TAB, wn.size());i++) uris.add((String)wn.get(i)[2]);
        for (String pkg: tabPkgs){ List<Object[]> g=tv.guideCache.get(pkg); if (g!=null) for (int i=0;i<Math.min(PREFETCH_PER_TAB, g.size());i++) uris.add((String)g.get(i)[2]); }
        for (String u: uris) images.prefetch(u, w, ht);
    }
    void awaitData(){
        if (dataFut==null) return;
        try { dataFut.get(4, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception e) { android.util.Log.w("ShieldHome","await "+e); }
    }
    void bindFromCache(){
        if (cardRow==null) return;
        if (focus!=null) focus.remember(); // identity of whatever is focused now, before views are rebuilt
        grid.buildHomeGrid();
        applyTabs();
        refreshCards();
        hero.applyFeaturedCache();
        if (focus!=null) focus.afterBind();
        if (live!=null && tab!=SegBar.LIVE_TAB) live.prewarmSoon(); // build the Live TV row while idle so the first switch is instant
    }
    boolean playNextOn(){ return wnPickCache!=null && !wnPickCache.isEmpty(); }
    void applyTabs(){ if (tabBar!=null) tabBar.apply(playNextOn()); }
    void resetCardRow(){ cards.resetCardRow(); }
    void updateCardAlphas(){ cards.updateCardAlphas(); }
    void refreshCards(){ cards.refreshCards(); }
    List<String[]> apps(){ return appsCache!=null?appsCache:tv.queryApps(); }

    boolean installed(String p){ try { pm.getApplicationInfo(p,0); return true; } catch(Exception e){ return false; } }
    void launchPkg(String pkg){ Intent i = pm.getLeanbackLaunchIntentForPackage(pkg); if (i==null) i = pm.getLaunchIntentForPackage(pkg); if (i!=null) startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
    void openAndroidSettings(){ try { Intent i=pm.getLeanbackLaunchIntentForPackage("com.android.tv.settings"); if(i==null)i=new Intent(android.provider.Settings.ACTION_SETTINGS); startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch(Exception e){} }

    // ---------- v6: quick settings, featured toggle, dimmer, weather ----------
    PillView searchV, speakV, typeV; LinearLayout searchSplit; EditText searchField; TextView heroLabel;
    SettingsController settings; WallpaperController wallpaper; LauncherSettings launcher; Unlock unlock; LiveTv live; final Theme theme=new Theme();
    PillView gear, topSettings, dimBar, heroBtn, statusPill; TextView[][] hourlyRows; LinearLayout hourlyList; String wxLabel="", timeLabel=""; boolean dimSlide=false, dimSlideIgnore=false, heroCtaOn; View heroG, heroFocus, inAppDim, settingsReturnView; HeroDots heroDots;
    float dimFill;
    int dimPct(){ return searchDim.dimPct(); }
    void setDimPct(int pct){ searchDim.setDimPct(pct); }
    void syncDimFill(){ searchDim.syncDimFill(); }
    void dimSlideBy(int dir){ searchDim.dimSlideBy(dir); }
    void hideSearch(boolean hide){ searchDim.hideSearch(hide); }
    void popDimBar(boolean on){ searchDim.popDimBar(on); }
    void openDimSlide(){ searchDim.openDimSlide(); }
    void closeDimSlide(){ searchDim.closeDimSlide(); }
    void applyDim(){ searchDim.applyDim(); }
    final Runnable wxRun = this::weatherTick;
    void weatherTick(){
        h.removeCallbacks(wxRun);
        long age = System.currentTimeMillis()-prefs().getLong("wx_at",0);
        if (age > 30*60*1000L && launcher.weatherOn()) net.fetchWeather();
        h.postDelayed(wxRun, Math.max(60000L, 30*60*1000L-Math.min(age,30*60*1000L)+5000));
    }
    void showWeather(){
        if (!prefs().contains("wx_at")) return;
        wxLabel=wxIcon(prefs().getInt("wx_code",0), prefs().getInt("wx_day",1)==1)+" "+launcher.temp(prefs().getInt("wx_t",0)); setStatus();
    }
    /** WMO weather code (NetData.wmo) to the emoji in the status pill and the hourly row. */
    static String wxIcon(int code, boolean day){
        if (code==0) return day?"\u2600\uFE0F":"\uD83C\uDF19";
        if (code<=2) return day?"\uD83C\uDF24\uFE0F":"\u2601\uFE0F";
        if (code==3) return "\u2601\uFE0F";
        if (code==45||code==48) return "\uD83C\uDF2B\uFE0F";
        if (code>=51&&code<=57) return "\uD83C\uDF26\uFE0F";
        if (code>=61&&code<=67) return "\uD83C\uDF27\uFE0F";
        if (code>=71&&code<=77) return "\u2744\uFE0F";
        if (code>=80&&code<=82) return "\uD83C\uDF26\uFE0F";
        if (code==85||code==86) return "\uD83C\uDF28\uFE0F";
        return "\u26C8\uFE0F";
    }
}
