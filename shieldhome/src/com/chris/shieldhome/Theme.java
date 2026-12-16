package com.chris.shieldhome;

import android.content.SharedPreferences;
import android.graphics.Color;

/** v117: Appearance presets (quiet dark surfaces) and the accent colour. Prefs are read in load() only; drawing uses the cached values.
 *  Signature + White reproduce the pre-theme colours exactly. */
class Theme {
    static final String PREF_THEME="theme", PREF_ACCENT="accent";
    static final String[] THEMES={"Signature","Midnight","Slate","Warm"};
    /** Per preset: full-screen tint over the plain background, glass surface (pills, tab track, lock buttons, hero dots), its focused/brighter fill,
     *  settings panel body and the top of the settings header gradient (the bottom matches the panel body). */
    static final int[] TINT={Color.TRANSPARENT, Color.argb(110,0,0,6), Color.argb(30,140,155,175), Color.argb(34,80,46,22)};
    static final int[] SURFACE_RGB={Color.rgb(60,58,75), Color.rgb(40,40,50), Color.rgb(66,72,84), Color.rgb(70,60,58)};
    static final int[] SURFACE_FOCUS_RGB={Color.rgb(102,100,119), Color.rgb(84,84,98), Color.rgb(108,116,130), Color.rgb(114,102,98)};
    static final int[] PANEL_RGB={Color.rgb(36,34,47), Color.rgb(18,18,24), Color.rgb(38,43,52), Color.rgb(42,35,33)};
    static final int[] HEADER_RGB={Color.rgb(21,20,29), Color.rgb(8,8,12), Color.rgb(24,28,35), Color.rgb(25,20,19)};
    static final int SURFACE_A=140, SURFACE_FOCUS_A=185, PANEL_A=232, SUB_A=248;
    /** Accent swatches (also the dot in the Accent row); muted so dark text stays readable on the tinted highlights. WHITE keeps today's highlights. */
    static final String[] ACCENTS={"White","Blue","Teal","Amber","Rose","Violet"};
    static final int[] ACCENT_RGB={Color.WHITE, MainActivity.FOCUS, Color.rgb(72,190,178), Color.rgb(232,180,96), Color.rgb(232,134,152), Color.rgb(162,138,232)};
    static final int WHITE=0;
    /** Untinted highlights: tab-bar selection and the focused settings row; a non-white accent blends ACCENT_MIX of its swatch into them. */
    static final int TAB_HIGHLIGHT=Color.rgb(229,227,228), ROW_FOCUS=Color.argb(240,255,255,255);
    static final float ACCENT_MIX=0.45f;
    private int theme=-1, accent=-1, bgTint, surface, surfaceFocus, surfaceRgb, panelFill, subFill, headerTop, accentRgb, tabHighlight, rowFocus;

    /** Re-reads the prefs; true when the theme or accent changed (the caller then refreshes the views). */
    boolean load(SharedPreferences prefs, boolean unlocked){
        int t=effective(PREF_THEME,prefs.getInt(PREF_THEME,0),THEMES.length,unlocked), ac=effective(PREF_ACCENT,prefs.getInt(PREF_ACCENT,WHITE),ACCENTS.length,unlocked);
        if (t==theme && ac==accent) return false;
        theme=t; accent=ac;
        bgTint=TINT[t]; surfaceRgb=SURFACE_RGB[t]; surface=alpha(SURFACE_A,surfaceRgb); surfaceFocus=alpha(SURFACE_FOCUS_A,SURFACE_FOCUS_RGB[t]);
        panelFill=alpha(PANEL_A,PANEL_RGB[t]); subFill=alpha(SUB_A,PANEL_RGB[t]); headerTop=alpha(PANEL_A,HEADER_RGB[t]);
        accentRgb=ACCENT_RGB[ac]; tabHighlight=tint(TAB_HIGHLIGHT); rowFocus=tint(ROW_FOCUS);
        return true;
    }
    static int effective(String key,int stored,int n,boolean unlocked){ if(!unlocked&&PREF_THEME.equals(key))return 0;if(!unlocked&&PREF_ACCENT.equals(key))return WHITE;return index(stored,n); }
    static int index(int v, int n){ return v>=0 && v<n ? v : 0; }
    static int alpha(int a, int rgb){ return (a<<24)|(rgb&0xFFFFFF); }
    int tint(int base){
        if (accent==WHITE) return base;
        return Color.argb(Color.alpha(base), mix(Color.red(base),Color.red(accentRgb)), mix(Color.green(base),Color.green(accentRgb)), mix(Color.blue(base),Color.blue(accentRgb)));
    }
    static int mix(int from, int to){ return Math.round(from+(to-from)*ACCENT_MIX); }

    int bgTint(){ return bgTint; }
    int surface(){ return surface; }
    int surfaceFocus(){ return surfaceFocus; }
    /** Surface colour without alpha, for fills that keep their own alpha (hero dots pill). */
    int surfaceRgb(){ return surfaceRgb; }
    int panelFill(){ return panelFill; }
    int subFill(){ return subFill; }
    int headerTop(){ return headerTop; }
    int headerBottom(){ return panelFill; }
    int tabHighlight(){ return tabHighlight; }
    int rowFocus(){ return rowFocus; }
    int accentColor(){ return accentRgb; }
}
