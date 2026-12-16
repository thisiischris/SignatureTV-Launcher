package com.chris.shieldhome;

import android.graphics.*;
import android.view.*;
import android.widget.*;

/** Shared settings row drawing and Featured/Wallpaper preference behavior. */
class SettingsController {
    static final String PREF_HERO="hero_on", PREF_WALL="wallpaper_on";
    static final float PANEL_PAD=8f, ROW_H=AppGridController.MENU_ROW_H, ROW_GAP=4f, PANEL_R=AppGridController.MENU_R;
    static final int PANEL_EDGE=Color.argb(40,255,255,255);
    final MainActivity a;
    SettingsController(MainActivity a){ this.a=a; }

    boolean heroOn(){ return a.prefs().getBoolean(PREF_HERO, true); }
    boolean wallOn(){ return a.prefs().getBoolean(PREF_WALL, false); }

    void build(){
        if (heroOn() && wallOn()) a.prefs().edit().putBoolean(PREF_WALL, false).apply(); // load: keep hero_on, drop wallpaper
        applyHero();
    }

    /** Featured card off: hide art/text/button/dots (heroG), keep the root background; rows keep their absolute positions. */
    void applyHero(){
        boolean on=heroOn();
        a.heroG.setVisibility(on?View.VISIBLE:View.INVISIBLE);
        if (a.heroBtn!=null) a.heroBtn.setFocusable(on);
        if (on){ if (a.hero.artSkipped) a.hero.showHero(); a.hero.scheduleRotate(); } else a.hero.pauseRotate();
    }
    /** Featured card and Wallpaper are exclusive: turning one on turns the other off; both off = plain background. */
    void toggle(String key){
        boolean on=!a.prefs().getBoolean(key, PREF_HERO.equals(key));
        android.content.SharedPreferences.Editor e=a.prefs().edit().putBoolean(key, on);
        if (on) e.putBoolean(PREF_HERO.equals(key)?PREF_WALL:PREF_HERO, false);
        e.apply();
        applyHero(); a.wallpaper.apply();
        if(a.launcher!=null) a.launcher.refreshMenuFlags();
    }

    /** Shared settings row: label on the left, value() on the right; focus gets a white pill highlight. */
    abstract static class Row extends View {
        static final float SW_W=30f, SW_H=16f, LABEL=12f, PAD=14f, VALUE_MAX=0.5f;
        static final int FG_FOCUS=Color.rgb(22,22,30), VALUE=Color.argb(170,255,255,255);
        static final String PREV="\u2039  ", NEXT="  \u203A";
        final MainActivity a; final String label; final android.text.TextPaint pt=new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
        Row(MainActivity a, String label){ super(a); this.a=a; this.label=label; setFocusable(true); setClickable(true); pt.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL)); }
        abstract void value(Canvas c, float w, float h, boolean fo);
        @Override protected void onFocusChanged(boolean f, int d, Rect r){ super.onFocusChanged(f,d,r); invalidate(); }
        /** v107: sub-rows (a pill's Name/Shows) are drawn slightly dimmer. */
        boolean sub;
        boolean locked(){ return false; }
        android.graphics.drawable.Drawable leading;
        void drawLeading(Canvas c,float x,float y,float box){
            int iw=leading.getIntrinsicWidth(), ih=leading.getIntrinsicHeight();
            if(iw<=0||ih<=0){ leading.setBounds(Math.round(x),Math.round(y),Math.round(x+box),Math.round(y+box)); }
            else { float scale=Math.min(box/iw,box/ih); float dw=iw*scale, dh=ih*scale; float l=x+(box-dw)/2f,t=y+(box-dh)/2f; leading.setBounds(Math.round(l),Math.round(t),Math.round(l+dw),Math.round(t+dh)); }
            leading.draw(c);
        }
        @Override protected void onDraw(Canvas c){
            float w=getWidth(), h=getHeight(); boolean fo=isFocused();
            int alpha=c.saveLayerAlpha(0, 0, w, h, sub && !fo?Math.round(255*LauncherSettings.SUB_ALPHA):255);
            if (fo) drawFocus(c, w, h);
            pt.setColor(fo?FG_FOCUS:Color.WHITE); pt.setTextSize(a.p(LABEL));
            float left=a.p(PAD);
            if (leading!=null){ int d=a.p(26); drawLeading(c,left,(h-d)/2f,d); left+=a.p(34); }
            c.drawText(label, left, baseline(h), pt);
            if(locked()) drawLock(c,w,h,fo); else value(c, w, h, fo);
            c.restoreToCount(alpha);
        }
        /** Focused row pill: white, or lightly tinted by the accent (Theme.rowFocus). */
        void drawFocus(Canvas c, float w, float h){ pt.setColor(a.theme.rowFocus()); c.drawRoundRect(0,0,w,h,h/2,h/2,pt); }
        float baseline(float h){ Paint.FontMetrics fm=pt.getFontMetrics(); return h/2-(fm.ascent+fm.descent)/2; }
        void drawSwitch(Canvas c, float w, float h, boolean on, boolean fo){
            float sw=a.p(SW_W), sh=a.p(SW_H), sx=w-a.p(PAD)-sw, sy=(h-sh)/2;
            pt.setColor(on?Color.rgb(52,199,89):(fo?Color.argb(60,22,22,30):Color.argb(70,255,255,255)));
            c.drawRoundRect(sx, sy, sx+sw, sy+sh, sh/2, sh/2, pt);
            float kr=sh/2-a.p(2), kx=on?sx+sw-sh/2:sx+sh/2;
            pt.setColor(Color.WHITE); c.drawCircle(kx, sy+sh/2, kr, pt);
        }
        /** Right-aligned value text; returns its left edge. */
        float drawRight(Canvas c, float w, float h, boolean fo, String s){ pt.setColor(fo?FG_FOCUS:VALUE); float x=w-a.p(PAD)-pt.measureText(s); c.drawText(s, x, baseline(h), pt); return x; }
        /** Value text ellipsized to VALUE_MAX of the row. */
        String fit(String s, float w){ return android.text.TextUtils.ellipsize(s, pt, w*VALUE_MAX, android.text.TextUtils.TruncateAt.END).toString(); }
        /** Choice value; focused rows add ‹ › to hint Left/Right. */
        float drawChoice(Canvas c, float w, float h, boolean fo, String s){
            String v=fit(s, w);
            return drawRight(c, w, h, fo, fo?PREV+v+NEXT:v);
        }
        void drawLock(Canvas c,float w,float h,boolean fo){
            pt.setColor(fo?FG_FOCUS:VALUE); pt.setStyle(Paint.Style.STROKE); pt.setStrokeWidth(a.p(1.2f));
            float x=w-a.p(PAD)-a.p(10), y=h/2f, r=a.p(3f);
            c.drawArc(x-r,y-r*1.8f,x+r,y+r*0.4f,180,180,false,pt);
            pt.setStyle(Paint.Style.FILL); c.drawRoundRect(x-r-a.p(1f),y-a.p(1f),x+r+a.p(1f),y+a.p(5f),a.p(1f),a.p(1f),pt);
        }
    }

}
