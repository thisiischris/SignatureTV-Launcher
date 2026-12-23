package com.chris.shieldhome;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.*;

/** Launcher settings panel, opened from the top bar over the launcher.
 *  Owns the d-pad while open: Up/Down between rows, Left/Right or Centre change a switch/choice, Centre on a pill's name or source opens the rename field
 *  or the source picker in place of the panel; Back closes that, then Back returns home (focus back on the settings button).
 *  Defaults match the pre-settings behaviour. */
class LauncherSettings {
    static final String PREF_TEMP_C="temp_c", PREF_CLOCK_24="clock_24", PREF_WX="show_wx";
    /** Keep the existing Home Tab preference keys so saved settings survive. */
    static final String PILL_PREF="tab_pill%d_%s";
    static final String[] PILL_DEFAULTS={"Tab 1","Tab 2","Tab 3","Tab 4"};
    static final int NAME_MAX=20, FREE_TABS=2;
    /** Home Tab source for the dev-only Live TV row (LiveTv); release builds treat it as "no app chosen". */
    static final String SRC_LIVE="@live";
    static final String HOME_TABS="Home Tabs", CHOOSE_APP="Choose app", MOVE_NOTE="Press Left or Right on a tab to move it.";
    static final String PREF_ICON_HIGHLIGHT="app_icon_highlight";
    /** v118 status group: Clock size and Status style (int indexes into CLOCK_SIZES / STATUS_STYLES, 0 = today's pill) and the hourly forecast row. */
    static final String PREF_CLOCK_SIZE="clock_size", PREF_STATUS_STYLE="status_style", PREF_HOURLY_ON="hourly_on";
    static final String[] CLOCK_SIZES={"Normal","Large"}, STATUS_STYLES={"Pill","Plain"};
    static final int STATUS_PLAIN=1;
    static final float W=300f, TITLE=13f, TITLE_H=34f;
    static final float HEADER_H=76f, HEADER_PAD=22f, HEADER_ICON=32f, HEADER_GAP=13f, HEADER_TITLE=18f, HEADER_SUBTITLE=9.5f;
    /** v138: header bar opacity over the glass, the soft shade under it (height in units, peak alpha), and the gap from the header to the first row (units). */
    /** v138 settings glass: body tint (alpha, how far the theme surface is pulled toward black) is darker than an open folder but still see-through;
     *  the header is a further black wash over the same glass (HEADER_GLASS_A), not a solid bar. */
    static final int BODY_GLASS_A=160, HEADER_GLASS_A=110, HEADER_SHADE_A=55; static final float BODY_GLASS_DARKEN=0.65f, HEADER_SHADE_H=10f, CONTENT_TOP=16f;
    static final float CATEGORY_H=54f, SUMMARY_TEXT=8.5f, SUMMARY_GAP=2f, CATEGORY_HINT_W=36f;
    static final long SLIDE_MS=240;
    static final long PAGE_MS=200;
    static final android.view.animation.Interpolator SLIDE_EASE=new android.view.animation.PathInterpolator(0.2f,0f,0f,1f);
    static final int HEADER_TITLE_COLOR=Color.rgb(245,245,250), HEADER_SUBTITLE_COLOR=Color.argb(165,225,225,238);
    static final int SUMMARY_COLOR=Color.argb(155,225,225,238);
    /** Accent row: swatch dot before the value; the thin edge keeps the White dot visible on the focused (white) row. */
    static final float ACCENT_DOT_R=3.5f, ACCENT_DOT_GAP=7f;
    static final int ACCENT_DOT_EDGE=Color.argb(60,22,22,30);
    /** Marks the current choice in the source picker. */
    static final String CHECK="✓";
    static final String CREDIT="Weather data from MET Norway";
    /** Small grey fine print under a page's rows (the weather credit, the forgotten-PIN note): text size, gap above it, credit line height. */
    static final float CREDIT_H=30f, NOTE_TEXT=8.5f, NOTE_GAP=12f;
    static final int NOTE_COLOR=Color.argb(110,255,255,255);
    /** v120 Apps & Privacy: hidden apps list (Centre on an app shows it again) and the optional PIN (PinLock). */
    static final String PRIVACY="Apps & Privacy", HIDDEN_APPS="Hidden apps", NO_HIDDEN="No hidden apps", SHOW="Show", NONE="None";
    static final String PREF_FEATURED_OFF="featured_off", PREF_WHATS_NEW="featured_whats_new", FEATURED_SOURCES="Featured sources", WHATS_NEW="What's New";
    static final String PIN_NOTE="Forgot the PIN? Only clearing the app's data in Android Settings removes it.";
    final String[] effectivePillSrc=new String[SegBar.PILL_COUNT];
    static boolean ok(int k){ return k==KeyEvent.KEYCODE_DPAD_CENTER || k==KeyEvent.KEYCODE_ENTER; }
    final MainActivity a; final List<Item> items=new ArrayList<>(), subRows=new ArrayList<>();
    final List<Page> pages=new ArrayList<>();
    FrameLayout screen, pageHost; ScrollView page; boolean open;
    SettingsPanel panel; GradientDrawable panelBg;
    Page currentPage, topPage; TextView subtitle;
    /** Open sub-dialog (source picker or rename field) shown in place of the list, the row that opened it, and the rename field; null when none. */
    LinearLayout sub; Item subFrom; EditText field;
    /** PIN rows: Set PIN shows while there is no PIN, pinRows (Change/Remove PIN, the two locks, the note) once one is set. */
    Item setPin, changePin; final List<View> pinRows=new ArrayList<>();
    /** v121 About rows: Centre opens the file picker (Backup), the value shows the last result. */
    Item backupRow, restoreRow;
    LauncherSettings(MainActivity a){ this.a=a; }

    boolean flag(String key, boolean def){ return a.prefs().getBoolean(key, def); }
    boolean clock24(){ return flag(PREF_CLOCK_24, false); }
    boolean weatherOn(){ return flag(PREF_WX, true); }
    int clockSize(){ return Theme.index(a.prefs().getInt(PREF_CLOCK_SIZE, 0), CLOCK_SIZES.length); }
    boolean statusPlain(){ return a.prefs().getInt(PREF_STATUS_STYLE, 0)==STATUS_PLAIN; }
    boolean hourlyOn(){ return flag(PREF_HOURLY_ON, false); }
    /** wx_t is stored in °F. */
    String temp(int f){ return flag(PREF_TEMP_C, false) ? Math.round((f-32)*5f/9f)+"°C" : f+"°F"; }

    String pillKey(int index,String suffix){ return String.format(Locale.US,PILL_PREF,index+1,suffix); }
    boolean pillOn(int index){ return (a.unlock.on()||index<FREE_TABS)&&flag(pillKey(index,"on"),index==0); }
    String pillName(int index){ String n=a.prefs().getString(pillKey(index,"name"),"").trim(); return n.isEmpty()?PILL_DEFAULTS[index]:n; }
    /** Resolves a saved app source only when installed, visible and publishing guide tiles. */
    String refreshPillSrc(int index){ String saved=a.prefs().getString(pillKey(index,"src"), SRC_LIVE); if(SRC_LIVE.equals(saved)){ effectivePillSrc[index]=a.live!=null&&a.live.available()?SRC_LIVE:null; return effectivePillSrc[index]; } effectivePillSrc[index]=appLabel(saved)==null||a.tv.guide(saved).isEmpty()?null:saved; return effectivePillSrc[index]; }
    boolean pillShown(int index){ return pillOn(index)&&refreshPillSrc(index)!=null; }
    String pillSrc(int index){ return effectivePillSrc[index]; }
    /** Label of a launchable app (app grid list), or null. */
    String appLabel(String pkg){ for (String[] ap: a.folders.apps(false)) if (ap[0].equals(pkg)) return ap[2]; return null; }
    String srcLabel(String src){ return src==null?CHOOSE_APP:SRC_LIVE.equals(src)?LiveTv.LABEL:appLabel(src); }
    android.graphics.drawable.Drawable srcIcon(String src){
        if (src==null) return null;
        if (SRC_LIVE.equals(src)) return a.getDrawable(R.drawable.ic_live_tv);
        try { android.content.Intent li=a.pm.getLeanbackLaunchIntentForPackage(src); android.graphics.drawable.Drawable d=a.pm.getApplicationBanner(src); if(d==null&&li!=null)d=a.pm.getActivityBanner(li); if(d==null)d=a.pm.getApplicationIcon(src); return d; } catch(Exception e){ return null; }
    }

    /** Fits d inside the box, centred, keeping its proportions. */
    void fitDrawable(android.graphics.drawable.Drawable d,int x,int y,int w,int h){ int iw=d.getIntrinsicWidth(), ih=d.getIntrinsicHeight(); if(iw<=0||ih<=0){d.setBounds(x,y,x+w,y+h);return;} float scale=Math.min(w/(float)iw,h/(float)ih); int dw=Math.round(iw*scale), dh=Math.round(ih*scale); int l=x+(w-dw)/2,t=y+(h-dh)/2; d.setBounds(l,t,l+dw,t+dh); }

    void build(){
        screen=new FrameLayout(a); screen.setBackgroundColor(Color.TRANSPARENT); screen.setVisibility(View.GONE);
        panel=new SettingsPanel(a); panel.setOrientation(LinearLayout.VERTICAL);
        panelBg=new GradientDrawable();
        float radius=a.p(SettingsController.PANEL_R); panelBg.setCornerRadii(new float[]{0,0,radius,radius,radius,radius,0,0});
        panel.setBackground(panelBg); applyTheme();
        addHeader(panel);
        pageHost=new FrameLayout(a); pageHost.setClipChildren(true); pageHost.setClipToPadding(true);
        panel.addView(pageHost, new LinearLayout.LayoutParams(-1, 0, 1f));
        buildPages();
        screen.addView(panel, sidePanel());
        a.root.addView(screen, new FrameLayout.LayoutParams(-1, -1));
    }
    void buildPages(){
        Page general=new Page("General"), appearance=new Page("Appearance"), pills=new Page(HOME_TABS), wallpaper=new Page("Wallpaper"), privacy=new Page(PRIVACY), about=new Page("About");
        general.rows.add(new Flag("Temperature", PREF_TEMP_C, false, "°F", "°C"));
        general.rows.add(new Flag("Clock", PREF_CLOCK_24, false, "12-hour", "24-hour"));
        general.rows.add(new Cycle("Clock size", PREF_CLOCK_SIZE, CLOCK_SIZES));
        general.rows.add(new Cycle("Status style", PREF_STATUS_STYLE, STATUS_STYLES));
        general.rows.add(new Flag("Hourly forecast", PREF_HOURLY_ON, false, null, null));
        appearance.rows.add(new Cycle("Theme", Theme.PREF_THEME, Theme.THEMES)); appearance.rows.add(new AccentCycle()); appearance.rows.add(new Flag("Show weather", PREF_WX, true, null, null)); appearance.rows.add(new Flag("App icon highlight", PREF_ICON_HIGHLIGHT, false, null, null));
        // Home Tabs lists one row per tab; each opens its own page, so turning tabs on never lengthens the list.
        List<Page> tabPages=new ArrayList<>();
        for(int i=0;i<SegBar.PILL_COUNT;i++){ Page tab=new Page(PILL_DEFAULTS[i]); tab.parent=pills; PillToggle t=new PillToggle(i); t.subs.addAll(Arrays.asList(new App(i),new Name(i))); tab.rows.add(t); tab.rows.addAll(t.subs); tabPages.add(tab); pills.rows.add(new TabRow(tab,i)); }
        wallpaper.rows.add(new MenuFlag("Featured", SettingsController.PREF_HERO)); wallpaper.rows.add(new MenuFlag("Wallpaper", SettingsController.PREF_WALL));
        wallpaper.rows.add(new Link(FEATURED_SOURCES){ @Override String text(){ return featuredSourcesValue(); } @Override void open(){ featuredSources(this); } });
        wallpaper.rows.add(new Link("Wallpaper source"){ @Override String text(){ return a.wallpaper.currentLabel(); } @Override void open(){ wallpaperSources(this); } });
        privacy.rows.add(new Link(HIDDEN_APPS){ @Override String text(){ int n=a.folders.apps(true).size(); return n==0?NONE:String.valueOf(n); } @Override boolean locked(){return !a.unlock.on();} @Override void open(){ a.pin.gate(()->hiddenList(this)); } });
        setPin=new PinLink("Set PIN", a.pin::choose); changePin=new PinLink("Change PIN", a.pin::change);
        Item removePin=new PinLink("Remove PIN", a.pin::remove), lockHidden=new Flag("Lock hidden apps", PinLock.PREF_LOCK_HIDDEN, false, null, null){ @Override boolean locked(){return !a.unlock.on();} @Override void act(int k){ if (flag(key, def)) a.pin.gate(()->super.act(k)); else super.act(k); } };
        privacy.rows.addAll(Arrays.asList(setPin, changePin, removePin, lockHidden));
        pinRows.addAll(Arrays.asList(changePin, removePin, lockHidden));
        Page top=new Page(null); topPage=top;
        top.rows.add(new UnlockRow());
        for(Page p:new Page[]{general,appearance,pills,wallpaper,privacy,about}){ pages.add(p); top.rows.add(new CategoryRow(p)); }
        pages.addAll(tabPages);
        Item androidSettings=new Link("Android Settings"){ @Override String text(){return "Open";} @Override void open(){ a.openAndroidSettings(); } };
        top.rows.add(androidSettings);
        backupRow=new Link("Backup"){ @Override String text(){ return a.backup.exportStatus; } @Override void open(){ a.backup.export(); } };
        restoreRow=new Link("Restore"){ @Override String text(){ return a.backup.importStatus; } @Override void open(){ a.pin.gate(a.backup::restore); } };
        about.rows.addAll(Arrays.asList(backupRow, restoreRow));
        about.content.addView(aboutText("Signature TV", HEADER_TITLE, HEADER_TITLE_COLOR), new LinearLayout.LayoutParams(-1,a.p(42)));
        android.content.pm.PackageInfo info=packageInfo();
        String version=info==null?"":versionLabel(info);
        about.content.addView(aboutText(version, TITLE, SUMMARY_COLOR), new LinearLayout.LayoutParams(-1,a.p(30)));
        for(Page p:pages){ p.view=scroll(p.content); p.view.setVisibility(View.GONE); pageHost.addView(p.view,new FrameLayout.LayoutParams(-1,-1)); }
        top.view=scroll(top.content); pageHost.addView(top.view,new FrameLayout.LayoutParams(-1,-1));
        currentPage=top; page=top.view; page.setVisibility(View.VISIBLE);
        for(Page p:pages)for(Item it:p.rows){items.add(it);if(it instanceof CategoryRow)addTopRow(p.content,it);else addRow(p.content,it);}
        pinRows.add(addNote(privacy.content, PIN_NOTE, -2));
        addNote(pills.content, MOVE_NOTE, -2);
        addNote(about.content, CREDIT, a.p(CREDIT_H));
        for(Item it:top.rows){items.add(it);addTopRow(top.content,it);}
        syncSubs();
    }
    /** Fine print under a page's rows, h px tall (-2 = wraps). */
    TextView addNote(LinearLayout into, String s, int h){
        TextView t=a.text(s,NOTE_TEXT,NOTE_COLOR,"sans-serif"); t.setGravity(Gravity.CENTER_VERTICAL); int pad=a.p(SettingsController.Row.PAD); t.setPadding(pad,0,pad,0); t.setFocusable(false);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,h); lp.topMargin=a.p(NOTE_GAP); into.addView(t,lp); return t;
    }
    TextView aboutText(String s,float size,int color){ TextView t=a.text(s,size,color,"sans-serif"); t.setGravity(Gravity.CENTER_VERTICAL); t.setPadding(a.p(SettingsController.Row.PAD),0,0,0); return t; }
    void addHeader(LinearLayout into){
        LinearLayout header=new LinearLayout(a); header.setGravity(Gravity.CENTER_VERTICAL); header.setOrientation(LinearLayout.HORIZONTAL);
        header.setPadding(a.p(HEADER_PAD), 0, a.p(HEADER_PAD), 0);
        ImageView icon=new ImageView(a); icon.setImageResource(R.drawable.ic_launcher); icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        header.addView(icon, new LinearLayout.LayoutParams(a.p(HEADER_ICON), a.p(HEADER_ICON)));
        LinearLayout words=new LinearLayout(a); words.setOrientation(LinearLayout.VERTICAL); words.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=a.text("Signature TV", HEADER_TITLE, HEADER_TITLE_COLOR, "sans-serif-medium");
        subtitle=a.text("Launcher Settings", HEADER_SUBTITLE, HEADER_SUBTITLE_COLOR, "sans-serif");
        words.addView(title,new LinearLayout.LayoutParams(-2,-2)); words.addView(subtitle,new LinearLayout.LayoutParams(-2,-2));
        LinearLayout.LayoutParams titleLp=new LinearLayout.LayoutParams(-2, -2); titleLp.leftMargin=a.p(HEADER_GAP); header.addView(words,titleLp);
        into.addView(header,new LinearLayout.LayoutParams(-1,a.p(HEADER_H)));
    }
    /** v138: frosted glass like an open folder (captured on each open), under a darker header that reads as its own bar. */
    class SettingsPanel extends FolderController.GlassPanel {
        final Paint headerPaint=new Paint(Paint.ANTI_ALIAS_FLAG), headerShadePaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        SettingsPanel(MainActivity c){
            super(c, 0); setWillNotDraw(false); setPadding(0,0,0,0);
            // Clip the whole panel (background, header gradient, children) to its rounded outline; outline clipping is anti-aliased.
            setOutlineProvider(new android.view.ViewOutlineProvider(){ @Override public void getOutline(View v, Outline o){ float r=a.p(SettingsController.PANEL_R); o.setRoundRect(-(int)Math.ceil(r),0,v.getWidth()+(int)Math.ceil(r),v.getHeight(),r); } });
            setClipToOutline(true);
        }
        @Override int glassTint(){ int s=a.theme.surfaceRgb(); float k=1-BODY_GLASS_DARKEN; return Color.argb(BODY_GLASS_A, Math.round(Color.red(s)*k), Math.round(Color.green(s)*k), Math.round(Color.blue(s)*k)); }
        /** Header: a darker pane of the same glass (black wash, still see-through), then a short soft shade below it so it lifts off the body. */
        void shade(){
            headerPaint.setColor(Color.argb(HEADER_GLASS_A,0,0,0));
            int hh=a.p(HEADER_H); headerShadePaint.setShader(new LinearGradient(0,hh,0,hh+a.p(HEADER_SHADE_H),Color.argb(HEADER_SHADE_A,0,0,0),Color.TRANSPARENT,Shader.TileMode.CLAMP));
            retint(); invalidate();
        }
        @Override protected void onDraw(Canvas c){ super.onDraw(c); int hh=a.p(HEADER_H); c.drawRect(0,0,getWidth(),hh,headerPaint); c.drawRect(0,hh,getWidth(),hh+a.p(HEADER_SHADE_H),headerShadePaint); }
    }
    /** Panel body and header follow the theme (Theme.load ran before this). panelBg only shows if the glass capture failed. */
    void applyTheme(){ panelBg.setColor(a.theme.panelFill()); panel.shade(); }
    void addTopRow(LinearLayout into,Item r){ LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,a.p(CATEGORY_H)); if(into.getChildCount()>0)lp.topMargin=a.p(SettingsController.ROW_GAP); into.addView(r,lp); }
    void refreshMenuFlags(){ for(Item it:items) if(it instanceof MenuFlag) it.invalidate(); refreshSummaries(); }
    /** One settings page; parent is the page Back returns to (null = the top list). */
    class Page {
        final String title; final List<Item> rows=new ArrayList<>(); final LinearLayout content=new LinearLayout(a); ScrollView view; CategoryRow opener; Page parent;
        Page(String title){this.title=title;content.setOrientation(LinearLayout.VERTICAL);content.setPadding(a.p(SettingsController.PANEL_PAD),a.p(CONTENT_TOP),a.p(SettingsController.PANEL_PAD),a.p(SettingsController.PANEL_PAD));}
    }
    String summary(Page p){
        if("General".equals(p.title)){
            List<String> v=new ArrayList<>(Arrays.asList(clock24()?"24-hour":"12-hour", flag(PREF_TEMP_C,false)?"°C":"°F"));
            if(clockSize()>0)v.add(CLOCK_SIZES[clockSize()]+" clock"); if(statusPlain())v.add(STATUS_STYLES[STATUS_PLAIN]+" status"); if(hourlyOn())v.add("Hourly");
            return join(v);
        }
        if("Appearance".equals(p.title)){ List<String> v=new ArrayList<>(); for(Item it:p.rows)if(it instanceof Cycle)v.add(((Cycle)it).current()); v.add("Weather "+(weatherOn()?"on":"off")); return join(v); }
        if(HOME_TABS.equals(p.title)){ List<String> on=new ArrayList<>(); int off=0,n=a.unlock.on()?SegBar.PILL_COUNT:FREE_TABS; for(int i=0;i<n;i++)if(pillOn(i))on.add(pillName(i));else off++; if(on.isEmpty())return "All off"; String s=join(on)+" on"; return off==0?s:s+" · "+off+" off"; }
        if("Wallpaper".equals(p.title)) return a.settings.heroOn()?"Featured":a.settings.wallOn()?a.wallpaper.currentLabel():"Off";
        if(PRIVACY.equals(p.title)) return a.unlock.on()?a.folders.apps(true).size()+" hidden · PIN "+(a.pin.isSet()?"on":"off"):"Unlock to manage privacy";
        android.content.pm.PackageInfo info=packageInfo(); return info==null?"Version unavailable":versionLabel(info);
    }
    void wallpaperSources(Item from){
        List<WallpaperController.Source> choices=a.wallpaper.sources();
        subRows.clear();
        for(WallpaperController.Source s:choices)subRows.add(new WallpaperChoice(s));
        LinearLayout list=new LinearLayout(a); list.setOrientation(LinearLayout.VERTICAL); addRows(list,subRows);
        openSub(from,"Wallpaper source").addView(scroll(list),new LinearLayout.LayoutParams(-1,-2));
        for(Item it:subRows)if(((WallpaperChoice)it).current){it.requestFocus();return;}
        if(!subRows.isEmpty())subRows.get(0).requestFocus();
    }
    String featuredSourcesValue(){
        Set<String> off=a.prefs().getStringSet(PREF_FEATURED_OFF,Collections.<String>emptySet()); int total=0,on=0;
        for(String[] app:featuredPackages()){total++;if(!off.contains(app[0]))on++;}
        boolean whatsNew=a.prefs().getBoolean(PREF_WHATS_NEW,true); total++; if(whatsNew)on++;
        return on==total?"All on":on+" of "+total+" on";
    }
    List<String[]> featuredPackages(){
        Set<String> pkgs=new HashSet<>();
        for(Object[] row:a.tv.queryPreviewFeatured()) if(!TvData.opensYouTube((String)row[0],(android.content.Intent)row[4])) pkgs.add((String)row[0]);
        List<String[]> out=new ArrayList<>();
        for(String pkg:pkgs){ String label=appLabel(pkg); if(label==null)try{label=a.pm.getApplicationLabel(a.pm.getApplicationInfo(pkg,0)).toString();}catch(Exception e){label=pkg;} out.add(new String[]{pkg,label}); }
        Collections.sort(out,(x,y)->x[1].compareToIgnoreCase(y[1])); return out;
    }
    void featuredSources(Item from){
        LinearLayout list=new LinearLayout(a); list.setOrientation(LinearLayout.VERTICAL);
        openSub(from,FEATURED_SOURCES).addView(scroll(list),new LinearLayout.LayoutParams(-1,-2));
        refillFeatured(list,0);
    }
    void refillFeatured(LinearLayout list,int at){ list.removeAllViews(); subRows.clear(); for(String[] app:featuredPackages())subRows.add(new FeaturedSource(app[0],app[1],list)); subRows.add(new FeaturedNew(list)); addRows(list,subRows); subRows.get(Math.min(at,subRows.size()-1)).requestFocus(); }
    /** This app's package info (versionName/versionCode from the manifest), or null. */
    android.content.pm.PackageInfo packageInfo(){ try{ return a.pm.getPackageInfo(a.getPackageName(),0); }catch(Exception e){ return null; } }
    String versionLabel(android.content.pm.PackageInfo info){ return "Version "+info.versionName+" ("+info.versionCode+")"; }
    String join(List<String> values){ StringBuilder b=new StringBuilder(); for(String v:values){if(b.length()>0)b.append(" · ");b.append(v);}return b.toString(); }
    void refreshSummaries(){ for(Item it:items)if(it instanceof CategoryRow)it.invalidate(); }
    String pageTitle(Page p){ return p==topPage?"Launcher Settings":p.parent==null?p.title:p.parent.title+" · "+p.title; }
    void showPage(Page next, boolean back){
        if(next==currentPage)return;
        Item focus=back?currentPage.opener:next.rows.isEmpty()?null:next.rows.get(0);
        ScrollView old=currentPage.view, incoming=next.view; int dir=back?-1:1;
        old.animate().cancel(); incoming.animate().cancel(); incoming.setVisibility(View.VISIBLE); pageHost.bringChildToFront(incoming); incoming.setTranslationX(dir*a.p(W));
        currentPage=next; page=incoming; subtitle.setText(pageTitle(next));
        float dx=-dir*a.p(W);
        old.animate().translationX(dx).setDuration(PAGE_MS).setInterpolator(SLIDE_EASE).withEndAction(()->{if(old!=currentPage.view)old.setVisibility(View.GONE);old.setTranslationX(0);}).start();
        incoming.animate().translationX(0).setDuration(PAGE_MS).setInterpolator(SLIDE_EASE).start();
        if(focus!=null)focus.requestFocus(); else incoming.clearFocus();
    }
    /** Rounded panel with a centred title; the list and sub-dialogs share it. */
    LinearLayout panel(String title){
        LinearLayout p=new LinearLayout(a); p.setOrientation(LinearLayout.VERTICAL);
        int pd=a.p(SettingsController.PANEL_PAD); p.setPadding(pd, 0, pd, pd);
        GradientDrawable bg=new GradientDrawable(); bg.setColor(a.theme.subFill()); bg.setCornerRadius(a.p(SettingsController.PANEL_R)); bg.setStroke(1, SettingsController.PANEL_EDGE);
        p.setBackground(bg);
        TextView t=a.text(title, TITLE, Color.WHITE, "sans-serif"); t.setGravity(Gravity.CENTER);
        p.addView(t, new LinearLayout.LayoutParams(-1, a.p(TITLE_H)));
        return p;
    }
    void addRows(LinearLayout into, List<Item> rows){ for (Item r: rows) addRow(into, r); }
    /** Adds a row under the previous one. */
    void addRow(LinearLayout into, Item r){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1, a.p(SettingsController.ROW_H));
        if (into.getChildCount()>0) lp.topMargin=a.p(SettingsController.ROW_GAP);
        into.addView(r, lp);
    }
    /** Shows each tab's Name/App rows only while its toggle is on, and the PIN rows that apply. */
    void syncSubs(){
        for(Item it:items) if(it instanceof PillToggle){ PillToggle t=(PillToggle)it; for(Item s:t.subs)s.setVisibility(pillOn(t.index)?View.VISIBLE:View.GONE); }
        boolean pin=a.pin.isSet(); setPin.setVisibility(pin?View.GONE:View.VISIBLE); for(View v:pinRows)v.setVisibility(pin?View.VISIBLE:View.GONE);
    }
    /** Scrolls when taller than the screen; focusing a row scrolls it into view. */
    ScrollView scroll(View content){ ScrollView s=new ScrollView(a); s.setVerticalScrollBarEnabled(false); s.addView(content); return s; }
    FrameLayout.LayoutParams sidePanel(){ return a.lp(a.p(W), -1, Gravity.LEFT|Gravity.TOP, 0, 0, 0, 0); }

    void show(){ if (!open) reveal(); }
    void reveal(){
        open=true;
        reload();
        screen.animate().cancel(); screen.setAlpha(1f); screen.setTranslationX(-a.p(W)); screen.setVisibility(View.VISIBLE); screen.bringToFront();
        screen.animate().translationX(0).setDuration(SLIDE_MS).setInterpolator(SLIDE_EASE).start();
        // Fresh glass of what's behind on each open: at once when the panel has been laid out before (no flash), else as soon as it has.
        Runnable glass=new Runnable(){ public void run(){ if (!open) return; if (panel.getWidth()<=0){ panel.post(this); return; } panel.capture(screen); } };
        if (panel.getWidth()>0) glass.run(); else panel.post(glass);
        for(Page p:pages){p.view.animate().cancel();p.view.setTranslationX(0);p.view.setVisibility(View.GONE);}
        topPage.view.animate().cancel();topPage.view.setTranslationX(0);topPage.view.setVisibility(View.VISIBLE);
        currentPage=topPage; page=topPage.view; subtitle.setText("Launcher Settings"); refreshSummaries();
        topPage.rows.get(0).requestFocus();
        a.grid.lockBehind();
    }
    /** Rows re-read their prefs: pill sources (installs/uninstalls, a restored backup), every row's value, the rows that show. */
    void reload(){ for(int i=0;i<SegBar.PILL_COUNT;i++) refreshPillSrc(i); for (Item it: items) it.invalidate(); for(Item it:subRows)it.invalidate(); syncSubs(); }
    /** A backup or restore finished (or found no picker): its row shows the result. */
    void backupChanged(){ backupRow.invalidate(); restoreRow.invalidate(); }
    void close(){
        if (!open) return;
        open=false; a.pin.unlocked=false;
        a.grid.lockBehind();
        a.applyLauncher();
        View target=a.settingsReturnView; a.settingsReturnView=null; if (target!=null) target.requestFocus();
        screen.animate().translationX(-a.p(W)).setDuration(SLIDE_MS).setInterpolator(SLIDE_EASE).withEndAction(()->{ if (!open) screen.setVisibility(View.GONE); }).start();
    }

    /** Shows a sub-dialog panel in place of the settings list; Back (or a pick/save) returns to the row that opened it. */
    LinearLayout openSub(Item from, String title){
        subFrom=from; page.setVisibility(View.INVISIBLE);
        sub=panel(title); screen.addView(sub, sidePanel());
        return sub;
    }
    void closeSub(){
        if (field!=null) a.searchDim.hideKb(field);
        screen.removeView(sub); sub=null; field=null; subRows.clear();
        page.setVisibility(View.VISIBLE); subFrom.invalidate(); refreshSummaries(); subFrom.requestFocus();
    }
    /** Source picker: guide-publishing apps that are not hidden; the current source is ticked and focused. */
    void pick(App from){
        int index=from.index; refreshPillSrc(index);
        List<Choice> ch=new ArrayList<>();
        if (a.live!=null && a.live.available()) ch.add(new Choice(SRC_LIVE, LiveTv.LABEL)); // dev builds only
        List<String[]> apps=a.folders.apps(false); Set<String> pkgs=new HashSet<>(); for (String[] ap: apps) pkgs.add(ap[0]);
        Map<String,List<Object[]>> guides=a.tv.guideItems(pkgs); // one pass per TV provider table, not one per app
        for (String[] ap: apps) if (guides.containsKey(ap[0])) ch.add(new Choice(ap[0], ap[2]));
        String src=pillSrc(index); Choice at=ch.isEmpty()?null:ch.get(0);
        for (Choice c: ch) if (c.src.equals(src)){ at=c; break; }
        if(at!=null) at.current=true; subRows.addAll(ch);
        LinearLayout list=new LinearLayout(a); list.setOrientation(LinearLayout.VERTICAL); addRows(list, subRows);
        openSub(from, PILL_DEFAULTS[index]+" App").addView(scroll(list), new LinearLayout.LayoutParams(-1, -2));
        if(at!=null) at.requestFocus(); else from.requestFocus();
    }
    /** Hidden apps list in place of the panel; Centre on an app shows it again and the list refills in place. */
    void hiddenList(Item from){
        LinearLayout list=new LinearLayout(a); list.setOrientation(LinearLayout.VERTICAL);
        openSub(from, HIDDEN_APPS).addView(scroll(list), new LinearLayout.LayoutParams(-1, -2));
        fillHidden(list, 0);
    }
    /** (Re)fills the list and focuses row at (clamped); "No hidden apps" when empty. */
    void fillHidden(LinearLayout list, int at){
        list.removeAllViews(); subRows.clear();
        for (String[] ap: a.folders.apps(true)) subRows.add(new Unhide(ap, list));
        if (subRows.isEmpty()) subRows.add(new Item(NO_HIDDEN){ @Override void act(int k){} @Override void value(Canvas c, float w, float h, boolean fo){} });
        addRows(list, subRows);
        subRows.get(Math.min(at, subRows.size()-1)).requestFocus();
    }
    /** PIN changed (set, changed or removed): the rows that apply, summaries, and focus on the row now standing for the PIN. */
    void pinChanged(){ syncSubs(); applyLive(); (a.pin.isSet()?changePin:setPin).requestFocus(); }
    /** Rename field: the on-screen keyboard's Done/Enter saves (an empty name restores the default), Back cancels. */
    void rename(Name from){
        field=nameField(PILL_DEFAULTS[from.index], pillName(from.index), SettingsController.ROW_H, this::closeSub, s->{ a.prefs().edit().putString(pillKey(from.index,"name"), s).apply(); applyLive(); closeSub(); });
        openSub(from, PILL_DEFAULTS[from.index]+" Name").addView(field, new LinearLayout.LayoutParams(-1, a.p(SettingsController.ROW_H)));
        a.searchDim.showKb(field);
    }
    /** White pill text field (Home Tab and folder names), rowH units tall: Done/Enter hands the trimmed text to save, Back cancels. */
    EditText nameField(String hint, String text, float rowH, Runnable cancel, java.util.function.Consumer<String> save){
        EditText f=new EditText(a){
            @Override public boolean onKeyDown(int k, KeyEvent e){
                if (k==KeyEvent.KEYCODE_DPAD_CENTER){ a.searchDim.showKb(this); return true; }
                return super.onKeyDown(k, e);
            }
            @Override public boolean onKeyUp(int k, KeyEvent e){
                if (k==KeyEvent.KEYCODE_DPAD_CENTER) return true;
                return super.onKeyUp(k, e);
            }
            /** Back before the keyboard sees it, so one press cancels instead of only hiding the keyboard. */
            @Override public boolean onKeyPreIme(int k, KeyEvent e){
                if (k!=KeyEvent.KEYCODE_BACK) return super.onKeyPreIme(k, e);
                if (e.getAction()==KeyEvent.ACTION_UP && isAttachedToWindow()) cancel.run();
                return true;
            }
        };
        f.setSingleLine(true); f.setFocusableInTouchMode(true); // like the search field: takes focus even while the window is in touch mode
        f.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        f.setImeOptions(EditorInfo.IME_ACTION_DONE|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        f.setFilters(new InputFilter[]{new InputFilter.LengthFilter(NAME_MAX)});
        f.setHint(hint); f.setText(text); f.setSelection(f.length());
        f.setTextColor(SettingsController.Row.FG_FOCUS); f.setHintTextColor(SettingsController.Row.VALUE);
        a.ts(f, SettingsController.Row.LABEL); f.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        f.setIncludeFontPadding(false); f.setGravity(Gravity.CENTER_VERTICAL); f.setMinHeight(0); f.setMinimumHeight(0);
        int pad=a.p(SettingsController.Row.PAD); f.setPadding(pad, 0, pad, 0);
        GradientDrawable bg=new GradientDrawable(); bg.setColor(Color.WHITE); bg.setCornerRadius(a.p(rowH)/2f); f.setBackground(bg);
        f.setOnEditorActionListener((v, id, ev)->{
            if (ev==null || ev.getAction()==KeyEvent.ACTION_DOWN) save.accept(f.getText().toString().trim());
            return true;
        });
        return f;
    }

    void applyLive(){
        a.applyLauncher(); refreshSummaries();
    }

    boolean key(KeyEvent e){
        int k=e.getKeyCode();
        if (k==KeyEvent.KEYCODE_BACK){ if (e.getAction()==KeyEvent.ACTION_UP){ if (sub!=null) closeSub(); else if(currentPage!=topPage)showPage(currentPage.parent==null?topPage:currentPage.parent,true);else close(); } return true; }
        if (field!=null){ a.superDispatchKey(e); return true; } // rename: keys go to the field only (consumed here so focus never leaves it)
        if (e.getAction()!=KeyEvent.ACTION_DOWN) return true;
        List<Item> rows=sub!=null?subRows:currentPage.rows;
        int i=rows.indexOf(a.getCurrentFocus());
        if (k==KeyEvent.KEYCODE_DPAD_UP || k==KeyEvent.KEYCODE_DPAD_DOWN){
            int step=k==KeyEvent.KEYCODE_DPAD_DOWN?1:-1;
            for (int j=i+step; j>=0 && j<rows.size(); j+=step) if (rows.get(j).getVisibility()==View.VISIBLE){ rows.get(j).requestFocus(); break; }
        }
        else if (i>=0 && (k==KeyEvent.KEYCODE_DPAD_LEFT || k==KeyEvent.KEYCODE_DPAD_RIGHT || (ok(k) && e.getRepeatCount()==0))){ Item row=rows.get(i); if(row.locked())a.unlock.buy(); else row.act(k); }
        return true;
    }

    abstract class Item extends SettingsController.Row {
        Item(String label){ super(LauncherSettings.this.a, label); }
        /** Left/Right or Centre/Enter (k) on the focused row. */
        abstract void act(int k);
        @Override boolean locked(){ return false; }
    }
    class UnlockRow extends Item {
        UnlockRow(){super("Unlock Signature TV");}
        @Override void act(int k){if(ok(k)&&!a.unlock.on())a.unlock.buy();}
        @Override void value(Canvas c,float w,float h,boolean fo){drawRight(c,w,h,fo,fit(a.unlock.status(),w));}
    }
    class CategoryRow extends Item {
        final Page target;
        CategoryRow(Page target){super(target.title);this.target=target;}
        String summary(){return LauncherSettings.this.summary(target);}
        /** Draws anything before the text and returns the width it takes (none by default). */
        float lead(Canvas c,float h,boolean fo){ return 0; }
        @Override void act(int k){if(ok(k)){target.opener=this;showPage(target,false);}}
        @Override void value(Canvas c,float w,float h,boolean fo){ }
        @Override protected void onDraw(Canvas c){
            float w=getWidth(),h=getHeight();boolean fo=isFocused(); if(fo)drawFocus(c,w,h);
            pt.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));pt.setTextSize(a.p(SettingsController.Row.LABEL));pt.setColor(fo?SettingsController.Row.FG_FOCUS:Color.WHITE);
            float left=a.p(SettingsController.Row.PAD)+lead(c,h,fo); pt.setColor(fo?SettingsController.Row.FG_FOCUS:Color.WHITE);
            // Centre the two-line block: title baseline, then the summary below it.
            Paint.FontMetrics tf=pt.getFontMetrics(); pt.setTextSize(a.p(SUMMARY_TEXT)); Paint.FontMetrics sf=pt.getFontMetrics(); pt.setTextSize(a.p(SettingsController.Row.LABEL));
            float block=tf.descent-tf.ascent+a.p(SUMMARY_GAP)+sf.descent-sf.ascent, titleY=(h-block)/2f-tf.ascent;
            c.drawText(label,left,titleY,pt);
            pt.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));pt.setTextSize(a.p(SUMMARY_TEXT));pt.setColor(fo?Color.argb(180,22,22,30):SUMMARY_COLOR);
            String s=summary(); float max=w-left-a.p(CATEGORY_HINT_W); s=android.text.TextUtils.ellipsize(s,pt,max,android.text.TextUtils.TruncateAt.END).toString();
            c.drawText(s,left,titleY+tf.descent+a.p(SUMMARY_GAP)-sf.ascent,pt);
            pt.setTextSize(a.p(SettingsController.Row.LABEL));pt.setColor(fo?SettingsController.Row.FG_FOCUS:SUMMARY_COLOR);if(locked()){drawLock(c,w,h,fo);return;}String hint=NEXT.trim();c.drawText(hint,w-a.p(SettingsController.Row.PAD)-pt.measureText(hint),baseline(h),pt);
        }
    }
    /** Home Tabs list row: Centre opens the tab's page, Left/Right moves the tab one place earlier/later on the home screen and focus follows it; the line under it says what the tab shows (its app, after its name when that differs) and whether it is off. */
    class TabRow extends CategoryRow {
        final int index;
        /** App picture before the text: a banner-shaped tile (units), empty when no app is chosen, dimmed while the tab is off. */
        static final float TILE_W=46f, TILE_H=26f, TILE_CORNER=5f, TILE_GAP=12f; static final int TILE_OFF_ALPHA=110;
        final Path tileClip=new Path(); String iconSrc; android.graphics.drawable.Drawable icon;
        TabRow(Page target,int index){ super(target); this.index=index; }
        @Override float lead(Canvas c,float h,boolean fo){
            String src=pillSrc(index);
            if(!Objects.equals(src,iconSrc)){ iconSrc=src; icon=srcIcon(src); }
            int x=a.p(SettingsController.Row.PAD), w=a.p(TILE_W), th=a.p(TILE_H), y=Math.round((h-th)/2f); float r=a.p(TILE_CORNER);
            int save=c.saveLayerAlpha(x,y,x+w,y+th,pillOn(index)?255:TILE_OFF_ALPHA);
            tileClip.rewind(); tileClip.addRoundRect(x,y,x+w,y+th,r,r,Path.Direction.CW);
            pt.setColor(fo?Color.argb(icon==null?40:215,22,22,30):Color.argb(28,255,255,255)); c.drawPath(tileClip,pt);
            if(icon!=null){ c.clipPath(tileClip); fitDrawable(icon,x,y,w,th); icon.draw(c); }
            c.restoreToCount(save);
            return w+a.p(TILE_GAP);
        }
        @Override void act(int k){
            if(ok(k)){ super.act(k); return; }
            int to=index+(k==KeyEvent.KEYCODE_DPAD_RIGHT?1:-1);
            if(to<0||to>=SegBar.PILL_COUNT||tabLocked(to)) return;
            swapTabs(index,to); currentPage.rows.get(to).requestFocus();
        }
        @Override boolean locked(){ return tabLocked(index); }
        @Override String summary(){
            String src=pillSrc(index), app=src==null?null:srcLabel(src), name=pillName(index);
            if(!pillOn(index)) return app==null?"Off":app+" · Off";
            if(app==null) return CHOOSE_APP;
            return name.equals(app)||name.equals(PILL_DEFAULTS[index])?app:name+" · "+app;
        }
    }
    /** Swaps two tabs' saved settings (on/off, name, app). Values are written out in full, since the "on" default differs per slot. */
    void swapTabs(int x,int y){
        boolean onX=flag(pillKey(x,"on"),x==0), onY=flag(pillKey(y,"on"),y==0);
        String nameX=a.prefs().getString(pillKey(x,"name"),""), nameY=a.prefs().getString(pillKey(y,"name"),"");
        String srcX=a.prefs().getString(pillKey(x,"src"),SRC_LIVE), srcY=a.prefs().getString(pillKey(y,"src"),SRC_LIVE);
        a.prefs().edit().putBoolean(pillKey(x,"on"),onY).putString(pillKey(x,"name"),nameY).putString(pillKey(x,"src"),srcY)
            .putBoolean(pillKey(y,"on"),onX).putString(pillKey(y,"name"),nameX).putString(pillKey(y,"src"),srcX).apply();
        reload(); applyLive();
    }
    boolean tabLocked(int index){ return !a.unlock.on()&&index>=FREE_TABS; }
    /** Switch at the top of a tab's page; the App/Name rows under it hide while it is off. */
    class PillToggle extends Flag {
        final int index;
        final List<Item> subs=new ArrayList<>();
        PillToggle(int index){ super("Show tab", pillKey(index,"on"), index==0, null, null); this.index=index; }
        @Override boolean locked(){ return tabLocked(index); }
        @Override void act(int k){ super.act(k); syncSubs(); }
    }
    class MenuFlag extends Item {
        final String key;
        MenuFlag(String label,String key){ super(label); this.key=key; }
        @Override void act(int k){ a.settings.toggle(key); invalidate(); refreshSummaries(); }
        @Override void value(Canvas c,float w,float h,boolean fo){ drawSwitch(c,w,h,a.prefs().getBoolean(key,SettingsController.PREF_HERO.equals(key)),fo); }
    }
    /** Boolean setting: a switch, or two named values (off/on) when given. */
    class Flag extends Item {
        final String key, off, on; final boolean def;
        Flag(String label, String key, boolean def, String off, String on){ super(label); this.key=key; this.def=def; this.off=off; this.on=on; }
        @Override void act(int k){ a.prefs().edit().putBoolean(key, !flag(key, def)).apply(); invalidate(); applyLive(); }
        @Override void value(Canvas c, float w, float h, boolean fo){ boolean v=flag(key, def); if (off==null) drawSwitch(c, w, h, v, fo); else drawChoice(c, w, h, fo, v?on:off); }
    }
    /** Multi-value setting stored as an int index into labels: Right/Centre step forward, Left steps back, wrapping; the value shows the current label. */
    class Cycle extends Item {
        final String key; final String[] labels;
        Cycle(String label, String key, String[] labels){ super(label); this.key=key; this.labels=labels; }
        /** Saved index; missing or out of range = 0 (the default). */
        int index(){ return Theme.effective(key,a.prefs().getInt(key, 0),labels.length,a.unlock.on()); }
        @Override boolean locked(){ return !a.unlock.on()&&(Theme.PREF_THEME.equals(key)||Theme.PREF_ACCENT.equals(key)); }
        String current(){ return labels[index()]; }
        @Override void act(int k){ int n=labels.length; a.prefs().edit().putInt(key, (index()+(k==KeyEvent.KEYCODE_DPAD_LEFT?n-1:1))%n).apply(); invalidate(); applyLive(); }
        @Override void value(Canvas c, float w, float h, boolean fo){ drawChoice(c, w, h, fo, current()); }
    }
    /** Accent: the choice plus a small swatch dot before it. */
    class AccentCycle extends Cycle {
        AccentCycle(){ super("Accent", Theme.PREF_ACCENT, Theme.ACCENTS); }
        @Override void value(Canvas c, float w, float h, boolean fo){
            float r=a.p(ACCENT_DOT_R), cx=drawChoice(c, w, h, fo, current())-a.p(ACCENT_DOT_GAP)-r;
            pt.setColor(Theme.ACCENT_RGB[index()]); c.drawCircle(cx, h/2, r, pt);
            if (fo){ pt.setStyle(Paint.Style.STROKE); pt.setStrokeWidth(1); pt.setColor(ACCENT_DOT_EDGE); c.drawCircle(cx, h/2, r, pt); pt.setStyle(Paint.Style.FILL); }
        }
    }
    /** Pill row that opens a sub-dialog on Centre; its value carries a › hint. */
    abstract class Link extends Item {
        Link(String what){ super(what); }
        abstract String text();
        abstract void open();
        @Override void act(int k){ if (ok(k)) open(); }
        @Override void value(Canvas c, float w, float h, boolean fo){ drawRight(c, w, h, fo, fit(text(), w)+NEXT); }
    }
    class Name extends Link { final int index;
        Name(int index){ super("Name");this.index=index; }
        @Override String text(){ return pillName(index); }
        @Override void open(){ rename(this); }
    }
    class App extends Link { final int index;
        static final float ICON_GAP=5f;
        App(int index){ super("App");this.index=index; }
        @Override String text(){ return srcLabel(pillSrc(index)); }
        @Override protected void onDraw(Canvas c){ super.onDraw(c); android.graphics.drawable.Drawable d=srcIcon(pillSrc(index)); if(d!=null){ String s=fit(text(), getWidth())+NEXT; int z=a.p(22), gap=a.p(ICON_GAP); float right=getWidth()-a.p(SettingsController.Row.PAD)-pt.measureText(s); int x=Math.round(right-gap-z), y=(getHeight()-z)/2; fitDrawable(d,x,y,z,z); d.draw(c); } }
        @Override void open(){ pick(this); }
    }
    /** Set/Change/Remove PIN: Centre runs the PinLock step, which calls pinChanged() once it is done. */
    class PinLink extends Link {
        final java.util.function.Consumer<Runnable> step;
        PinLink(String label, java.util.function.Consumer<Runnable> step){ super(label); this.step=step; }
        @Override String text(){ return ""; }
        @Override boolean locked(){ return !a.unlock.on(); }
        @Override void open(){ step.accept(LauncherSettings.this::pinChanged); }
    }
    /** Hidden apps list row (icon, name): Centre shows the app again; focused, it hints "Show". */
    class Unhide extends Item {
        final String[] app; final LinearLayout list;
        Unhide(String[] app, LinearLayout list){ super(app[2]); this.app=app; this.list=list; leading=srcIcon(app[0]); }
        @Override void act(int k){ if (!ok(k)) return; int at=subRows.indexOf(this); a.folders.unhide(FolderController.key(app)); applyLive(); fillHidden(list, at); }
        @Override void value(Canvas c, float w, float h, boolean fo){ if (fo) drawRight(c, w, h, fo, SHOW); }
    }
    class FeaturedSource extends Item {
        final String pkg; final LinearLayout list;
        FeaturedSource(String pkg,String label,LinearLayout list){super(label);this.pkg=pkg;this.list=list;leading=srcIcon(pkg);}
        boolean on(){return !a.prefs().getStringSet(PREF_FEATURED_OFF,Collections.<String>emptySet()).contains(pkg);}
        @Override void act(int k){if(!ok(k))return; int at=subRows.indexOf(this); Set<String> off=new HashSet<>(a.prefs().getStringSet(PREF_FEATURED_OFF,Collections.<String>emptySet())); if(on())off.add(pkg);else off.remove(pkg); a.prefs().edit().putStringSet(PREF_FEATURED_OFF,off).apply(); invalidate(); applyFeaturedPrefs(); refillFeatured(list,at);}
        @Override void value(Canvas c,float w,float h,boolean fo){drawSwitch(c,w,h,on(),fo);}
    }
    class FeaturedNew extends Item {
        final LinearLayout list; FeaturedNew(LinearLayout list){super(WHATS_NEW);this.list=list;}
        boolean on(){return a.prefs().getBoolean(PREF_WHATS_NEW,true);}
        @Override void act(int k){if(!ok(k))return;int at=subRows.indexOf(this);a.prefs().edit().putBoolean(PREF_WHATS_NEW,!on()).apply();invalidate();applyFeaturedPrefs();refillFeatured(list,at);}
        @Override void value(Canvas c,float w,float h,boolean fo){drawSwitch(c,w,h,on(),fo);}
    }
    void applyFeaturedPrefs(){if(a.hero==null)return;a.hero.featuredBoundSig="";a.hero.applyFeaturedCache();subFrom.invalidate();refreshSummaries();}
    /** Source picker row: Centre saves it for the pill and returns to the settings list. */
    class Choice extends Item {
        final String src; boolean current;
        Choice(String src, String label){ super(label); this.src=src; leading=srcIcon(src); }
        @Override void act(int k){ if (!ok(k)) return; int index=((App)subFrom).index; String name=label; a.prefs().edit().putString(pillKey(index,"src"), src).putString(pillKey(index,"name"), name).apply(); effectivePillSrc[index]=src; applyLive(); closeSub(); }
        @Override void value(Canvas c, float w, float h, boolean fo){ if (current) drawRight(c, w, h, fo, CHECK); }
    }
    class WallpaperChoice extends Item {
        final String src; final boolean current,locked;
        WallpaperChoice(WallpaperController.Source source){super(source.label);src=source.pkg;current=source.current;locked=source.locked;}
        @Override boolean locked(){ return locked; }
        @Override void act(int k){if(!ok(k))return;if(WallpaperController.PHOTO.equals(src)){a.wallpaper.pickPhoto();return;}a.wallpaper.setSource(src);closeSub();}
        @Override void value(Canvas c,float w,float h,boolean fo){if(current)drawRight(c,w,h,fo,CHECK);}
    }
}
