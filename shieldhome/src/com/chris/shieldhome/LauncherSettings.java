package com.chris.shieldhome;

import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.*;

/** v105: Launcher settings page, opened from its own tile at the end of the app grid. v106: shown over a translucent scrim so the launcher stays visible behind.
 *  Owns the d-pad while open: Up/Down between rows, Left/Right or Centre change a switch/choice, Centre on a pill's name or source opens the rename field
 *  or the source picker in place of the page; Back closes that, then Back returns home (focus back on the tile) and applies the changes.
 *  Defaults match the pre-settings behaviour. */
class LauncherSettings {
    static final String PREF_TEMP_C="temp_c", PREF_CLOCK_24="clock_24", PREF_WX="show_wx";
    /** v106: tab-bar pill n (1..SegBar.PILLS) is saved as PREF_PILL+n+ON/NAME/SRC. New keys: the v104/v105 extra-pill prefs (pill1_on, pill1_src, ...) are ignored. */
    static final String PREF_PILL="tab_pill", ON="_on", NAME="_name", SRC="_src";
    /** Pill source for the built-in Live TV content; any other source is an app package, launched on Centre. */
    static final String SRC_LIVE="@live";
    /** Default pill names (an empty name falls back to these); their count sets SegBar.PILLS. */
    static final String[] PILL_DEFAULT={SegBar.LIVE, "Pill 2", "Pill 3"};
    static final int NAME_MAX=20;
    static final float SUB_INDENT=14f, SUB_ALPHA=0.75f;
    static final float W=300f, TITLE=13f, TITLE_H=34f, EDGE=16f; // EDGE: min gap to the screen top/bottom; taller panels scroll
    static final long FADE_MS=200;
    /** Scrim over the launcher, and the panel fill (more opaque than the quick menu's so the rows stay readable over the home screen). */
    static final int SCRIM=Color.argb(140,0,0,0), FILL=Color.argb(225,40,38,52);
    /** Marks the current choice in the source picker. */
    static final String CHECK="✓";
    /** Data-source credit under the rows (MET Norway licence attribution); not focusable. */
    static final String CREDIT="Weather data from MET Norway";
    static final float CREDIT_H=18f, CREDIT_TEXT=8.5f;
    static final int CREDIT_COLOR=Color.argb(110,255,255,255);
    /** App-grid tile that opens the page. TILE_KEY is its view tag and saved-order key; it is not a package name, so it is never handed to package APIs. */
    static final String TILE_KEY="@launcher", TILE_LABEL="Launcher Settings";
    /** The tile's home-grid entry, in the {package, class, label} shape of apps() (which never contains it). */
    static final String[] TILE_APP={TILE_KEY, "", TILE_LABEL};
    static boolean isTile(String[] app){ return TILE_KEY.equals(app[0]); }
    static boolean ok(int k){ return k==KeyEvent.KEYCODE_DPAD_CENTER || k==KeyEvent.KEYCODE_ENTER; }
    final MainActivity a; final List<Item> items=new ArrayList<>(), subRows=new ArrayList<>();
    FrameLayout screen; ScrollView page; boolean open;
    /** Open sub-dialog (source picker or rename field) shown in place of the page, the row that opened it, and the rename field; null when none. */
    LinearLayout sub; Item subFrom; EditText field;
    LauncherSettings(MainActivity a){ this.a=a; }

    boolean flag(String key, boolean def){ return a.prefs().getBoolean(key, def); }
    boolean clock24(){ return flag(PREF_CLOCK_24, false); }
    boolean weatherOn(){ return flag(PREF_WX, true); }
    /** wx_t is stored in °F. */
    String temp(int f){ return flag(PREF_TEMP_C, false) ? Math.round((f-32)*5f/9f)+"°C" : f+"°F"; }

    static String pillKey(int i, String part){ return PREF_PILL+(i+1)+part; }
    static String pillLabel(int i){ return "Pill "+(i+1); }
    /** v107: every pill has a toggle; Pill 1 defaults on (so the default screen is unchanged), Pills 2 and 3 off. */
    boolean pillOn(int i){ return flag(pillKey(i, ON), i==0); }
    String pillName(int i){ String n=a.prefs().getString(pillKey(i, NAME), "").trim(); return n.isEmpty() ? PILL_DEFAULT[i] : n; }
    /** Saved source; an app that is no longer installed/launchable falls back to Live TV. */
    String pillSrc(int i){ String s=a.prefs().getString(pillKey(i, SRC), SRC_LIVE); return appLabel(s)!=null ? s : SRC_LIVE; }
    /** Label of a launchable app (app grid list), or null. */
    String appLabel(String pkg){ for (String[] ap: a.apps()) if (ap[0].equals(pkg)) return ap[2]; return null; }
    String srcLabel(String src){ return SRC_LIVE.equals(src) ? SegBar.LIVE : appLabel(src); }
    android.graphics.drawable.Drawable srcIcon(String src){
        if (SRC_LIVE.equals(src)) return new android.graphics.drawable.Drawable(){ final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG); @Override public void draw(Canvas c){ Rect b=getBounds(); float sw=a.p(1.5f), stand=a.p(3), base=b.bottom-stand-sw; p.setColor(Color.argb(190,255,255,255)); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(sw); c.drawRoundRect(b.left,b.top,b.right,base,a.p(4),a.p(4),p); c.drawLine(b.centerX(),base,b.centerX(),b.bottom-sw,p); c.drawLine(b.left+a.p(5),b.bottom-sw,b.right-a.p(5),b.bottom-sw,p); p.setStyle(Paint.Style.FILL); c.drawCircle(b.centerX(),b.centerY()-stand/2,Math.min(a.p(2), Math.max(1,(base-b.top)/5)),p); } @Override public void setAlpha(int x){} @Override public void setColorFilter(android.graphics.ColorFilter f){} @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;} };
        try { android.content.Intent li=a.pm.getLeanbackLaunchIntentForPackage(src); android.graphics.drawable.Drawable d=a.pm.getApplicationBanner(src); if(d==null&&li!=null)d=a.pm.getActivityBanner(li); if(d==null)d=a.pm.getApplicationIcon(src); return d; } catch(Exception e){ return null; }
    }

    void build(){
        screen=new FrameLayout(a); screen.setBackgroundColor(SCRIM); screen.setVisibility(View.GONE);
        LinearLayout panel=panel("Launcher settings");
        items.add(new Flag("Temperature", PREF_TEMP_C, false, "°F", "°C"));
        items.add(new Flag("Clock", PREF_CLOCK_24, false, "12-hour", "24-hour"));
        items.add(new Flag("Show weather", PREF_WX, true, null, null));
        addRows(panel, items);
        for (int i=0;i<SegBar.PILLS;i++){
            PillToggle t=new PillToggle(i); items.add(t); addRow(panel, t, false);
            for (Item sub: new Item[]{new Name(i), new App(i)}){ items.add(sub); t.subs.add(sub); addRow(panel, sub, true); }
        }
        syncSubs();
        TextView credit=a.text(CREDIT, CREDIT_TEXT, CREDIT_COLOR, "sans-serif"); credit.setGravity(Gravity.CENTER); credit.setFocusable(false);
        panel.addView(credit, new LinearLayout.LayoutParams(-1, a.p(CREDIT_H)));
        page=scroll(panel);
        screen.addView(page, centred());
        a.root.addView(screen, new FrameLayout.LayoutParams(-1, -1));
    }
    /** Rounded panel with a centred title; the page and the sub-dialogs share it. */
    LinearLayout panel(String title){
        LinearLayout p=new LinearLayout(a); p.setOrientation(LinearLayout.VERTICAL);
        int pd=a.p(SettingsController.PANEL_PAD); p.setPadding(pd, 0, pd, pd);
        GradientDrawable bg=new GradientDrawable(); bg.setColor(FILL); bg.setCornerRadius(a.p(SettingsController.PANEL_R)); bg.setStroke(1, SettingsController.PANEL_EDGE);
        p.setBackground(bg);
        TextView t=a.text(title, TITLE, Color.WHITE, "sans-serif"); t.setGravity(Gravity.CENTER);
        p.addView(t, new LinearLayout.LayoutParams(-1, a.p(TITLE_H)));
        return p;
    }
    void addRows(LinearLayout into, List<Item> rows){ for (Item r: rows) addRow(into, r, false); }
    /** Adds a row under the previous one; sub = a pill's Name/Shows row, indented so it reads as belonging to the toggle above. */
    void addRow(LinearLayout into, Item r, boolean sub){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1, a.p(SettingsController.ROW_H));
        if (into.getChildCount()>1) lp.topMargin=a.p(SettingsController.ROW_GAP); // child 0 is the title
        if (sub){ lp.leftMargin=a.p(SUB_INDENT); r.sub=true; }
        into.addView(r, lp);
    }
    /** Shows each pill's Name/Shows rows only while that pill is on. */
    void syncSubs(){ for (Item it: items) if (it instanceof PillToggle) for (Item s: ((PillToggle)it).subs) s.setVisibility(pillOn(((PillToggle)it).pill)?View.VISIBLE:View.GONE); }
    /** Scrolls when taller than the screen; focusing a row scrolls it into view. */
    ScrollView scroll(View content){ ScrollView s=new ScrollView(a); s.setVerticalScrollBarEnabled(false); s.addView(content); return s; }
    FrameLayout.LayoutParams centred(){ return a.lp(a.p(W), -2, Gravity.CENTER, 0, a.p(EDGE), 0, a.p(EDGE)); }

    void show(){
        if (open) return;
        open=true;
        screen.animate().cancel(); screen.setAlpha(0f); screen.setVisibility(View.VISIBLE); screen.bringToFront();
        screen.animate().alpha(1f).setDuration(FADE_MS).start();
        for (Item it: items) it.invalidate(); // pill sources may have changed with installs/uninstalls
        syncSubs();
        items.get(0).requestFocus();
    }
    void close(){
        if (!open) return;
        open=false;
        a.applyLauncher();
        View tile=a.homeGrid.findViewWithTag(TILE_KEY); if (tile!=null) tile.requestFocus();
        screen.animate().alpha(0f).setDuration(FADE_MS).withEndAction(()->{ if (!open) screen.setVisibility(View.GONE); }).start();
    }

    /** Shows a sub-dialog panel in place of the page; Back (or a pick/save) returns to the row that opened it. */
    LinearLayout openSub(Item from, String title){
        subFrom=from; page.setVisibility(View.INVISIBLE);
        sub=panel(title); screen.addView(sub, centred());
        return sub;
    }
    void closeSub(){
        if (field!=null) a.searchDim.hideKb(field);
        screen.removeView(sub); sub=null; field=null; subRows.clear();
        page.setVisibility(View.VISIBLE); subFrom.invalidate(); subFrom.requestFocus();
    }
    /** Source picker: built-in Live TV, then the launchable apps; the current source is ticked and focused. */
    void pick(App from){
        List<Choice> ch=new ArrayList<>(); ch.add(new Choice(from.pill, SRC_LIVE, SegBar.LIVE));
        for (String[] ap: a.apps()) ch.add(new Choice(from.pill, ap[0], ap[2]));
        String src=pillSrc(from.pill); Choice at=ch.get(0);
        for (Choice c: ch) if (c.src.equals(src)){ at=c; break; }
        at.current=true; subRows.addAll(ch);
        LinearLayout list=new LinearLayout(a); list.setOrientation(LinearLayout.VERTICAL); addRows(list, subRows);
        openSub(from, pillLabel(from.pill)+" App").addView(scroll(list), new LinearLayout.LayoutParams(-1, -2));
        at.requestFocus();
    }
    /** Rename field: the on-screen keyboard's Done/Enter saves (an empty name restores the default), Back cancels. */
    void rename(Name from){
        field=new EditText(a){
            /** Back before the keyboard sees it, so one press cancels instead of only hiding the keyboard. */
            @Override public boolean onKeyPreIme(int k, KeyEvent e){
                if (k!=KeyEvent.KEYCODE_BACK) return super.onKeyPreIme(k, e);
                if (e.getAction()==KeyEvent.ACTION_UP && field==this) closeSub();
                return true;
            }
        };
        field.setSingleLine(true); field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(NAME_MAX)});
        field.setHint(PILL_DEFAULT[from.pill]); field.setText(pillName(from.pill)); field.setSelection(field.length());
        field.setTextColor(SettingsController.Row.FG_FOCUS); field.setHintTextColor(SettingsController.Row.VALUE);
        a.ts(field, SettingsController.Row.LABEL); field.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        field.setIncludeFontPadding(false); field.setGravity(Gravity.CENTER_VERTICAL); field.setMinHeight(0); field.setMinimumHeight(0);
        int pad=a.p(SettingsController.Row.PAD); field.setPadding(pad, 0, pad, 0);
        GradientDrawable bg=new GradientDrawable(); bg.setColor(Color.WHITE); bg.setCornerRadius(a.p(SettingsController.ROW_H)/2f); field.setBackground(bg);
        field.setOnEditorActionListener((v, id, ev)->{
            if (ev==null || ev.getAction()==KeyEvent.ACTION_DOWN){
                a.prefs().edit().putString(pillKey(from.pill, NAME), field.getText().toString().trim()).apply();
                closeSub();
            }
            return true;
        });
        openSub(from, pillLabel(from.pill)+" Name").addView(field, new LinearLayout.LayoutParams(-1, a.p(SettingsController.ROW_H)));
        a.searchDim.showKb(field);
    }

    boolean key(KeyEvent e){
        int k=e.getKeyCode();
        if (k==KeyEvent.KEYCODE_BACK){ if (e.getAction()==KeyEvent.ACTION_UP){ if (sub!=null) closeSub(); else close(); } return true; }
        if (field!=null){ a.superDispatchKey(e); return true; } // rename: keys go to the field only (consumed here so focus never leaves it)
        if (e.getAction()!=KeyEvent.ACTION_DOWN) return true;
        List<Item> rows=sub!=null?subRows:items;
        int i=rows.indexOf(a.getCurrentFocus());
        if (k==KeyEvent.KEYCODE_DPAD_UP || k==KeyEvent.KEYCODE_DPAD_DOWN){
            int step=k==KeyEvent.KEYCODE_DPAD_DOWN?1:-1;
            for (int j=i+step; j>=0 && j<rows.size(); j+=step) if (rows.get(j).getVisibility()==View.VISIBLE){ rows.get(j).requestFocus(); break; }
        }
        else if (i>=0 && (k==KeyEvent.KEYCODE_DPAD_LEFT || k==KeyEvent.KEYCODE_DPAD_RIGHT || (ok(k) && e.getRepeatCount()==0))) rows.get(i).act(k);
        return true;
    }

    abstract class Item extends SettingsController.Row {
        Item(String label){ super(LauncherSettings.this.a, label); }
        /** Left/Right or Centre/Enter (k) on the focused row. */
        abstract void act(int k);
    }
    /** v107: pill on/off toggle; its Name/Shows sub-rows follow it and appear only while it is on. Focus stays on the toggle when it is turned off. */
    class PillToggle extends Flag {
        final int pill; final List<Item> subs=new ArrayList<>();
        PillToggle(int pill){ super(pillLabel(pill), pillKey(pill, ON), pill==0, null, null); this.pill=pill; }
        @Override void act(int k){ super.act(k); syncSubs(); }
    }
    /** Boolean setting: a switch, or two named values (off/on) when given. */
    class Flag extends Item {
        final String key, off, on; final boolean def;
        Flag(String label, String key, boolean def, String off, String on){ super(label); this.key=key; this.def=def; this.off=off; this.on=on; }
        @Override void act(int k){ a.prefs().edit().putBoolean(key, !flag(key, def)).apply(); invalidate(); }
        @Override void value(Canvas c, float w, float h, boolean fo){ boolean v=flag(key, def); if (off==null) drawSwitch(c, w, h, v, fo); else drawChoice(c, w, h, fo, v?on:off); }
    }
    /** Pill row that opens a sub-dialog on Centre; its value carries a › hint. */
    abstract class Link extends Item {
        final int pill;
        Link(int pill, String what){ super(what); this.pill=pill; }
        abstract String text();
        abstract void open();
        @Override void act(int k){ if (ok(k)) open(); }
        @Override void value(Canvas c, float w, float h, boolean fo){ drawRight(c, w, h, fo, fit(text(), w)+NEXT); }
    }
    class Name extends Link {
        Name(int pill){ super(pill, "Name"); }
        @Override String text(){ return pillName(pill); }
        @Override void open(){ rename(this); }
    }
    class App extends Link {
        static final float ICON_GAP=5f;
        App(int pill){ super(pill, "App"); }
        @Override String text(){ return srcLabel(pillSrc(pill)); }
        @Override protected void onDraw(Canvas c){ super.onDraw(c); android.graphics.drawable.Drawable d=srcIcon(pillSrc(pill)); if(d!=null){ String s=fit(text(), getWidth())+NEXT; int z=a.p(22), gap=a.p(ICON_GAP); float right=getWidth()-a.p(SettingsController.Row.PAD)-pt.measureText(s); int x=Math.round(right-gap-z), y=(getHeight()-z)/2; fitDrawable(d,x,y,z,z); d.draw(c); } }
        void fitDrawable(android.graphics.drawable.Drawable d,int x,int y,int w,int h){ int iw=d.getIntrinsicWidth(), ih=d.getIntrinsicHeight(); if(iw<=0||ih<=0){d.setBounds(x,y,x+w,y+h);return;} float scale=Math.min(w/(float)iw,h/(float)ih); int dw=Math.round(iw*scale), dh=Math.round(ih*scale); int l=x+(w-dw)/2,t=y+(h-dh)/2; d.setBounds(l,t,l+dw,t+dh); }
        @Override void open(){ pick(this); }
    }
    /** Source picker row: Centre saves it for the pill and returns to the page. */
    class Choice extends Item {
        final int pill; final String src; boolean current;
        Choice(int pill, String src, String label){ super(label); this.pill=pill; this.src=src; leading=srcIcon(src); }
        @Override void act(int k){ if (!ok(k)) return; a.prefs().edit().putString(pillKey(pill, SRC), src).apply(); closeSub(); }
        @Override void value(Canvas c, float w, float h, boolean fo){ if (current) drawRight(c, w, h, fo, CHECK); }
    }
}
