package com.chris.shieldhome;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.util.*;

/** v105: Launcher settings page: full screen over home, opened from its own tile at the end of the app grid. Owns the d-pad while open: Up/Down between rows,
 *  Left/Right or Centre change the value, Back returns home (focus back on the tile) and applies the changes. Defaults match the pre-settings behaviour. */
class LauncherSettings {
    static final String PREF_TEMP_C="temp_c", PREF_CLOCK_24="clock_24", PREF_WX="show_wx", PREF_LIVE="show_live";
    static final String[] PREF_SLOT_ON={"pill1_on","pill2_on"}, PREF_SLOT_SRC={"pill1_src","pill2_src"};
    /** Extra pill sources: the built-in tabs are stored as these tokens, apps as their package name. */
    static final String SRC_PLAY="@play", SRC_LIVE="@live";
    static final float W=300f, TITLE=13f, TITLE_H=34f;
    static final long FADE_MS=200;
    /** Data-source credit under the rows (MET Norway licence attribution); not focusable. */
    static final String CREDIT="Weather data from MET Norway";
    static final float CREDIT_H=18f, CREDIT_TEXT=8.5f;
    static final int CREDIT_COLOR=Color.argb(110,255,255,255);
    /** App-grid tile that opens the page. TILE_KEY is its view tag and saved-order key; it is not a package name, so it is never handed to package APIs. */
    static final String TILE_KEY="@launcher", TILE_LABEL="Launcher Settings";
    /** The tile's home-grid entry, in the {package, class, label} shape of apps() (which never contains it). */
    static final String[] TILE_APP={TILE_KEY, "", TILE_LABEL};
    static boolean isTile(String[] app){ return TILE_KEY.equals(app[0]); }
    final MainActivity a; final List<Item> items=new ArrayList<>(); FrameLayout screen; List<String[]> choices; boolean open;
    LauncherSettings(MainActivity a){ this.a=a; }

    boolean flag(String key, boolean def){ return a.prefs().getBoolean(key, def); }
    boolean clock24(){ return flag(PREF_CLOCK_24, false); }
    boolean weatherOn(){ return flag(PREF_WX, true); }
    boolean liveOn(){ return flag(PREF_LIVE, true); }
    /** wx_t is stored in °F. */
    String temp(int f){ return flag(PREF_TEMP_C, false) ? Math.round((f-32)*5f/9f)+"°C" : f+"°F"; }

    /** {source, label}: the two built-in tabs, then the launchable apps (app grid list). */
    List<String[]> choices(){
        List<String[]> o=new ArrayList<>();
        o.add(new String[]{SRC_PLAY, SegBar.PLAY}); o.add(new String[]{SRC_LIVE, SegBar.LIVE});
        for (String[] ap: a.apps()) o.add(new String[]{ap[0], ap[2]});
        return o;
    }
    /** Saved source's index; an unknown source (app uninstalled) falls back to the first choice. */
    int srcIdx(List<String[]> ch, int slot){
        String s=a.prefs().getString(PREF_SLOT_SRC[slot], SRC_PLAY);
        for (int i=0;i<ch.size();i++) if (ch.get(i)[0].equals(s)) return i;
        return 0;
    }
    /** Extra pill i as {source, label}, or null when off. */
    String[] slot(int i){
        if (!flag(PREF_SLOT_ON[i], false)) return null;
        List<String[]> ch=choices(); return ch.get(srcIdx(ch, i));
    }

    void build(){
        screen=new FrameLayout(a); screen.setBackgroundColor(MainActivity.BG); screen.setVisibility(View.GONE);
        LinearLayout panel=new LinearLayout(a); panel.setOrientation(LinearLayout.VERTICAL);
        int pd=a.p(SettingsController.PANEL_PAD); panel.setPadding(pd, 0, pd, pd);
        GradientDrawable bg=new GradientDrawable(); bg.setColor(SettingsController.PANEL_FILL); bg.setCornerRadius(a.p(SettingsController.PANEL_R)); bg.setStroke(1, SettingsController.PANEL_EDGE);
        panel.setBackground(bg);
        TextView title=a.text("Launcher settings", TITLE, Color.WHITE, "sans-serif"); title.setGravity(Gravity.CENTER);
        panel.addView(title, new LinearLayout.LayoutParams(-1, a.p(TITLE_H)));
        items.add(new Flag("Temperature", PREF_TEMP_C, false, "°F", "°C"));
        items.add(new Flag("Clock", PREF_CLOCK_24, false, "12-hour", "24-hour"));
        items.add(new Flag("Show weather", PREF_WX, true, null, null));
        items.add(new Flag("Show Live TV tab", PREF_LIVE, true, null, null));
        for (int i=0;i<SegBar.SLOTS;i++){ items.add(new Flag("Extra pill "+(i+1), PREF_SLOT_ON[i], false, null, null)); items.add(new Source(i)); }
        for (int i=0;i<items.size();i++){
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1, a.p(SettingsController.ROW_H)); if (i>0) lp.topMargin=a.p(SettingsController.ROW_GAP);
            panel.addView(items.get(i), lp);
        }
        TextView credit=a.text(CREDIT, CREDIT_TEXT, CREDIT_COLOR, "sans-serif"); credit.setGravity(Gravity.CENTER); credit.setFocusable(false);
        panel.addView(credit, new LinearLayout.LayoutParams(-1, a.p(CREDIT_H)));
        screen.addView(panel, a.lp(a.p(W), -2, Gravity.CENTER, 0, 0, 0, 0));
        a.root.addView(screen, new FrameLayout.LayoutParams(-1, -1));
    }

    void show(){
        if (open) return;
        open=true; choices=choices();
        screen.animate().cancel(); screen.setAlpha(0f); screen.setVisibility(View.VISIBLE); screen.bringToFront();
        screen.animate().alpha(1f).setDuration(FADE_MS).start();
        items.get(0).requestFocus();
    }
    void close(){
        if (!open) return;
        open=false;
        a.applyLauncher();
        View tile=a.homeGrid.findViewWithTag(TILE_KEY); if (tile!=null) tile.requestFocus();
        screen.animate().alpha(0f).setDuration(FADE_MS).withEndAction(()->{ if (!open) screen.setVisibility(View.GONE); }).start();
    }

    boolean key(KeyEvent e){
        int k=e.getKeyCode();
        if (k==KeyEvent.KEYCODE_BACK){ if (e.getAction()==KeyEvent.ACTION_UP) close(); return true; }
        if (e.getAction()!=KeyEvent.ACTION_DOWN) return true;
        int i=items.indexOf(a.getCurrentFocus());
        boolean ok=k==KeyEvent.KEYCODE_DPAD_CENTER || k==KeyEvent.KEYCODE_ENTER;
        if (k==KeyEvent.KEYCODE_DPAD_UP || k==KeyEvent.KEYCODE_DPAD_DOWN) items.get(Math.max(0, Math.min(items.size()-1, i+(k==KeyEvent.KEYCODE_DPAD_DOWN?1:-1)))).requestFocus();
        else if (i>=0 && (k==KeyEvent.KEYCODE_DPAD_LEFT || k==KeyEvent.KEYCODE_DPAD_RIGHT || (ok && e.getRepeatCount()==0))) items.get(i).change(k==KeyEvent.KEYCODE_DPAD_LEFT?-1:1);
        return true;
    }

    abstract class Item extends SettingsController.Row {
        Item(String label){ super(LauncherSettings.this.a, label); }
        abstract void change(int dir);
    }
    /** Boolean setting: a switch, or two named values (off/on) when given. */
    class Flag extends Item {
        final String key, off, on; final boolean def;
        Flag(String label, String key, boolean def, String off, String on){ super(label); this.key=key; this.def=def; this.off=off; this.on=on; }
        @Override void change(int dir){ a.prefs().edit().putBoolean(key, !flag(key, def)).apply(); invalidate(); }
        @Override void value(Canvas c, float w, float h, boolean fo){ boolean v=flag(key, def); if (off==null) drawSwitch(c, w, h, v, fo); else drawChoice(c, w, h, fo, v?on:off); }
    }
    /** What extra pill `slot` shows: cycles through choices(). */
    class Source extends Item {
        final int slot;
        Source(int slot){ super("Pill "+(slot+1)+" shows"); this.slot=slot; }
        @Override void change(int dir){ int n=choices.size(); a.prefs().edit().putString(PREF_SLOT_SRC[slot], choices.get((srcIdx(choices, slot)+dir+n)%n)[0]).apply(); invalidate(); }
        @Override void value(Canvas c, float w, float h, boolean fo){ drawChoice(c, w, h, fo, choices.get(srcIdx(choices, slot))[1]); }
    }
    /** Tile icon: minimal gear (ring + spokes, the brightness pill's glyph), sized to its bounds. */
    static class GearIcon extends Drawable {
        static final int SPOKES=8;
        static final float RING=0.23f, SPOKE_IN=0.31f, SPOKE_OUT=0.42f, STROKE=0.065f; // fractions of the icon size
        final Paint pt=new Paint(Paint.ANTI_ALIAS_FLAG);
        GearIcon(int color){ pt.setColor(color); pt.setStyle(Paint.Style.STROKE); pt.setStrokeCap(Paint.Cap.ROUND); }
        @Override public void draw(Canvas c){
            Rect b=getBounds(); float s=Math.min(b.width(), b.height()), cx=b.exactCenterX(), cy=b.exactCenterY();
            pt.setStrokeWidth(s*STROKE); c.drawCircle(cx, cy, s*RING, pt);
            for (int i=0;i<SPOKES;i++){ double r=2*Math.PI*i/SPOKES; float dx=(float)Math.cos(r)*s, dy=(float)Math.sin(r)*s; c.drawLine(cx+dx*SPOKE_IN, cy+dy*SPOKE_IN, cx+dx*SPOKE_OUT, cy+dy*SPOKE_OUT, pt); }
        }
        @Override public void setAlpha(int al){ pt.setAlpha(al); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter cf){ pt.setColorFilter(cf); invalidateSelf(); }
        @Override public int getOpacity(){ return PixelFormat.TRANSLUCENT; }
    }
}
