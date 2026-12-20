package com.chris.shieldhome;

import android.content.ComponentName;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.BitmapShader;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.TextureView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.*;

/** v119: the home grid model (saved order, pins, folders) and the open-folder overlay.
 *  Grid entries are String[]: an app is {pkg, cls, label}; a folder is {"folder:<id>", null, name}. e[0] is the tile tag either way.
 *  Prefs: "order" and "pinned" hold entry keys ("pkg/cls" or "folder:<id>"), "folder_ids" the folders, "folder_<id>_name" / "folder_<id>_apps" each folder.
 *  v120: "hidden_apps" holds the keys of hidden apps; they keep their order, pin and folder entries (only left out while hidden). */
class FolderController {
    static final String FOLDER="folder:", PREF_ORDER="order", PREF_PINNED="pinned", PREF_IDS="folder_ids", PREF_HIDDEN="hidden_apps", NEW_NAME="Folder ";
    /** Folder tile preview: 2x2 cells of 16:9 banners (or centred icons), units. */
    static final int PREVIEW_N=4;
    static final float CELL_W=36f, CELL_H=20f, CELL_GAP=3f, CELL_R=3f, CELL_ICON_PAD=3f, PREVIEW_TOP=8f;
    static final int CELL_FILL=Color.argb(26,255,255,255);
    /** Open folder: up to COLS tiles per row, MAX_ROWS rows visible before it scrolls; PAD (units) leaves room for the focus scale and halo. */
    static final int COLS=4, MAX_ROWS=3;
    static final float PANEL_W=880f, PANEL_H=506f, PANEL_CORNER=40f, GRID_PAD=40f, GRID_HG=36f, GRID_VG=32f, TITLE=22f, TITLE_H=58f, FOCUS_MARGIN=24f, OPEN_SCALE=0.92f;
    static final int GLASS_SCALE=8, GLASS_BLUR_R=3, GLASS_BLUR_PASSES=3, GLASS_TINT_A=125, GLASS_SHEEN_A=20, GLASS_TITLE=Color.argb(225,255,255,255);
    static final float GLASS_TINT_DARKEN=0.40f;
    static final float GLASS_SHEEN_H=0.42f;
    static final long OPEN_MS=200, CLOSE_MS=140;
    final MainActivity a;
    /** Installed apps of each shown folder (id -> apps, folder_ids order), refreshed by entries(). */
    final Map<String,List<String[]>> contents=new LinkedHashMap<>();
    /** Open folder overlay (scrim) and its parts; null when closed. */
    String openId; FrameLayout overlay; TextView title; ScrollView scroll; GridLayout appGrid;
    static class FolderScroll extends ScrollView {
        final int margin;
        FolderScroll(MainActivity a, int margin){ super(a); this.margin=margin; }
        @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect r){ r.top-=margin; r.bottom+=margin; return super.computeScrollDeltaToGetChildRectOnScreen(r); }
    }
    /** Frosted-glass open-folder panel: the content behind it, captured once per open at 1/GLASS_SCALE and blurred, under a pill-surface tint and a faint top sheen; no edge. */
    static class GlassPanel extends LinearLayout {
        final MainActivity a; final float radius;
        final Paint glassPaint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG|Paint.DITHER_FLAG), tintPaint=new Paint(Paint.ANTI_ALIAS_FLAG), sheenPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF bounds=new RectF(), tmp=new RectF();
        final Matrix glassMatrix=new Matrix();
        Bitmap glass; boolean released;
        GlassPanel(MainActivity a){ this(a, a.p(PANEL_CORNER)); }
        /** radius 0: square glass, for a panel that clips itself to its own outline (the settings side panel). */
        GlassPanel(MainActivity a, float radius){ super(a); this.a=a; this.radius=radius; setWillNotDraw(false); retint(); }
        /** Tint follows the theme (call after a theme change). */
        void retint(){ tintPaint.setColor(glassTint()); invalidate(); }
        /** The colour laid over the blurred capture; subclasses darken it. */
        int glassTint(){ return Theme.alpha(GLASS_TINT_A,darkenSurface(a.theme.surfaceRgb())); }
        /** Frees the captured glass but stays usable: the next capture() makes a fresh one (reused panels). */
        void dropGlass(){ glassPaint.setShader(null); if (glass!=null){ glass.recycle(); glass=null; } }
        static int darkenSurface(int rgb){ return Color.rgb(Math.round(Color.red(rgb)*(1-GLASS_TINT_DARKEN)),Math.round(Color.green(rgb)*(1-GLASS_TINT_DARKEN)),Math.round(Color.blue(rgb)*(1-GLASS_TINT_DARKEN))); }
        /** Draws the root (background, wallpaper video/photo and the views over it, minus the overlay) into a small bitmap, blurred; falls back to the tint alone. */
        void capture(View skip){
            Bitmap small=null, frame=null;
            try {
                int pw=getWidth(), ph=getHeight(); if (pw<=0 || ph<=0 || released) return;
                int w=Math.max(1,pw/GLASS_SCALE), h=Math.max(1,ph/GLASS_SCALE);
                small=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888); Canvas c=new Canvas(small);
                c.scale((float)w/pw,(float)h/ph); c.translate(-(getLeft()+((View)getParent()).getLeft()),-(getTop()+((View)getParent()).getTop()));
                Drawable bg=a.root.getBackground(); if (bg!=null){ bg.setBounds(0,0,a.root.getWidth(),a.root.getHeight()); bg.draw(c); }
                for (int i=0;i<a.root.getChildCount();i++){
                    View v=a.root.getChildAt(i); if (v==skip||v.getVisibility()!=View.VISIBLE||v.getAlpha()<=0f) continue;
                    c.save(); c.translate(v.getLeft(),v.getTop()); c.concat(v.getMatrix());
                    if (v.getAlpha()<1f) c.saveLayerAlpha(0,0,v.getWidth(),v.getHeight(),Math.round(v.getAlpha()*255));
                    if (v==a.wallpaper.view){ frame=((TextureView)v).getBitmap(Math.max(1,v.getWidth()/GLASS_SCALE),Math.max(1,v.getHeight()/GLASS_SCALE)); if (frame!=null){ tmp.set(0,0,v.getWidth(),v.getHeight()); c.drawBitmap(frame,null,tmp,glassPaint); frame.recycle(); frame=null; } }
                    else v.draw(c);
                    if (v.getAlpha()<1f) c.restore();
                    c.restore();
                }
                for (int i=0;i<GLASS_BLUR_PASSES;i++) boxBlur(small,GLASS_BLUR_R);
                glassPaint.setShader(new BitmapShader(small,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP));
                glassMatrix.setScale((float)pw/w,(float)ph/h); glassPaint.getShader().setLocalMatrix(glassMatrix);
                if (glass!=null) glass.recycle(); // a reused panel (settings) captures on every open
                glass=small; small=null;
            } catch (Exception|OutOfMemoryError ignored){
            } finally {
                if (small!=null) small.recycle();
                if (frame!=null) frame.recycle();
            }
            invalidate();
        }
        /** One box-blur pass (radius r) over the bitmap, horizontal then vertical, edge pixels clamped. */
        static void boxBlur(Bitmap b, int r){
            int w=b.getWidth(), h=b.getHeight(), n=2*r+1; int[] src=new int[w*h], dst=new int[w*h]; b.getPixels(src,0,w,0,0,w,h);
            for (int pass=0;pass<2;pass++){
                int lines=pass==0?h:w, len=pass==0?w:h, step=pass==0?1:w;
                for (int l=0;l<lines;l++){
                    int base=pass==0?l*w:l;
                    int sa=0, sr=0, sg=0, sb=0;
                    for (int k=-r;k<=r;k++){ int p=src[base+Math.max(0,Math.min(len-1,k))*step]; sa+=p>>>24; sr+=(p>>16)&255; sg+=(p>>8)&255; sb+=p&255; }
                    for (int i=0;i<len;i++){
                        dst[base+i*step]=(sa/n)<<24|(sr/n)<<16|(sg/n)<<8|sb/n;
                        int o=src[base+Math.max(0,i-r)*step], in=src[base+Math.min(len-1,i+r+1)*step];
                        sa+=(in>>>24)-(o>>>24); sr+=((in>>16)&255)-((o>>16)&255); sg+=((in>>8)&255)-((o>>8)&255); sb+=(in&255)-(o&255);
                    }
                }
                int[] t=src; src=dst; dst=t;
            }
            b.setPixels(src,0,w,0,0,w,h);
        }
        void release(){ released=true; glassPaint.setShader(null); if (glass!=null){ glass.recycle(); glass=null; } }
        @Override protected void onDraw(Canvas c){
            float w=getWidth(), h=getHeight(); bounds.set(0,0,w,h);
            if (glass!=null) c.drawRoundRect(bounds,radius,radius,glassPaint);
            c.drawRoundRect(bounds,radius,radius,tintPaint);
            c.drawRoundRect(bounds,radius,radius,sheenPaint);
            super.onDraw(c);
        }
        @Override protected void onSizeChanged(int w,int h,int ow,int oh){ super.onSizeChanged(w,h,ow,oh); sheenPaint.setShader(new LinearGradient(0,0,0,Math.max(1,h*GLASS_SHEEN_H),Color.argb(GLASS_SHEEN_A,255,255,255),Color.TRANSPARENT,Shader.TileMode.CLAMP)); }
    }
    FolderController(MainActivity a){ this.a=a; }

    static boolean isFolder(String[] e){ return e[1]==null; }
    static String key(String[] e){ return isFolder(e)?e[0]:e[0]+"/"+e[1]; }
    static String id(String[] e){ return e[0].substring(FOLDER.length()); }
    static String nameKey(String id){ return "folder_"+id+"_name"; }
    static String appsKey(String id){ return "folder_"+id+"_apps"; }
    static String join(List<String> l){ StringBuilder b=new StringBuilder(); for (String s: l){ if (b.length()>0) b.append(','); b.append(s); } return b.toString(); }
    /** Comma-separated pref as a list ("_" is a legacy blank slot). */
    List<String> list(String pref){ List<String> l=new ArrayList<>(); for (String s: a.prefs().getString(pref, "").split(",")) if (!s.isEmpty() && !s.equals("_")) l.add(s); return l; }
    String name(String id){ return a.prefs().getString(nameKey(id), NEW_NAME.trim()); }
    /** True when a launcher entry of pkg is hidden (Play Next, Featured and What's New skip its content). */
    boolean hiddenPkg(Object pkg){ if (!(pkg instanceof String) || !a.unlock.on()) return false; for (String k: list(PREF_HIDDEN)) if (k.startsWith(pkg+"/")) return true; return false; }
    boolean pinned(String key){ return list(PREF_PINNED).contains(key); }
    /** Installed apps that are shown (hidden=false: grid, folders, Home Tabs picker) or hidden (hidden=true: the settings list). */
    List<String[]> apps(boolean hidden){ Set<String> h=new HashSet<>(list(PREF_HIDDEN)); List<String[]> out=new ArrayList<>(); for (String[] ap: a.apps()) if ((!a.unlock.on() && !hidden) || (a.unlock.on() && h.contains(key(ap))==hidden)) out.add(ap); return out; }
    /** The shown keys plus the saved pref's keys kept while not shown (hidden apps, folders whose apps are all hidden),
     *  each re-inserted after the saved key it followed, so writing the grid never drops them. */
    List<String> withKept(List<String> shown, String pref){
        List<String> out=new ArrayList<>(shown), saved=list(pref);
        Set<String> ids=new HashSet<>(list(PREF_IDS)), hidden=new HashSet<>(list(PREF_HIDDEN));
        for (int i=0;i<saved.size();i++){
            String k=saved.get(i);
            if (out.contains(k) || !(k.startsWith(FOLDER) ? ids.contains(k.substring(FOLDER.length())) : hidden.contains(k))) continue;
            int at=0; for (int j=i-1;j>=0;j--){ int p=out.indexOf(saved.get(j)); if (p>=0){ at=p+1; break; } }
            out.add(at, k);
        }
        return out;
    }

    /** Grid entries: pins first (pinned order), then the saved order; apps not placed yet follow (usage order while nothing is saved), then unplaced folders.
     *  Apps inside a folder and hidden apps are left out; uninstalled apps are skipped and folders with nothing shown are not shown. */
    List<String[]> entries(){
        Map<String,String[]> loose=new LinkedHashMap<>(); for (String[] ap: apps(false)) loose.put(key(ap), ap);
        Map<String,String[]> folders=new LinkedHashMap<>(); contents.clear();
        for (String id: list(PREF_IDS)){
            List<String[]> in=new ArrayList<>();
            for (String k: list(appsKey(id))){ String[] ap=loose.remove(k); if (ap!=null) in.add(ap); }
            if (in.isEmpty()) continue;
            contents.put(id, in); folders.put(FOLDER+id, new String[]{FOLDER+id, null, name(id)});
        }
        List<String[]> out=new ArrayList<>();
        for (String k: list(PREF_ORDER)){ String[] e=k.startsWith(FOLDER)?folders.remove(k):loose.remove(k); if (e!=null) out.add(e); }
        List<String[]> rest=new ArrayList<>(loose.values());
        if (!a.prefs().contains(PREF_ORDER)) a.grid.usageSort(rest);
        out.addAll(rest); out.addAll(folders.values());
        List<String[]> front=new ArrayList<>();
        for (String k: list(PREF_PINNED)) for (Iterator<String[]> it=out.iterator(); it.hasNext();){ String[] e=it.next(); if (key(e).equals(k)){ front.add(e); it.remove(); break; } }
        front.addAll(out); return front;
    }
    /** Everything a folder or pin change alters, for AppGridController's rebuild signature. */
    String sig(List<String[]> l){
        StringBuilder b=new StringBuilder();
        for (String[] e: l){
            b.append(key(e)).append(',');
            if (isFolder(e)){ b.append(e[2]).append('['); List<String[]> in=contents.get(id(e)); if (in!=null) for (String[] ap: in) b.append(key(ap)).append(','); b.append(']'); }
        }
        return b.append('|').append(a.prefs().getString(PREF_PINNED, "")).append('|').append(a.prefs().getString(PREF_HIDDEN, "")).toString();
    }
    /** Keys of the grid entries as shown. */
    static List<String> keys(List<String[]> l){ List<String> k=new ArrayList<>(); for (String[] e: l) if (e!=null) k.add(key(e)); return k; }
    /** After a drag: the grid order as shown, and the pins in their new relative order (hidden entries keep their places). */
    void saveOrder(List<String[]> l){
        List<String> keys=keys(l), pins=new ArrayList<>(); Set<String> was=new HashSet<>(list(PREF_PINNED));
        for (String k: keys) if (was.contains(k)) pins.add(k);
        a.prefs().edit().putString(PREF_ORDER, join(withKept(keys, PREF_ORDER))).putString(PREF_PINNED, join(withKept(pins, PREF_PINNED))).commit();
    }

    /** One model change: folder ids, the grid order as shown now (so a never-saved order is fixed where it is, hidden entries kept) and the pins, written together by save(). */
    class Edit {
        final List<String> ids=list(PREF_IDS), order=withKept(keys(a.fullOrder), PREF_ORDER), pins=list(PREF_PINNED);
        final SharedPreferences.Editor ed=a.prefs().edit();
        void drop(String id){ ids.remove(id); order.remove(FOLDER+id); pins.remove(FOLDER+id); ed.remove(nameKey(id)).remove(appsKey(id)); }
        void save(){ ed.putString(PREF_IDS, join(ids)).putString(PREF_PINNED, join(pins)); if (!a.fullOrder.isEmpty()) ed.putString(PREF_ORDER, join(order)); ed.commit(); }
    }
    static void replace(List<String> l, String from, String to){ int i=l.indexOf(from); if (i>=0) l.set(i, to); }
    void togglePin(String key){ Edit m=new Edit(); if (!m.pins.remove(key)) m.pins.add(key); m.save(); }
    /** New folder holding one app, in the app's grid place (and pin); named "Folder N" with the lowest unused N. Returns its id. */
    String create(String appKey){
        Edit m=new Edit(); String id=Long.toString(System.currentTimeMillis(), 36);
        Set<String> names=new HashSet<>(); for (String i: m.ids) names.add(name(i));
        int n=1; while (names.contains(NEW_NAME+n)) n++;
        m.ids.add(id); replace(m.order, appKey, FOLDER+id); replace(m.pins, appKey, FOLDER+id);
        m.ed.putString(nameKey(id), NEW_NAME+n).putString(appsKey(id), appKey); m.save();
        return id;
    }
    void moveTo(String id, String appKey){
        Edit m=new Edit(); List<String> in=list(appsKey(id)); in.add(appKey);
        m.order.remove(appKey); m.pins.remove(appKey); m.ed.putString(appsKey(id), join(in)); m.save();
    }
    /** Apps (hidden ones too, still hidden) return to the grid in the folder's place; returns the first shown one's tile tag. */
    String ungroup(String id){
        Edit m=new Edit();
        int at=m.order.indexOf(FOLDER+id); m.order.addAll(at<0?m.order.size():at, list(appsKey(id)));
        m.drop(id); m.save();
        return contents.get(id).get(0)[0];
    }
    /** Hidden list changed: re-read Play Next/Featured, and re-apply the hero so What's New drops or restores the app too. */
    void hiddenChanged(){ a.hero.featuredBoundSig=""; a.kickData(true); }
    /** "Hide App": the grid order is fixed first (Edit) so the app keeps its place, pin and folder for when it is shown again. */
    void hide(String appKey){ Edit m=new Edit(); List<String> h=list(PREF_HIDDEN); h.add(appKey); m.ed.putString(PREF_HIDDEN, join(h)); m.save(); hiddenChanged(); }
    void unhide(String appKey){ List<String> h=list(PREF_HIDDEN); h.remove(appKey); a.prefs().edit().putString(PREF_HIDDEN, join(h)).commit(); hiddenChanged(); }
    /** Uninstalled package: out of every folder; a folder left empty is removed. */
    void forget(String pkg){
        Edit m=new Edit(); boolean changed=false;
        for (String id: new ArrayList<>(m.ids)){
            List<String> in=list(appsKey(id));
            if (!in.removeIf(k->k.startsWith(pkg+"/"))) continue;
            changed=true;
            if (in.isEmpty()) m.drop(id); else m.ed.putString(appsKey(id), join(in));
        }
        if (changed) m.save();
    }
    /** "Remove from Folder" in the open folder: the app goes back to the grid right after the folder; the last one out removes the folder and takes its place
     *  (a folder still holding hidden apps stays, unseen, for when they are shown again). */
    void removeApp(String[] app){
        Edit m=new Edit(); String id=openId, k=key(app);
        List<String> in=list(appsKey(id)); in.remove(k);
        int at=m.order.indexOf(FOLDER+id); m.order.add(at<0?m.order.size():at+1, k);
        boolean last=true; for (String[] ap: contents.get(id)) if (!key(ap).equals(k)) last=false;
        if (last) a.focus.savedKey=app[0];
        if (in.isEmpty()) m.drop(id); else m.ed.putString(appsKey(id), join(in));
        m.save();
        a.grid.buildHomeGrid(); // refills the open folder, or closes it when it is gone
    }
    /** Folder menu "Rename": the shared name field in place of the menu. */
    void rename(View anchor, String id){
        String n=name(id);
        EditText f=a.launcher.nameField(n, n, AppGridController.MENU_ROW_H, ()->endRename(id, null), s->endRename(id, s));
        LinearLayout p=a.grid.menuPanel(); p.addView(f, new LinearLayout.LayoutParams(a.p(AppGridController.MENU_W), a.p(AppGridController.MENU_ROW_H)));
        a.grid.showMenu(anchor, p, f);
        a.searchDim.showKb(f);
    }
    /** Rename saved (an empty name keeps the old one) or cancelled (null); focus lands back on the folder. */
    void endRename(String id, String name){
        View f=a.getCurrentFocus(); if (f instanceof EditText) a.searchDim.hideKb((EditText)f);
        if (name==null){ a.grid.closeMenu(); return; }
        a.grid.closeMenu(false);
        if (!name.isEmpty()) a.prefs().edit().putString(nameKey(id), name).commit();
        a.grid.refocus(FOLDER+id);
    }

    /** Folder grid tile: a quiet 2x2 preview of its first apps over the name, styled like an icon tile; Centre opens it. */
    View tile(String[] e){
        final String id=id(e); List<String[]> in=contents.get(id);
        FrameLayout f=new FrameLayout(a); a.tileBg(f);
        GridLayout pv=new GridLayout(a); pv.setColumnCount(2);
        for (int i=0;i<PREVIEW_N;i++){
            ImageView iv=new ImageView(a);
            GradientDrawable cb=new GradientDrawable(); cb.setColor(CELL_FILL); cb.setCornerRadius(a.p(CELL_R)); iv.setBackground(cb); iv.setClipToOutline(true);
            if (in!=null && i<in.size()){
                ComponentName cn=new ComponentName(in.get(i)[0], in.get(i)[1]); Drawable b=a.appBanner(cn);
                if (b!=null){ iv.setScaleType(ImageView.ScaleType.CENTER_CROP); iv.setImageDrawable(b); }
                else { int ip=a.p(CELL_ICON_PAD); iv.setPadding(ip,ip,ip,ip); iv.setScaleType(ImageView.ScaleType.FIT_CENTER); iv.setImageDrawable(a.appIcon(cn)); }
            }
            GridLayout.LayoutParams gl=new GridLayout.LayoutParams(); gl.width=a.p(CELL_W); gl.height=a.p(CELL_H);
            gl.rightMargin=i%2==0?a.p(CELL_GAP):0; gl.bottomMargin=i<2?a.p(CELL_GAP):0;
            pv.addView(iv, gl);
        }
        f.addView(pv, a.lp(-2, -2, Gravity.CENTER_HORIZONTAL|Gravity.TOP, 0, a.p(PREVIEW_TOP), 0, 0));
        a.tileLabel(f, e[2]);
        View g=a.focusable(f, MainActivity.TILE_R, MainActivity.APP_FOCUS, ()->open(id));
        g.setTag(e[0]); return g;
    }

    /** Opens a folder over a dim scrim, centred, in the quick-menu panel style; focus stays inside until Back or a launch closes it. */
    void open(String id){
        if (overlay!=null || a.editMode || !contents.containsKey(id)) return;
        a.focus.remember();
        openId=id;
        overlay=new FrameLayout(a); overlay.setBackgroundColor(AppGridController.DIM);
        GlassPanel panel=new GlassPanel(a); panel.setOrientation(LinearLayout.VERTICAL); panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setClipChildren(false); panel.setClipToPadding(false);
        title=a.text("", TITLE, GLASS_TITLE, "sans-serif"); title.setGravity(Gravity.CENTER); title.setSingleLine(); title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        panel.addView(title, new LinearLayout.LayoutParams(-1, a.p(TITLE_H)));
        scroll=new FolderScroll(a, a.p(FOCUS_MARGIN)); scroll.setVerticalScrollBarEnabled(false); scroll.setClipToPadding(false);
        // v138: clipChildren=true clipped the icon grid to its own bounds (icons + GRID_PAD), so the selected icon's glow was cut off in
        // a hard rectangle 40 units out from the icons: the see-through box. Clip the scroll area as a whole instead (its outline), which
        // still hides rows scrolled out of view but lets the glow fade out naturally on the glass.
        scroll.setClipChildren(false); scroll.setOutlineProvider(android.view.ViewOutlineProvider.BOUNDS); scroll.setClipToOutline(true);
        appGrid=new GridLayout(a); appGrid.setClipChildren(false); appGrid.setClipToPadding(false);
        int pd=a.p(GRID_PAD); appGrid.setPadding(pd,pd,pd,pd);
        scroll.addView(appGrid, new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER_HORIZONTAL|Gravity.TOP));
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        overlay.setClipChildren(false); overlay.setClipToPadding(false);
        overlay.addView(panel, new FrameLayout.LayoutParams(a.p(PANEL_W), a.p(PANEL_H), Gravity.CENTER));
        a.root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        // v138: the glass is a blur of the home screen behind the panel. Leave the folder tile that was opened out of it: it was still
        // focused-scaled, shadowed and lit when captured, and its blurred ghost (mini icons, glow and all) sat behind the folder's icons
        // as a see-through box. The folder has "become" the panel, so the glass shows the home screen without it.
        final View opener=a.getCurrentFocus();
        panel.post(new Runnable(){ public void run(){ if (overlay==null || panel.getParent()==null) return; if (panel.getWidth()<=0){ panel.post(this); return; }
            float was=opener!=null?opener.getAlpha():1f; if (opener!=null) opener.setAlpha(0f);
            try { panel.capture(overlay); } finally { if (opener!=null) opener.setAlpha(was); } } });
        a.grid.lockBehind();
        fill(0);
        overlay.setAlpha(0f); panel.setScaleX(OPEN_SCALE); panel.setScaleY(OPEN_SCALE);
        overlay.animate().alpha(1f).setDuration(OPEN_MS).setInterpolator(a.dragIp).start();
        panel.animate().scaleX(1f).scaleY(1f).setDuration(OPEN_MS).setInterpolator(a.dragIp).start();
    }
    /** (Re)fills the open folder from the model and focuses tile ix (clamped); closes the folder once it is gone. */
    void fill(int ix){
        List<String[]> in=contents.get(openId);
        if (in==null){ close(); return; }
        title.setText(name(openId));
        appGrid.removeAllViews();
        int cols=Math.min(COLS, in.size()), rows=(in.size()+cols-1)/cols;
        appGrid.setColumnCount(cols);
        for (int i=0;i<in.size();i++){
            GridLayout.LayoutParams gl=new GridLayout.LayoutParams(); gl.width=a.p(MainActivity.APP_W); gl.height=a.p(MainActivity.APP_H);
            gl.rightMargin=i%cols==cols-1?0:a.p(GRID_HG); gl.bottomMargin=i/cols==rows-1?0:a.p(GRID_VG);
            appGrid.addView(appTile(in.get(i)), gl);
        }
        appGrid.setRowCount(rows);
        FrameLayout.LayoutParams gridLp=(FrameLayout.LayoutParams)appGrid.getLayoutParams();
        gridLp.gravity=Gravity.CENTER_HORIZONTAL|(rows<=MAX_ROWS?Gravity.CENTER_VERTICAL:Gravity.TOP); appGrid.setLayoutParams(gridLp);
        if (a.appMenu==null){ final View t=appGrid.getChildAt(Math.min(ix, in.size()-1)); t.requestFocus(); a.h.post(()->{ if (t.getParent()==appGrid && a.appMenu==null) t.requestFocus(); }); }
    }
    /** After a grid rebuild: keep an open folder in step with the model. */
    void refresh(){ if (overlay==null) return; View f=a.getCurrentFocus(); fill(f==null?0:Math.max(0, appGrid.indexOfChild(f))); }
    /** Focus back into the open folder after its app menu closes: the tile that owned the menu, or the first if it was rebuilt away. */
    void focusIn(View owner){ View t=owner!=null && owner.getParent()==appGrid?owner:appGrid.getChildAt(0); if (t!=null) t.requestFocus(); }
    /** App tile inside the open folder: Centre closes the folder and launches, a hold opens the app menu (with Remove from Folder). */
    View appTile(final String[] app){
        final GlowFrame g=(GlowFrame)a.appTile(app[0], app[1], app[2]);
        g.markAppTile(true);
        g.setOnClickListener(v->{ close(); a.launchApp(app[0], app[1]); });
        final Runnable menu=()->a.grid.tileMenu(g, app, -1);
        g.setOnLongClickListener(v->{ menu.run(); return true; });
        g.setOnKeyListener((v,k,e)->a.grid.holdKey(g, k, e, menu));
        return g;
    }
    /** Closes the open folder; focus returns to its tile (or, when it was just emptied, to the app that took its place). */
    void close(){
        if (overlay==null) return;
        final FrameLayout o=overlay; overlay=null; openId=null; title=null; scroll=null; appGrid=null;
        a.grid.lockBehind();
        o.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        o.animate().cancel();
        o.animate().alpha(0f).setDuration(CLOSE_MS).setInterpolator(a.dragIp).withEndAction(()->{ if (o.getParent()!=null) a.root.removeView(o); View p=o.getChildAt(0); if(p instanceof GlassPanel)((GlassPanel)p).release(); }).start();
        a.focus.restore();
    }
}
