package com.chris.shieldhome;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.*;

class AppGridController {
    /** Long-press quick menu: container corner radius and row height (focused row highlight is a full pill, radius MENU_ROW_H/2). */
    static final float MENU_R=18, MENU_ROW_H=36;
    /** Quick menu: row width, panel padding (units) and colours (panel, hairline edge, focused pill and its text, destructive and disabled rows). */
    static final float MENU_W=200, MENU_PAD=8;
    static final int MENU_FILL=Color.argb(235,28,28,32), MENU_EDGE=Color.argb(51,255,255,255), MENU_FOCUS=Color.argb(240,255,255,255), MENU_FOCUS_FG=Color.rgb(22,22,30), MENU_DANGER=Color.rgb(224,112,112), MENU_OFF=Color.argb(80,255,255,255);
    /** Scrim behind the edit-mode grid and an open folder. */
    static final int DIM=Color.argb(150,4,4,10);
    static final float DROP_FOLDER_SCALE=1.08f;
    final MainActivity a;
    AppGridController(MainActivity a) { this.a = a; }
    int dropFolderIdx=-1;
    int dropHoverDir; boolean swapPastFolder;
    void clearDropFolder(){
        if (dropFolderIdx>=0 && this.a.tiles!=null && dropFolderIdx<this.a.tiles.length){ View v=this.a.tiles[dropFolderIdx]; v.animate().scaleX(1f).scaleY(1f).alpha(this.a.editMode?0.5f:1f).setDuration(120).start(); if (v instanceof GlowFrame){ GlowFrame g=(GlowFrame)v; g.dropHover=false; g.glow=0f; g.syncHalo(); } }
        if (dropFolderIdx>=0 && this.a.dragIdx>=0 && this.a.tiles!=null && this.a.dragIdx<this.a.tiles.length){ View d=this.a.dragV; this.a.tgtX[this.a.dragIdx]=slotX(this.a.dragIdx)-d.getLeft(); this.a.tgtY[this.a.dragIdx]=slotY(this.a.dragIdx)-d.getTop()-this.a.liftY; kickGlide(); }
        dropFolderIdx=-1;
        dropHoverDir=0;
    }
    void hoverFolder(int app, int folder, int direction){
        clearDropFolder(); dropFolderIdx=folder; dropHoverDir=direction;
        View f=this.a.tiles[folder]; f.animate().cancel(); f.setAlpha(1f); f.animate().scaleX(DROP_FOLDER_SCALE).scaleY(DROP_FOLDER_SCALE).setDuration(120).start();
        if (f instanceof GlowFrame){ GlowFrame g=(GlowFrame)f; g.dropHover=true; g.glow=1f; g.syncHalo(); }
        View d=this.a.dragV; d.setTranslationZ(this.a.p(28));
        this.a.tgtX[app]=slotX(folder)-d.getLeft(); this.a.tgtY[app]=slotY(folder)-d.getTop()-this.a.liftY;
        kickGlide();
    }

    View[] slideViews(){ return new View[]{this.a.clk, this.a.gear, this.a.topSettings, this.a.searchV, this.a.searchSplit, this.a.searchField, this.a.dimBar, this.a.heroG, this.a.tabBar, this.a.cardWrap, this.a.homeGrid}; }
    void setDrawer(boolean on){ boolean edge=this.a.drawerOpen!=on; this.a.drawerOpen=on; if (on) this.a.wallpaper.hideLockRow(); this.a.wallpaper.syncLockFocus(); this.slideHome(edge); }
    void fadeChrome(boolean hide){
        float a=hide?0f:1f;
        for (View v: new View[]{this.a.clk, this.a.gear, this.a.topSettings, this.a.searchV, this.a.searchSplit, this.a.searchField, this.a.dimBar}){
            if (v==null) continue;
            if (v==this.a.dimBar && !this.a.dimSlide) continue;
            if (v==this.a.searchSplit && !this.a.searchOpen) continue;
            if (v==this.a.searchField && !this.a.searchTyping) continue;
            v.setVisibility(View.VISIBLE);
            v.animate().alpha(a).setDuration(600).setInterpolator(this.a.drawerIp).withEndAction(()->{ if (this.a.drawerOpen) v.setVisibility(View.INVISIBLE); }).start();
        }
        if (this.a.gear!=null) this.a.gear.setFocusable(!hide);
        if (this.a.topSettings!=null) this.a.topSettings.setFocusable(!hide);
        if (this.a.searchV!=null) this.a.searchV.setFocusable(!hide && !this.a.dimSlide && !this.a.searchOpen);
        if (this.a.speakV!=null){ this.a.speakV.setFocusable(!hide && this.a.searchOpen && !this.a.dimSlide); this.a.typeV.setFocusable(!hide && this.a.searchOpen && !this.a.dimSlide); }
    }
    void boxLayer(View v, boolean on){ if (v!=null) v.setLayerType(on?View.LAYER_TYPE_HARDWARE:View.LAYER_TYPE_NONE, null); }
    /** v89: alpha of row 1 (the peek under the first row) while the drawer is closed, so its cut-off top edge reads as a hint, not a glitch. */
    static final float PEEK_ALPHA=0.60f;
    /** Re-apply row 0 (full) and peek-row alphas in place after the grid is rebuilt or reordered (a tile may have moved between the two rows). */
    void syncPeek(){
        if (this.a.homeGrid==null) return;
        int n=this.a.homeGrid.getChildCount();
        for (int i=0;i<Math.min(12,n);i++){ View t=this.a.homeGrid.getChildAt(i); t.animate().cancel(); t.setAlpha(i<6||this.a.drawerOpen?1f:PEEK_ALPHA); }
    }
    void staggerDrawer(boolean open){
        if (this.a.homeGrid==null) return;
        int n=this.a.homeGrid.getChildCount(), rows=Math.max(1,(n+5)/6);
        for (int c=0;c<6;c++){ // row 1 is the peek: brightens as the drawer opens, dims back when it closes
            int i=6+c; if (i>=n) break;
            View t=this.a.homeGrid.getChildAt(i); t.animate().cancel();
            t.animate().alpha(open?1f:PEEK_ALPHA).setStartDelay(0).setDuration(600).setInterpolator(this.a.drawerIp).start();
        }
        for (int row=2; row<rows; row++){
            int delay=open?(row-1)*40:(rows-1-row)*40;
            for (int c=0;c<6;c++){
                int i=row*6+c; if (i>=n) break;
                View t=this.a.homeGrid.getChildAt(i); t.animate().cancel();
                if (open){ t.setAlpha(0f); t.setTranslationY(this.a.p(12)); }
                t.animate().alpha(open?1f:0f).translationY(open?0:this.a.p(12)).setStartDelay(delay).setDuration(600).setInterpolator(this.a.drawerIp).start();
            }
        }
    }
    void slideHome(){ this.slideHome(false); }
    void slideHome(boolean edge){
        if (this.a.focus!=null && !this.a.editMode) this.a.focus.remember();
        int r=0; View f=this.a.getCurrentFocus();
        if (f!=null && this.a.homeGrid!=null && f.getParent()==this.a.homeGrid) r=Math.max(0, (this.a.editMode?this.tileIx(f):this.a.homeGrid.indexOfChild(f))/6);
        final boolean open=this.a.drawerOpen;
        float y = open ? -(this.a.p(this.a.APP_GRID_Y-DRAWER_TOP_Y)+Math.max(0, r-4)*this.rowH()) : 0;
        this.fadeChrome(open);
        if (open){
            for (View v: new View[]{this.a.tabBar, this.a.cardWrap, this.a.homeGrid}) if (v!=null) v.bringToFront();
        } else {
            if (this.a.clk!=null) this.a.clk.bringToFront();
            if (this.a.gear!=null) this.a.gear.bringToFront();
            if (this.a.searchV!=null) this.a.searchV.bringToFront();
            if (this.a.searchSplit!=null && this.a.searchOpen) this.a.searchSplit.bringToFront();
            if (this.a.searchField!=null && this.a.searchTyping) this.a.searchField.bringToFront();
            if (this.a.dimBar!=null && this.a.dimSlide) this.a.dimBar.bringToFront();
        }
        if (this.a.editMode) this.stackEditDim();
        for (View v: this.slideViews()){
            if (v==null) continue;
            boolean up=v==this.a.heroG||v==this.a.tabBar||v==this.a.cardWrap;
            if (v==this.a.heroG) this.boxLayer(v, true);
            android.view.ViewPropertyAnimator an=v.animate().translationY(y).setDuration(600).setInterpolator(this.a.drawerIp);
            if (up) an.alpha(open?0f:1f).scaleX(open?0.98f:1f).scaleY(open?0.98f:1f);
            if (v==this.a.homeGrid) an.withEndAction(()->{ if (!this.a.editMode && this.a.getCurrentFocus()==null && this.a.focus!=null) this.a.focus.restore(); });
            else if (v==this.a.heroG) an.withEndAction(()->this.boxLayer(v, false));
            an.start();
        }
        if (edge) this.staggerDrawer(open);
    }

    long use(String p){ Long v = p==null?null:this.a.usage.get(p); long base = v==null?0:v; if ("com.google.android.youtube.tv".equals(p)) base = base*3+1; return base; }
    final android.view.Choreographer.FrameCallback glideCb=new android.view.Choreographer.FrameCallback(){
        public void doFrame(long t){
            if (a.tiles==null){ a.glideOn=false; return; }
            boolean more=false;
            for (int i=0;i<a.tiles.length;i++){
                View v=a.tiles[i];
                float x=v.getTranslationX(), y=v.getTranslationY();
                float dx=a.tgtX[i]-x, dy=a.tgtY[i]-y;
                if (dx*dx+dy*dy<0.25f){ if (dx!=0||dy!=0){ v.setTranslationX(a.tgtX[i]); v.setTranslationY(a.tgtY[i]); } }
                else { v.setTranslationX(x+dx*0.28f); v.setTranslationY(y+dy*0.28f); more=true; }
            }
            if (more) android.view.Choreographer.getInstance().postFrameCallback(this);
            else a.glideOn=false;
        }
    };
    /** Apps never placed by hand (no saved order yet): most used first, then the preferred streaming apps, then by name. */
    void usageSort(List<String[]> all){
        final List<String> pref = Arrays.asList(this.a.PLAY_PKGS);
        Collections.sort(all,(x,y)->{
            long ua=use(x[0]), ub=use(y[0]); if (ua<300000L) ua=0; if (ub<300000L) ub=0;
            int c=Long.compare(ub,ua); if (c!=0) return c;
            int ia=pref.indexOf(x[0]), ib=pref.indexOf(y[0]); if(ia<0)ia=99; if(ib<0)ib=99;
            return ia!=ib?ia-ib:x[2].compareToIgnoreCase(y[2]);
        });
    }
    GridLayout.LayoutParams gridLp(int i){ return gridLp(i, 6); }
    GridLayout.LayoutParams gridLp(int i, int cols){ GridLayout.LayoutParams gl = new GridLayout.LayoutParams(); gl.width=this.a.p(this.a.APP_W); gl.height=this.a.p(this.a.APP_H); gl.rightMargin = (i%cols==cols-1)?0:this.a.p(this.a.APP_HG); gl.bottomMargin = this.a.p(this.a.APP_ROW_GAP); return gl; }
    /** v82: drawer-open top of row 0 (was 17); 40 balances top vs the space under the last visible row (row 4 ends at ~532.5 of 576). */
    static final float DRAWER_TOP_Y=40f;
    int rowH(){ return this.a.p(this.a.APP_H+this.a.APP_ROW_GAP); }
    void buildHomeGrid(){ buildHomeGrid(-1); }
    void buildHomeGrid(int focusIdx){
        if (this.a.editMode) return;
        if (this.a.homeGrid==null) return;
        List<String[]> all = this.a.folders.entries();
        this.a.fullOrder = all;
        String sig=homeSig(all);
        if (focusIdx<0 && sig.equals(this.a.homeBindSig) && this.a.homeGrid.getChildCount()==all.size()) return;
        this.a.homeBindSig=sig;
        // Focus moves straight from the old tile to its replacement (same app, else same position) before the old tiles go. Removing the
        // focused tile first would make Android hand focus to the first focusable view on screen, which was the wallpaper lock.
        int old=this.a.homeGrid.getChildCount(), at=this.a.homeGrid.indexOfChild(this.a.homeGrid.getFocusedChild());
        Object tag=at<0?null:this.a.homeGrid.getChildAt(at).getTag();
        int next=at<0?-1:Math.min(at, all.size()-1);
        for (int i=0;i<all.size();i++){ View t=homeTile(all.get(i), i); this.a.homeGrid.addView(t, gridLp(i)); if (tag!=null && tag.equals(t.getTag())) next=i; }
        if (next>=0){
            final GlowFrame keep=(GlowFrame)this.a.homeGrid.getChildAt(old+next); keep.requestFocus();
            this.a.h.post(()->{ if (keep.isFocused()){ keep.sampleTint(); keep.syncHalo(); } }); // its colour can only be read once it is laid out
        }
        this.a.homeGrid.removeViews(0, old);
        if (next>=0 && this.a.drawerOpen && next/6!=at/6) slideHome(); // the app moved to another row: keep it on screen
        syncPeek();
        ViewGroup.LayoutParams lp=this.a.homeGrid.getLayoutParams();
        if (lp!=null){ int height=rowH()*Math.max(1,(all.size()+5)/6); if (lp.height!=height){ lp.height=height; this.a.homeGrid.setLayoutParams(lp); } }
        if (focusIdx>=0 && this.a.homeGrid.getChildCount()>0){
            final int f=Math.min(focusIdx, this.a.homeGrid.getChildCount()-1);
            this.a.homeGrid.getChildAt(f).requestFocus();
            this.a.h.post(()->{ if (f<this.a.homeGrid.getChildCount()) this.a.homeGrid.getChildAt(f).requestFocus(); });
        }
        this.a.folders.refresh();
    }
    /** Rebuild signature: mode, drag and the grid model (order, folder names and contents, pins). Not the drawer: tiles are the same either way,
     *  and counting it made the first data refresh after opening the gallery rebuild the grid under the focus. */
    String homeSig(List<String[]> l){ return (this.a.editMode?"E":"N")+"|"+this.a.dragIdx+"|"+this.a.folders.sig(l); }
    /** Grid tile for an app or a folder (FolderController entry); both drag, hold for a menu and take the icon highlight. */
    View homeTile(final String[] item, final int i){
        final GlowFrame g = (GlowFrame)(FolderController.isFolder(item) ? this.a.folders.tile(item) : this.a.appTile(item[0], item[1], item[2]));
        g.markAppTile();
        final Runnable menu=()->tileMenu(g, item, tileIx(g));
        g.setOnLongClickListener(v->{ menu.run(); return true; });
        g.setOnKeyListener((v,k,e)->{
            int ix=tileIx(v);
            boolean dpad = k==KeyEvent.KEYCODE_DPAD_LEFT||k==KeyEvent.KEYCODE_DPAD_RIGHT||k==KeyEvent.KEYCODE_DPAD_UP||k==KeyEvent.KEYCODE_DPAD_DOWN;
            boolean ok = k==KeyEvent.KEYCODE_DPAD_CENTER||k==KeyEvent.KEYCODE_ENTER||k==KeyEvent.KEYCODE_NUMPAD_ENTER;
            if (v==this.a.dragV){
                if (e.getAction()!=KeyEvent.ACTION_DOWN) return dpad||ok;
                if (ok){ if (e.getRepeatCount()==0){ if (dropFolderIdx>=0) dropIntoFolder(ix); else drop(ix); } return true; }
                if (k==KeyEvent.KEYCODE_BACK){ drop(ix); return true; }
                int to = k==KeyEvent.KEYCODE_DPAD_LEFT? ix-1 : k==KeyEvent.KEYCODE_DPAD_RIGHT? ix+1 : k==KeyEvent.KEYCODE_DPAD_UP? ix-6 : k==KeyEvent.KEYCODE_DPAD_DOWN? ix+6 : -99;
                if (to==-99) return false;
                if (dropFolderIdx>=0){ int folder=dropFolderIdx, same=(k==dropHoverDir)?folder:-1; clearDropFolder(); if (same>=0){ swapPastFolder=true; moveDrag(ix,same); swapPastFolder=false; } else if (to>=0 && to<this.a.fullOrder.size()) moveDrag(ix,to); }
                else if (to>=0 && to<this.a.fullOrder.size()) moveDrag(ix, to);
                else if (k==KeyEvent.KEYCODE_DPAD_UP && ix<6 && this.a.drawerOpen) setDrawer(false);
                return true;
            }
            if (this.a.editMode) return false;
            return holdKey(g, k, e, menu);
        });
        return g;
    }
    /** Centre on a tile: press-in on the first down, the menu on a hold, settle on release (the click then launches/opens). */
    boolean holdKey(GlowFrame g, int k, KeyEvent e, Runnable menu){
        if (k!=KeyEvent.KEYCODE_DPAD_CENTER && k!=KeyEvent.KEYCODE_ENTER && k!=KeyEvent.KEYCODE_NUMPAD_ENTER) return false;
        if (e.getAction()==KeyEvent.ACTION_DOWN && e.getRepeatCount()==0 && !e.isLongPress()){ pressHold(g); return false; }
        if (e.getAction()==KeyEvent.ACTION_DOWN && (e.isLongPress() || e.getRepeatCount()>=3)){ menu.run(); return true; }
        if (e.getAction()==KeyEvent.ACTION_UP){
            if (this.a.appMenu!=null) return true;
            if (this.a.pressHeld) pressUp(g);
        }
        return false;
    }
    void markHomeSig(){ this.a.homeBindSig=homeSig(this.a.fullOrder); }
    /** After a menu change to the grid model: rebuild and land on the tile tagged tag (package, or folder:<id>). */
    void refocus(String tag){
        if (this.a.focus!=null) this.a.focus.savedKey=tag;
        buildHomeGrid();
        if (this.a.focus!=null) this.a.focus.restoreNow();
    }
    int tileIx(View v){
        if (this.a.tiles!=null) for (int i=0;i<this.a.tiles.length;i++) if (this.a.tiles[i]==v) return i;
        return this.a.homeGrid==null?-1:this.a.homeGrid.indexOfChild(v);
    }
    int slotX(int i){ return (i%6)*this.a.slotW; }
    int slotY(int i){ return (i/6)*this.a.slotH; }
    void layer(View v, boolean on){ View t=v instanceof GlowFrame? ((GlowFrame)v).inner:v; if (t!=null) t.setLayerType(on?View.LAYER_TYPE_HARDWARE:View.LAYER_TYPE_NONE, null); }
    void retarget(int i){
        View v=this.a.tiles[i];
        this.a.tgtX[i]=slotX(i)-v.getLeft();
        this.a.tgtY[i]=slotY(i)-v.getTop()+(v==this.a.dragV?-this.a.liftY:0);
        if (v.getLayerType()!=View.LAYER_TYPE_HARDWARE) layer(v, true);
    }
    void kickGlide(){
        if (!this.a.glideOn){ this.a.glideOn=true; android.view.Choreographer.getInstance().postFrameCallback(glideCb); }
    }
    void clearLift(View v, boolean settle){
        if (v==null) return;
        v.animate().cancel();
        boolean foc=(v.isFocused()||v==this.a.menuOwner) && !this.a.editMode;
        float sc=foc?this.a.APP_FOCUS:1f;
        v.setRotation(0);
        if (settle) v.animate().scaleX(sc).scaleY(sc).translationX(0).translationY(0).rotation(0).setDuration(180).setInterpolator(this.a.dragIp).start();
        else { v.setScaleX(sc); v.setScaleY(sc); v.setTranslationX(0); v.setTranslationY(0); v.setRotation(0); }
        v.setTranslationZ(foc?this.a.p(6):0);
        if (v instanceof GlowFrame){ GlowFrame g=(GlowFrame)v; g.glow=foc?1f:0f; g.syncHalo(); g.invalidate(); }
    }
    void resetAllLifts(boolean settle, View keep){
        if (this.a.homeGrid==null) return;
        for (int j=0;j<this.a.homeGrid.getChildCount();j++){
            View c=this.a.homeGrid.getChildAt(j);
            c.setAlpha(1f);
            clearLift(c, settle && c==keep);
        }
    }
    void commitTiles(){
        this.a.glideOn=false;
        if (this.a.tiles==null || this.a.homeGrid==null) return;
        for (int i=0;i<this.a.tiles.length;i++){
            View v=this.a.tiles[i]; v.animate().cancel();
            v.setTranslationX(0); v.setTranslationY(0); v.setRotation(0); layer(v, false);
        }
        this.a.homeGrid.removeAllViews();
        for (int i=0;i<this.a.tiles.length;i++) this.a.homeGrid.addView(this.a.tiles[i], gridLp(i));
        this.a.tiles=null; this.a.tgtX=null; this.a.tgtY=null;
        syncPeek();
    }
    void enterEdit(int i){ if (this.a.editMode) return; this.a.editMode=true; closeMenu(false); startDrag(i); setEditDim(true); }
    void startDrag(int i){
        if (i<0 || i>=this.a.fullOrder.size() || this.a.homeGrid==null) return;
        int n=this.a.homeGrid.getChildCount();
        this.a.tiles=new View[n]; this.a.tgtX=new float[n]; this.a.tgtY=new float[n];
        this.a.slotW=this.a.p(this.a.APP_W)+this.a.p(this.a.APP_HG); this.a.slotH=rowH(); this.a.liftY=this.a.p(6);
        for (int j=0;j<n;j++){ this.a.tiles[j]=this.a.homeGrid.getChildAt(j); this.a.tgtX[j]=0; this.a.tgtY[j]=0; }
        this.a.dragIdx=i; this.a.dragV=this.a.tiles[i];
        if (i>=6 && !this.a.drawerOpen) setDrawer(true);
        layer(this.a.dragV, true);
        for (int j=0;j<n;j++){
            View c=this.a.tiles[j];
            if (c==this.a.dragV){
                if (c instanceof GlowFrame){ GlowFrame g=(GlowFrame)c; g.glow=1f; g.syncHalo(); g.setTranslationZ(this.a.p(18)); }
                c.animate().cancel();
                float from=c.getScaleX();
                c.setRotation(0); c.setTranslationY(-this.a.liftY); this.a.tgtY[j]=-this.a.liftY;
                c.setScaleX(from); c.setScaleY(from);
                c.animate().scaleX(this.a.APP_HOLD).scaleY(this.a.APP_HOLD).setDuration(160).setInterpolator(this.a.dragIp).start();
            } else c.setAlpha(0.5f);
        }
        if (!this.a.dragV.isFocused()) this.a.dragV.requestFocus();
    }
    void moveDrag(int from, int to){
        if (this.a.tiles==null || from==to || to<0 || to>=this.a.tiles.length) return;
        FolderController fc=this.a.folders; // pins stay a block at the front: a drag reorders within the pins or within the rest, never across
        if (fc.pinned(FolderController.key(this.a.fullOrder.get(from)))!=fc.pinned(FolderController.key(this.a.fullOrder.get(to)))) return;
        if (!swapPastFolder && !FolderController.isFolder(this.a.fullOrder.get(from)) && FolderController.isFolder(this.a.fullOrder.get(to))){ hoverFolder(from,to,to==from+1?KeyEvent.KEYCODE_DPAD_RIGHT:to==from-1?KeyEvent.KEYCODE_DPAD_LEFT:to==from+6?KeyEvent.KEYCODE_DPAD_DOWN:KeyEvent.KEYCODE_DPAD_UP); return; }
        Collections.swap(this.a.fullOrder, from, to);
        View tmp=this.a.tiles[from]; this.a.tiles[from]=this.a.tiles[to]; this.a.tiles[to]=tmp;
        this.a.dragIdx=to; this.a.dragV=tmp;
        if (to>=6 && !this.a.drawerOpen) setDrawer(true);
        else if (to<6 && from>=6 && this.a.drawerOpen) setDrawer(false);
        retarget(from); retarget(to); kickGlide();
    }
    void dropIntoFolder(int appIndex){
        int folderIndex=dropFolderIdx;
        if (this.a.tiles==null || appIndex<0 || appIndex>=this.a.fullOrder.size() || folderIndex<0 || folderIndex>=this.a.fullOrder.size()) return;
        String[] app=this.a.fullOrder.get(appIndex), folder=this.a.fullOrder.get(folderIndex);
        if (FolderController.isFolder(app) || !FolderController.isFolder(folder)) return;
        String tag=folder[0]; clearDropFolder();
        this.a.fullOrder.remove(appIndex); View[] next=new View[this.a.tiles.length-1];
        for (int i=0,j=0;i<this.a.tiles.length;i++) if (i!=appIndex) next[j++]=this.a.tiles[i];
        this.a.tiles=next;
        this.a.folders.moveTo(FolderController.id(folder), FolderController.key(app));
        drop(folderIndex-(appIndex<folderIndex?1:0));
        this.a.homeBindSig="";
        this.a.focus.savedKey=tag; buildHomeGrid(); this.a.focus.restoreNow();
    }
    void drop(int i){
        clearDropFolder();
        View keep=this.a.tiles!=null && i>=0 && i<this.a.tiles.length? this.a.tiles[i] : (this.a.homeGrid!=null && i>=0 && i<this.a.homeGrid.getChildCount()? this.a.homeGrid.getChildAt(i):null);
        this.a.dragV=null; this.a.dragIdx=-1; this.a.editMode=false; this.a.folders.saveOrder(this.a.fullOrder); markHomeSig();
        commitTiles(); setEditDim(false);
        if (this.a.drawerOpen){ if (this.a.gear!=null) this.a.gear.setFocusable(false); if (this.a.searchV!=null) this.a.searchV.setFocusable(false); if (this.a.speakV!=null){ this.a.speakV.setFocusable(false); this.a.typeV.setFocusable(false); } }
        resetAllLifts(true, keep);
        if (keep!=null){
            if (this.a.focus!=null){ this.a.focus.savedSec=4+i/6; this.a.focus.savedIdx=i%6; this.a.focus.savedKey=(String)keep.getTag(); }
            keep.requestFocus();
        }
    }
    void exitEdit(){ drop(Math.max(0, this.a.dragIdx)); }
    void ensureDim(){
        if (this.a.dimV!=null || this.a.root==null) return;
        this.a.dimV=new View(this.a); this.a.dimV.setBackgroundColor(DIM); this.a.dimV.setAlpha(0f);
        this.a.dimV.setVisibility(View.INVISIBLE); this.a.dimV.setClickable(false); this.a.dimV.setFocusable(false);
        this.a.dimV.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        int at=this.a.homeGrid==null?-1:this.a.root.indexOfChild(this.a.homeGrid);
        this.a.root.addView(this.a.dimV, at<0?0:at, new FrameLayout.LayoutParams(-1,-1));
    }
    void stackEditDim(){
        if (this.a.dimV!=null) this.a.dimV.bringToFront();
        if (this.a.homeGrid!=null) this.a.homeGrid.bringToFront();
    }
    void setEditDim(boolean on){
        ensureDim(); if (this.a.dimV==null) return;
        this.a.dimV.animate().cancel();
        if (on){ stackEditDim(); this.a.dimV.setVisibility(View.VISIBLE); this.a.dimV.animate().alpha(1f).setDuration(160).setInterpolator(this.a.dragIp).start(); }
        else this.a.dimV.animate().alpha(0f).setDuration(140).setInterpolator(this.a.dragIp).withEndAction(()->this.a.dimV.setVisibility(View.INVISIBLE)).start();
    }
    void fadeRemove(final GridLayout g, final String pkg, final Runnable after){
        View tv=null; for (int i=0;i<g.getChildCount();i++) if (pkg.equals(g.getChildAt(i).getTag())) { tv=g.getChildAt(i); break; }
        if (tv==null || !tv.isFocusable()){ if (after!=null) after.run(); return; }
        final View t=tv;
        t.setFocusable(false);
        t.animate().alpha(0f).scaleX(0.85f).scaleY(0.85f).setDuration(250).setInterpolator(new android.view.animation.AccelerateInterpolator()).withEndAction(()->{ if (after!=null) after.run(); }).start();
    }
    boolean systemApp(String pkg){
        try { int f=this.a.pm.getApplicationInfo(pkg,0).flags; return (f&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0; }
        catch (Exception e){ return true; }
    }
    void pressHold(View v){
        this.a.pressHeld=true;
        v.animate().cancel();
        v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(ViewConfiguration.getLongPressTimeout()).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }
    void pressUp(View v){
        this.a.pressHeld=false;
        v.animate().cancel();
        v.animate().scaleX(this.a.APP_FOCUS).scaleY(this.a.APP_FOCUS).setDuration(180).setInterpolator(this.a.dragIp).start();
    }
    void pressPop(View v){
        this.a.pressHeld=false;
        if (v==null) return;
        this.a.menuPop=v;
        tileSpring(v, this.a.APP_HOLD, 1f);
    }
    void pressSettle(View v){
        if (v==null) return;
        this.a.menuPop=v;
        tileSpring(v, this.a.APP_FOCUS, 1f);
    }
    void tileSpring(View v, float sc, float glowTo){
        android.view.animation.Interpolator ip=new android.view.animation.OvershootInterpolator(1.3f);
        v.animate().cancel();
        v.setTranslationZ(sc>1f?this.a.p(8):0);
        v.animate().scaleX(sc).scaleY(sc).setDuration(420).setInterpolator(ip).start();
        if (v instanceof GlowFrame){
            GlowFrame g=(GlowFrame)v;
            android.animation.ValueAnimator va=android.animation.ValueAnimator.ofFloat(g.glow, glowTo);
            va.setDuration(420); va.setInterpolator(ip);
            va.addUpdateListener(an->{ g.glow=Math.max(0f, Math.min(1f,(Float)an.getAnimatedValue())); g.syncHalo(); });
            va.start();
        }
    }
    /** One quick-menu row: icon, label, red when destructive, greyed and unfocusable when off, and what Centre does. */
    static final class MenuRow {
        final int icon; final String label; final boolean danger, off; final Runnable act;
        MenuRow(int icon, String label, boolean danger, boolean off, Runnable act){ this.icon=icon; this.label=label; this.danger=danger; this.off=off; this.act=act; }
        MenuRow(int icon, String label, Runnable act){ this(icon, label, false, false, act); }
    }
    /** Long-press menu of a grid tile (app or folder) or of an app inside the open folder (idx -1). */
    void tileMenu(View anchor, String[] item, int idx){
        if (this.a.editMode || this.a.appMenu!=null) return;
        menu(anchor, FolderController.isFolder(item) ? folderRows(anchor, item, idx) : appRows(anchor, item, idx));
    }
    List<MenuRow> appRows(View anchor, final String[] app, int idx){
        List<MenuRow> rows=new ArrayList<>();
        if (this.a.folders.openId!=null) rows.add(new MenuRow(R.drawable.ic_menu_folder, "Remove from Folder", ()->{ closeMenu(false); this.a.folders.removeApp(app); }));
        else {
            rows.add(new MenuRow(R.drawable.ic_menu_edit, "Edit Home Screen", ()->enterEdit(idx)));
            rows.add(pinRow(app));
            rows.add(new MenuRow(R.drawable.ic_menu_folder, "Move to Folder", ()->folderPicker(anchor, app)));
        }
        rows.add(new MenuRow(R.drawable.ic_menu_hide, "Hide App", ()->{ if(!a.unlock.on()){closeMenu();a.unlock.buy();}else hideApp(app, idx); }));
        Runnable info=()->{ closeMenu(); try { this.a.startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:"+app[0])).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception e){} };
        rows.add(new MenuRow(R.drawable.ic_menu_stop, "Force Stop", info));
        rows.add(new MenuRow(R.drawable.ic_menu_info, "App Info", info));
        rows.add(new MenuRow(R.drawable.ic_menu_delete, "Uninstall", true, systemApp(app[0]), ()->{ closeMenu(); try { this.a.startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:"+app[0])).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception e){} }));
        return rows;
    }
    List<MenuRow> folderRows(View anchor, String[] folder, int idx){
        final String id=FolderController.id(folder);
        List<MenuRow> rows=new ArrayList<>();
        rows.add(new MenuRow(R.drawable.ic_menu_rename, "Rename", ()->this.a.folders.rename(anchor, id)));
        rows.add(new MenuRow(R.drawable.ic_menu_folder, "Ungroup", ()->{ closeMenu(false); refocus(this.a.folders.ungroup(id)); }));
        rows.add(pinRow(folder));
        rows.add(new MenuRow(R.drawable.ic_menu_edit, "Edit Home Screen", ()->enterEdit(idx)));
        return rows;
    }
    /** "Hide App": in the grid (idx>=0) focus moves to the tile taking its place, else the open folder refills (or closes when nothing is left to show). */
    void hideApp(String[] app, int idx){
        closeMenu(false);
        List<String[]> o=this.a.fullOrder; String near=idx<0?null:idx+1<o.size()?o.get(idx+1)[0]:idx>0?o.get(idx-1)[0]:null;
        this.a.folders.hide(FolderController.key(app));
        if (idx<0) buildHomeGrid(); else refocus(near);
    }
    MenuRow pinRow(final String[] item){
        final String key=FolderController.key(item);
        return new MenuRow(R.drawable.ic_menu_pin, this.a.folders.pinned(key)?"Unpin":"Pin to Front", ()->{ closeMenu(false); this.a.folders.togglePin(key); refocus(item[0]); });
    }
    /** "Move to Folder" submenu, in place of the app menu: the shown folders, then New Folder. */
    void folderPicker(View anchor, String[] app){
        final String key=FolderController.key(app);
        List<MenuRow> rows=new ArrayList<>();
        for (final String id: this.a.folders.contents.keySet()) rows.add(new MenuRow(R.drawable.ic_menu_folder, this.a.folders.name(id), ()->{ closeMenu(false); this.a.folders.moveTo(id, key); refocus(FolderController.FOLDER+id); }));
        rows.add(new MenuRow(R.drawable.ic_menu_add, "New Folder", ()->{ closeMenu(false); String id=this.a.folders.create(key); refocus(FolderController.FOLDER+id); this.a.folders.rename(this.a.getCurrentFocus()!=null?this.a.getCurrentFocus():anchor, id); }));
        menu(anchor, rows);
    }
    /** Dark rounded quick-menu panel, shared by the menus, the folder rename field and the open folder. */
    LinearLayout menuPanel(){
        LinearLayout p=new LinearLayout(this.a); p.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg=new GradientDrawable(); bg.setColor(MENU_FILL); bg.setCornerRadius(this.a.p(MENU_R)); bg.setStroke(Math.max(1,this.a.p(1)), MENU_EDGE);
        int pd=this.a.p(MENU_PAD); p.setBackground(bg); p.setPadding(pd,pd,pd,pd); p.setElevation(this.a.p(18));
        return p;
    }
    void menu(View anchor, List<MenuRow> items){
        LinearLayout p=menuPanel();
        View first=null;
        List<View> rows=new ArrayList<>();
        for (final MenuRow m: items){
            LinearLayout row=new LinearLayout(this.a); row.setGravity(Gravity.CENTER_VERTICAL); row.setPadding(this.a.p(10),0,this.a.p(10),0);
            row.setFocusable(!m.off); row.setClickable(!m.off);
            final ImageView li=new ImageView(this.a); li.setImageResource(m.icon); li.setScaleType(ImageView.ScaleType.FIT_CENTER);
            final int idle=m.off?MENU_OFF:(m.danger?MENU_DANGER:Color.WHITE);
            li.setColorFilter(idle, PorterDuff.Mode.SRC_IN);
            row.addView(li, new LinearLayout.LayoutParams(this.a.p(18),this.a.p(18)));
            final TextView t=this.a.text(m.label, 12, idle, "sans-serif"); t.setSingleLine(); t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-2,-2); tp.leftMargin=this.a.p(10);
            row.addView(t, tp);
            row.setOnFocusChangeListener((v,f)->{
                GradientDrawable pill=new GradientDrawable(); pill.setCornerRadius(this.a.p(MENU_ROW_H)/2f);
                pill.setColor(f?MENU_FOCUS:Color.TRANSPARENT);
                row.setBackground(pill);
                int fg=f?MENU_FOCUS_FG:idle;
                t.setTextColor(fg); li.setColorFilter(fg, PorterDuff.Mode.SRC_IN);
            });
            if (!m.off) row.setOnClickListener(v->m.act.run());
            p.addView(row, new LinearLayout.LayoutParams(this.a.p(MENU_W), this.a.p(MENU_ROW_H)));
            if (!m.off){ row.setId(View.generateViewId()); rows.add(row); if (first==null) first=row; }
        }
        for (int i=0;i<rows.size();i++){
            View r=rows.get(i);
            r.setNextFocusLeftId(r.getId()); r.setNextFocusRightId(r.getId());
            r.setNextFocusUpId(i==0?r.getId():rows.get(i-1).getId());
            r.setNextFocusDownId(i==rows.size()-1?r.getId():rows.get(i+1).getId());
        }
        showMenu(anchor, p, first);
    }
    /** Shows panel p beside anchor as the app menu and focuses first; an already open menu (submenu, rename) is replaced in place. */
    void showMenu(View anchor, LinearLayout p, View first){
        View old=this.a.appMenu;
        if (old==null){
            if (this.a.focus!=null) this.a.focus.remember();
            this.a.menuOwner=anchor;
            pressPop(anchor);
        }
        p.measure(0,0);
        int mw=p.getMeasuredWidth(), mh=p.getMeasuredHeight();
        int[] loc=new int[2]; anchor.getLocationInWindow(loc);
        int sw=this.a.root.getWidth()>0?this.a.root.getWidth():this.a.p(1024), sh=this.a.root.getHeight()>0?this.a.root.getHeight():this.a.p(576);
        int x=loc[0]+anchor.getWidth()+this.a.p(10), y=loc[1];
        if (x+mw>sw-this.a.p(8)) x=loc[0]-mw-this.a.p(10);
        if (x<this.a.p(8)) x=this.a.p(8);
        if (y+mh>sh-this.a.p(8)) y=sh-mh-this.a.p(8);
        if (y<this.a.p(8)) y=this.a.p(8);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(mw, mh);
        lp.leftMargin=x; lp.topMargin=y;
        p.setPivotX(x>=loc[0]?0:mw);
        p.setPivotY(Math.max(0, Math.min(mh, loc[1]+anchor.getHeight()/2f-y)));
        p.setAlpha(0f); p.setScaleX(0.3f); p.setScaleY(0.3f);
        this.a.appMenu=p; this.a.root.addView(p, lp);
        if (old!=null){ old.animate().cancel(); this.a.root.removeView(old); }
        if (old!=null && first!=null) first.requestFocus();
        lockBehind();
        p.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(new android.view.animation.OvershootInterpolator(0.9f)).start();
        final View f0=first;
        this.a.h.post(()->{ if (this.a.appMenu!=null && f0!=null) f0.requestFocus(); });
    }
    boolean dimSlideKey(KeyEvent e){
        int k=e.getKeyCode();
        boolean ok=k==KeyEvent.KEYCODE_DPAD_CENTER||k==KeyEvent.KEYCODE_ENTER||k==KeyEvent.KEYCODE_NUMPAD_ENTER;
        if (ok){
            if (e.getAction()==KeyEvent.ACTION_UP){ this.a.dimSlideIgnore=false; return true; }
            if (e.getAction()!=KeyEvent.ACTION_DOWN) return true;
            if (this.a.dimSlideIgnore && e.getRepeatCount()>0) return true;
            this.a.closeDimSlide(); return true;
        }
        if (e.getAction()!=KeyEvent.ACTION_DOWN) return true;
        if (k==KeyEvent.KEYCODE_BACK){ this.a.closeDimSlide(); return true; }
        if (k==KeyEvent.KEYCODE_DPAD_LEFT){ this.a.dimSlideBy(-1); return true; }
        if (k==KeyEvent.KEYCODE_DPAD_RIGHT){ this.a.dimSlideBy(1); return true; }
        if (k==KeyEvent.KEYCODE_DPAD_UP||k==KeyEvent.KEYCODE_DPAD_DOWN){ this.a.closeDimSlide(); return this.a.dispatchKeyEvent(e); }
        return true;
    }
    boolean menuKey(KeyEvent e){
        int k=e.getKeyCode();
        if (this.a.getCurrentFocus() instanceof android.widget.EditText) return this.a.superDispatchKey(e); // folder rename: keys go to the field (Back is taken before the keyboard)
        if (k==KeyEvent.KEYCODE_BACK){ if (e.getAction()==KeyEvent.ACTION_DOWN) closeMenu(); return true; }
        if (k==KeyEvent.KEYCODE_DPAD_LEFT||k==KeyEvent.KEYCODE_DPAD_RIGHT) return true;
        if (k==KeyEvent.KEYCODE_DPAD_UP||k==KeyEvent.KEYCODE_DPAD_DOWN){
            if (e.getAction()==KeyEvent.ACTION_DOWN) menuMove(k==KeyEvent.KEYCODE_DPAD_DOWN);
            return true;
        }
        return this.a.superDispatchKey(e);
    }
    void menuMove(boolean down){
        if (this.a.appMenu==null) return;
        java.util.ArrayList<View> items=new java.util.ArrayList<>();
        for (int i=0;i<this.a.appMenu.getChildCount();i++){ View c=this.a.appMenu.getChildAt(i); if (c.isFocusable()) items.add(c); }
        if (items.isEmpty()) return;
        View f=this.a.getCurrentFocus(); int ix=items.indexOf(f);
        if (ix<0){ items.get(0).requestFocus(); return; }
        int n=ix+(down?1:-1);
        if (n>=0 && n<items.size()) items.get(n).requestFocus();
    }
    boolean behindLocked(){ return this.a.appMenu!=null || this.a.folders.overlay!=null || this.a.pin.overlay!=null || this.a.launcher.open; }
    /** Confines focus to the topmost overlay; with none open, everything is focusable again. */
    void lockBehind(){
        if (this.a.root==null) return;
        View top=this.a.appMenu!=null?this.a.appMenu:this.a.folders.overlay!=null?this.a.folders.overlay:this.a.pin.overlay!=null?this.a.pin.overlay:this.a.launcher.open?this.a.launcher.screen:null;
        boolean on=top!=null;
        for (int i=0;i<this.a.root.getChildCount();i++){
            View c=this.a.root.getChildAt(i);
            if (c==top){ ((ViewGroup)c).setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS); continue; }
            if (c instanceof ViewGroup){
                ((ViewGroup)c).setDescendantFocusability(on?ViewGroup.FOCUS_BLOCK_DESCENDANTS:ViewGroup.FOCUS_AFTER_DESCENDANTS);
                if (c==this.a.heroG){ c.setFocusable(false); if (this.a.heroBtn!=null) this.a.heroBtn.setFocusable(!on && this.a.settings.heroOn()); }
            }
            else if (c instanceof PillView){
                if (on) c.setFocusable(false);
                else if (c==this.a.gear) c.setFocusable(!this.a.drawerOpen);
                else if (c==this.a.searchV) c.setFocusable(!this.a.drawerOpen && !this.a.dimSlide && !this.a.searchOpen);
                else if (c==this.a.speakV||c==this.a.typeV) c.setFocusable(!this.a.drawerOpen && this.a.searchOpen && !this.a.dimSlide);
                else if (c==this.a.dimBar) c.setFocusable(false);
                else c.setFocusable(true);
            }
            else if (c==this.a.wallpaper.lock) this.a.wallpaper.syncLockFocus();
        }
    }
    void closeMenu(){ closeMenu(true); }
    void closeMenu(boolean back){
        if (this.a.dimSlide) this.a.closeDimSlide();
        if (this.a.appMenu==null) return;
        View owner=this.a.menuOwner; this.a.menuOwner=null;
        final View m=this.a.appMenu; this.a.appMenu=null;
        lockBehind();
        m.animate().cancel();
        m.animate().alpha(0f).scaleX(0.3f).scaleY(0.3f).setDuration(140).setInterpolator(new android.view.animation.AccelerateInterpolator()).withEndAction(()->{ if (m.getParent()!=null) this.a.root.removeView(m); }).start();
        if (owner!=null) pressSettle(owner);
        if (!back) return;
        if (this.a.folders.overlay!=null) this.a.folders.focusIn(owner);
        else if (this.a.focus!=null) this.a.focus.restore();
    }
}
