package com.chris.shieldhome;

import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.media.MediaPlayer;
import android.os.*;
import android.view.*;
import android.widget.ImageView;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * v83: wallpaper behind everything, sourced from Aerial Views through its exported Projectivy
 * wallpaper-provider plugin service (tv.projectivy.plugin.WALLPAPER_PROVIDER). We speak the
 * plugin's AIDL contract over a raw Binder (getWallpapers(TimeElapsed)) and play the returned
 * video URIs muted and looping-through-the-list in a TextureView, centre-cropped.
 */
// Projectivy plugin API: wallpaper-provider api v1 (IWallpaperProviderService getWallpapers/getPreferences/setPreferences), as exported by Aerial Views 1.8.5.
class WallpaperController implements TextureView.SurfaceTextureListener {
    static class Source { final String pkg,label; final boolean current,locked; Source(String pkg,String label,boolean current,boolean locked){this.pkg=pkg;this.label=label;this.current=current;this.locked=locked;} }
    static final String AERIAL_PKG="com.neilturner.aerialviews", PLUGIN_ACTION="tv.projectivy.plugin.WALLPAPER_PROVIDER";
    static final String PLUGIN_DESC="tv.projectivy.plugin.wallpaperprovider.api.IWallpaperProviderService";
    static final int TX_GET_WALLPAPERS=IBinder.FIRST_CALL_TRANSACTION, EVENT_TIME_ELAPSED=1, TYPE_VIDEO=4, MAX_ITEMS=500, MAX_REBINDS=1;
    static final long FADE_MS=800;
    /** v89: switching videos fades the current one out over SWAP_OUT_MS before the player is torn down; onPrepared fades the next one in over FADE_MS. */
    static final long SWAP_OUT_MS=350;
    /** Bottom scrim over the video: WALL_TOP_ALPHA above WALL_DIM_START (fraction of screen height), smoothstep over WALL_DIM_STOPS stops to WALL_DIM_ALPHA black at WALL_DIM_END, solid below. */
    static final float WALL_DIM_START=0.45f, WALL_DIM_END=0.92f; static final int WALL_DIM_ALPHA=225, WALL_DIM_STOPS=24;
    /** Light dim (~6% black) over the rest of the screen: the gradient starts from this alpha and CLAMP carries it to the top edge, so there is no band. */
    static final int WALL_TOP_ALPHA=15;
    /** v84 lock button row [prev][lock][next] starting in Play Now's slot (same x/y/height as the featured card CTA). Invisible (alpha 0, still focusable) unless focused;
     *  fades in with a slide/scale from LOCK_IN_DY/LOCK_IN_SCALE when focus arrives, fades back out when it leaves. */
    static final float LOCK_D=34f, LOCK_X=35f, LOCK_Y=237f, LOCK_IN_DY=8f, LOCK_IN_SCALE=0.85f;
    static final long LOCK_IN_MS=360, LOCK_OUT_MS=220;
    /** Prev/next arrows: same circle at ARROW_SIZE of the lock (chevron scales with it), vertically centred on the lock, LOCK_GAP either side
     *  (group starts at LOCK_X); press pop = scale to ARROW_PRESS_SCALE + ARROW_NUDGE toward its side. */
    static final float ARROW_SIZE=0.6f, ARROW_D=LOCK_D*ARROW_SIZE, LOCK_GAP=6f, ARROW_PRESS_SCALE=0.84f, ARROW_NUDGE=3f;
    static final long ARROW_PRESS_MS=90, ARROW_RELEASE_MS=180;
    /** Locked = the current video loops; the locked URI is remembered so it comes back after a restart. */
    static final String PREF_LOCK="wall_locked", PREF_LOCK_URI="wall_lock_uri";
    static final String PREF_WALL_SRC="wall_src", PREF_WALL_PHOTO="wall_photo_uri", PHOTO="@photo", DARK="@dark", IMAGE_MIME="image/*";
    static final String PHOTO_LABEL="Your photo", DARK_LABEL="Dark", AERIAL_LABEL="Aerial Views";
    final MainActivity a;
    LockButton lock, prev, nextBtn; LockButton[] row;
    TextureView view; ImageView photoView; View scrim; Surface surface; MediaPlayer mp; final List<String> uris=new ArrayList<>(); int idx, fails, resumePos, rebinds; boolean bound, visible, prepared; String boundPackage=""; int photoGen;
    WallpaperController(MainActivity a){ this.a=a; }

    void build(){
        view=new TextureView(a); view.setAlpha(0f); view.setFocusable(false); view.setClickable(false); // stays attached (never GONE) so its surface survives toggles
        view.setSurfaceTextureListener(this);
        a.root.addView(view, 0, new android.widget.FrameLayout.LayoutParams(-1,-1));
        photoView=new ImageView(a); photoView.setScaleType(ImageView.ScaleType.CENTER_CROP); photoView.setVisibility(View.GONE); photoView.setFocusable(false);
        a.root.addView(photoView, 0, new android.widget.FrameLayout.LayoutParams(-1,-1));
        scrim=new View(a){
            final Paint sp=new Paint(); { sp.setDither(true); }
            @Override protected void onSizeChanged(int w, int h, int ow, int oh){ sp.setShader(scrimShader(h)); }
            @Override protected void onDraw(Canvas c){ c.drawRect(0,0,getWidth(),getHeight(),sp); }
        };
        scrim.setFocusable(false); scrim.setAlpha(0f);
        a.root.addView(scrim, 1, new android.widget.FrameLayout.LayoutParams(-1,-1));
        prev=new LockButton(a, LockButton.GLYPH_PREV); nextBtn=new LockButton(a, LockButton.GLYPH_NEXT);
        lock=new LockButton(a, LockButton.GLYPH_LOCK); lock.setVisibility(View.GONE); lock.setFocusable(false); lock.setLocked(locked(), false);
        lock.setOnClickListener(v->toggleLock());
        lock.setOnFocusChangeListener((v,f)->focusLock(f));
        row=new LockButton[]{prev, lock, nextBtn}; // [prev][lock][next], shared by layout, syncLock and focusLock
        float x=LOCK_X;
        for (int i=0;i<row.length;i++){
            float d=row[i]==lock?LOCK_D:ARROW_D;
            if (row[i]!=lock){ row[i].setVisibility(View.GONE); row[i].setAlpha(0f); }
            a.root.addView(row[i], 2+i, a.lp(a.p(d), a.p(d), Gravity.TOP|Gravity.START, a.p(x), a.p(LOCK_Y+(LOCK_D-d)/2f), 0, 0));
            x+=d+LOCK_GAP;
        }
    }
    boolean locked(){ return a.prefs().getBoolean(PREF_LOCK, false); }
    boolean lockShown(){ return lock!=null && lock.getVisibility()==View.VISIBLE; }
    /** Lock button exists (focusable, transparent until focused) only while the wallpaper is on (featured card off). */
    void syncLock(boolean on){
        on=on && providerPackage()!=null;
        if (on==lockShown()){ syncLockFocus(); return; }
        lock.animate().cancel();
        if (!on && lock.isFocused()) a.focus.tabV().requestFocus();
        for (LockButton v: row){ v.animate().cancel(); v.setAlpha(0f); v.setVisibility(on?View.VISIBLE:View.GONE); }
        syncLockFocus();
    }
    /** The one rule for when the lock can take focus: shown, on the home screen (not under the app gallery) and not behind an overlay. */
    void syncLockFocus(){ if (lock!=null) lock.setFocusable(lockShown() && !a.drawerOpen && !a.grid.behindLocked()); }
    /** The lock and its arrows fade/slide in together when the lock gets focus and out when it loses it. */
    void focusLock(boolean f){
        for (LockButton v: row){
            v.animate().cancel(); v.setFlash(false); v.setTranslationX(0);
            // v138: the focused lock is raised (elevation) above the home layers drawn over this row; raise the arrows with it so they show
            // with the lock again instead of only flashing through on Left/Right. Arrows have no outline, so they cast no shadow.
            if (v!=lock) v.setTranslationZ(f?a.p(PillView.FOCUS_LIFT):0);
            if (f){ v.setVisibility(View.VISIBLE); v.setTranslationY(a.p(LOCK_IN_DY)); v.setScaleX(LOCK_IN_SCALE); v.setScaleY(LOCK_IN_SCALE);
                v.animate().alpha(1f).translationY(0).scaleX(1f).scaleY(1f).setDuration(LOCK_IN_MS).setInterpolator(HeroController.DOTS_EASE).start(); }
            else v.animate().alpha(0f).translationY(a.p(LOCK_IN_DY)).scaleX(LOCK_IN_SCALE).scaleY(LOCK_IN_SCALE).setDuration(LOCK_OUT_MS).setInterpolator(HeroController.DOTS_EASE).start();
        }
    }
    /** v138: the app gallery covers the home screen; the lock and its arrows must not stay drawn on top of it. They come back on focus (focusLock). */
    void hideLockRow(){ if (row==null) return; for (LockButton v: row){ v.animate().cancel(); v.setAlpha(0f); v.setTranslationZ(0); } }
    /** Quick pop on the arrow matching a Left/Right: scale down + brighter fill + nudge toward its side, then back. */
    void pressArrow(LockButton b){
        b.animate().cancel(); b.setFlash(true); b.setAlpha(1f); b.setTranslationY(0);
        b.animate().scaleX(ARROW_PRESS_SCALE).scaleY(ARROW_PRESS_SCALE).translationX(a.p(ARROW_NUDGE)*b.glyph).setDuration(ARROW_PRESS_MS).setInterpolator(HeroController.DOTS_EASE)
            .withEndAction(()->{ b.setFlash(false); b.animate().scaleX(1f).scaleY(1f).translationX(0).setDuration(ARROW_RELEASE_MS).setInterpolator(HeroController.DOTS_EASE).start(); }).start();
    }
    void toggleLock(){
        boolean on=!locked();
        android.content.SharedPreferences.Editor e=a.prefs().edit().putBoolean(PREF_LOCK, on);
        if (on && !uris.isEmpty()) e.putString(PREF_LOCK_URI, uris.get(idx%uris.size()));
        e.apply();
        if (mp!=null && prepared) mp.setLooping(on); // still preparing: onPrepared applies locked()
        lock.setLocked(on, true);
    }
    /** Left/Right on the lock: previous/next wallpaper, also while locked (the new one becomes the looped one). */
    void step(int dir){
        if (uris.isEmpty()) return;
        pressArrow(dir<0?prev:nextBtn);
        idx=((idx+dir)%uris.size()+uris.size())%uris.size(); fails=0; resumePos=0;
        swap();
    }
    /** Fade the current video out, then tear the player down and start the one at idx (which fades itself in once prepared).
     *  Repeated calls restart the fade from the current alpha and only the last one plays; stop() cancels it (end actions don't run on cancel). */
    void swap(){
        view.animate().cancel();
        view.animate().alpha(0f).setDuration(SWAP_OUT_MS).withEndAction(()->{ release(); if (visible && a.settings.wallOn()) play(); }).start();
    }

    /** Pref changed or home became visible: show + play when on, stop + release when off. */
    void apply(){
        String src=resolvedSource(); String pkg=providerPackage();
        boolean provider=pkg!=null;
        syncLock(a.settings.wallOn() && provider);
        if(provider&&!pkg.equals(boundPackage)){unbind();uris.clear();idx=0;fails=0;boundPackage=pkg;stop();}
        else if(!provider){unbind();boundPackage="";uris.clear();}
        boolean on=a.settings.wallOn() && visible;
        if (on && !provider && PHOTO.equals(src)){ stop(); loadPhoto(); return; }
        photoGen++; photoView.setVisibility(View.GONE); // any pending photo decode is dropped
        if (!on || !provider){ stop(); return; }
        fails=0;
        if (uris.isEmpty()) fetch(); else play();
    }
    /** The saved photo couldn't be read: Dark until a photo is picked again. */
    boolean photoFailed;
    String source(){ return a.prefs().getString(PREF_WALL_SRC, ""); }
    String photoUri(){ return a.prefs().getString(PREF_WALL_PHOTO, null); }
    /** Saved source, with locked non-free choices treated as unset; unset = Aerial Views and a missing photo or uninstalled provider = Dark (shown, not saved). */
    String resolvedSource(){String src=source();if(!a.unlock.on()&&!DARK.equals(src)&&!AERIAL_PKG.equals(src))src="";if(src.isEmpty())src=AERIAL_PKG;if(PHOTO.equals(src))return photoUri()==null||photoFailed?DARK:PHOTO;if(DARK.equals(src))return DARK;return hasProvider(src)?src:DARK;}
    List<Source> sources(){
        String active=resolvedSource();
        List<Source> out=new ArrayList<>();
        for(android.content.pm.ResolveInfo ri:providers()){String pkg=ri.serviceInfo.packageName;out.add(new Source(pkg,providerLabel(pkg,ri),pkg.equals(active),!a.unlock.on()&&!AERIAL_PKG.equals(pkg)));}
        out.add(new Source(PHOTO,PHOTO_LABEL,PHOTO.equals(active),!a.unlock.on()));out.add(new Source(DARK,DARK_LABEL,DARK.equals(active),false));return out;
    }
    boolean hasProvider(String pkg){for(android.content.pm.ResolveInfo ri:providers())if(pkg.equals(ri.serviceInfo.packageName))return true;return false;}
    /** Provider package in effect (installed), or null for photo/Dark/uninstalled. */
    String providerPackage(){ String src=resolvedSource(); return PHOTO.equals(src)||DARK.equals(src)?null:src; }
    String providerLabel(String pkg, android.content.pm.ResolveInfo ri){ return AERIAL_PKG.equals(pkg)?AERIAL_LABEL:String.valueOf(ri.serviceInfo.applicationInfo.loadLabel(a.pm)); }
    List<android.content.pm.ResolveInfo> providers(){
        Map<String,android.content.pm.ResolveInfo> found=new LinkedHashMap<>();
        try { for(android.content.pm.ResolveInfo ri:a.pm.queryIntentServices(new Intent(PLUGIN_ACTION),0)) if(ri.serviceInfo!=null && ri.serviceInfo.applicationInfo!=null) found.put(ri.serviceInfo.packageName,ri); } catch(Exception ignored){}
        List<android.content.pm.ResolveInfo> out=new ArrayList<>(found.values());
        java.util.Collections.sort(out,(x,y)->String.CASE_INSENSITIVE_ORDER.compare(String.valueOf(x.serviceInfo.applicationInfo.loadLabel(a.pm)),String.valueOf(y.serviceInfo.applicationInfo.loadLabel(a.pm))));
        return out;
    }
    String currentLabel(){ String src=resolvedSource(); if(PHOTO.equals(src))return PHOTO_LABEL; if(DARK.equals(src))return DARK_LABEL; for(android.content.pm.ResolveInfo ri:providers())if(src.equals(ri.serviceInfo.packageName))return providerLabel(src,ri); return DARK_LABEL; }
    void setSource(String src){ a.prefs().edit().putString(PREF_WALL_SRC,src).apply(); apply(); }
    void pickPhoto(){ Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(IMAGE_MIME); if(i.resolveActivity(a.pm)==null)return; try{a.startActivityForResult(i,MainActivity.REQ_WALL_PHOTO);}catch(ActivityNotFoundException ignored){} }
    void photoResult(int result,Intent data){ if(result!=android.app.Activity.RESULT_OK||data==null||data.getData()==null)return; Uri uri=data.getData(); try{a.getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception e){android.util.Log.i("ShieldHome","wallpaper photo: no persistable permission");} String old=photoUri(); if(old!=null&&!old.equals(uri.toString()))try{a.getContentResolver().releasePersistableUriPermission(Uri.parse(old),Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){} a.prefs().edit().putString(PREF_WALL_PHOTO,uri.toString()).putString(PREF_WALL_SRC,PHOTO).apply(); photoFailed=false; apply(); }
    void loadPhoto(){ String value=photoUri(); if(value==null||photoFailed){photoView.setVisibility(View.GONE);scrim.setAlpha(0f);return;} final int gen=++photoGen; final Uri uri=Uri.parse(value); android.util.DisplayMetrics dm=a.getResources().getDisplayMetrics(); final int w=Math.max(1,dm.widthPixels), h=Math.max(1,dm.heightPixels); a.pool.execute(()->{ Bitmap b=null; try{ BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true; try(java.io.InputStream in=a.getContentResolver().openInputStream(uri)){BitmapFactory.decodeStream(in,null,o);} int sample=1;while(o.outWidth/sample>w*2||o.outHeight/sample>h*2)sample*=2; o=new BitmapFactory.Options();o.inSampleSize=sample;try(java.io.InputStream in=a.getContentResolver().openInputStream(uri)){b=BitmapFactory.decodeStream(in,null,o);} }catch(Exception ignored){} final Bitmap bmp=b; a.h.post(()->{if(gen!=photoGen||!visible||!a.settings.wallOn())return;if(bmp==null){photoFailed=true;photoView.setVisibility(View.GONE);scrim.setAlpha(0f);if(a.launcher!=null)a.launcher.reload();return;}photoView.setImageBitmap(bmp);photoView.setVisibility(View.VISIBLE);photoView.setAlpha(1f);scrim.setAlpha(1f);});}); }
    void onResume(){ visible=true; apply(); }
    /** Another app in front (onStop, not onPause, so a Home press on home never touches playback): free the hardware decoder entirely
     *  (remember where we were); apply() on resume rebuilds the player and fades back in. */
    void onStop(){ visible=false; if (mp!=null){ try { resumePos=mp.getCurrentPosition(); } catch (Exception e){ resumePos=0; } } stop(); }
    void onDestroy(){ visible=false; stop(); unbind(); }

    final ServiceConnection conn=new ServiceConnection(){
        @Override public void onServiceConnected(ComponentName n, IBinder b){
            if(!n.getPackageName().equals(providerPackage())||!n.getPackageName().equals(boundPackage))return;
            try { a.pool.execute(()->{ List<String> got=query(b); a.h.post(()->{ if(!n.getPackageName().equals(providerPackage())||!n.getPackageName().equals(boundPackage))return; unbind(); rebinds=0; uris.clear(); uris.addAll(got); int li=uris.indexOf(a.prefs().getString(PREF_LOCK_URI, null)); if (locked() && li>=0) idx=li; android.util.Log.i("ShieldHome","wallpaper provider items="+got.size()); if (visible && a.settings.wallOn()) play(); }); }); } catch (java.util.concurrent.RejectedExecutionException x){ if(n.getPackageName().equals(boundPackage))unbind(); }
        }
        /** Provider process died; the binding stays registered and reconnects, so keep `bound` until unbind() runs. */
        @Override public void onServiceDisconnected(ComponentName n){}
        @Override public void onBindingDied(ComponentName n){ unbind(); if (rebinds++<MAX_REBINDS && uris.isEmpty() && visible && a.settings.wallOn()) fetch(); }
        @Override public void onNullBinding(ComponentName n){ unbind(); android.util.Log.i("ShieldHome","wallpaper: provider returned no binder"); }
    };
    void fetch(){
        if (bound) return;
        String pkg=providerPackage(); if(pkg==null)return;
        Intent i=new Intent(PLUGIN_ACTION).setPackage(pkg);
        try { bound=a.bindService(i, conn, Context.BIND_AUTO_CREATE); } catch (Exception e){ bound=false; }
        if (!bound) android.util.Log.i("ShieldHome","wallpaper: provider unavailable "+pkg);
    }
    void unbind(){ if (bound){ try { a.unbindService(conn); } catch (Exception e){} bound=false; } }

    /** Raw-Binder getWallpapers(in Event): Event = typed TimeElapsed object (Parcelize writes its eventType int). Reply: typed list of Wallpaper. */
    List<String> query(IBinder b){
        List<String> out=new ArrayList<>();
        Parcel d=Parcel.obtain(), r=Parcel.obtain();
        try {
            d.writeInterfaceToken(PLUGIN_DESC);
            d.writeInt(1); d.writeInt(EVENT_TIME_ELAPSED);
            b.transact(TX_GET_WALLPAPERS, d, r, 0);
            r.readException();
            int n=Math.min(r.readInt(), MAX_ITEMS); // remaining entries are simply not read
            for (int i=0;i<n;i++){
                if (r.readInt()==0) continue;
                String uri=r.readString(); int type=r.readInt();
                r.readInt(); r.readString(); r.readString(); r.readString(); r.readString(); // displayMode, title, source, author, actionUri
                if (type==TYPE_VIDEO && uri!=null) out.add(uri);
            }
        } catch (Exception e){ android.util.Log.i("ShieldHome","wallpaper query failed "+e); }
        finally { d.recycle(); r.recycle(); }
        java.util.Collections.shuffle(out);
        return out;
    }

    void play(){
        if (surface==null || uris.isEmpty()) return;
        if (mp!=null){ if (prepared && !mp.isPlaying()) mp.start(); return; } // still preparing: onPrepared starts it
        mp=new MediaPlayer();
        mp.setSurface(surface); mp.setVolume(0f,0f);
        mp.setOnPreparedListener(p->{ prepared=true; fails=0; p.setLooping(locked()); lockCurrent(); crop(p.getVideoWidth(), p.getVideoHeight()); if (resumePos>0){ p.seekTo(resumePos); resumePos=0; } if (visible) p.start(); view.animate().alpha(1f).setDuration(FADE_MS).start(); scrim.animate().alpha(1f).setDuration(FADE_MS).start(); });
        mp.setOnCompletionListener(p->{ fails=0; next(); });
        mp.setOnErrorListener((p,w,x)->{ android.util.Log.i("ShieldHome","wallpaper error "+w+"/"+x); next(); return true; });
        try { mp.setDataSource(a, android.net.Uri.parse(uris.get(idx%uris.size()))); mp.prepareAsync(); } catch (Exception e){ next(); }
    }
    static Shader scrimShader(float h){ return dimShader(h*WALL_DIM_START, h*WALL_DIM_END, WALL_TOP_ALPHA, 0); }
    /** Vertical smoothstep from alpha a0 at y0 to WALL_DIM_ALPHA at y1 (WALL_DIM_STOPS stops) in colour rgb, clamped beyond; shared with the featured card's bottom. */
    static Shader dimShader(float y0, float y1, int a0, int rgb){
        int[] col=new int[WALL_DIM_STOPS]; float[] pos=new float[WALL_DIM_STOPS];
        for (int i=0;i<WALL_DIM_STOPS;i++){ float t=i/(float)(WALL_DIM_STOPS-1); pos[i]=t; col[i]=(Math.round(a0+(WALL_DIM_ALPHA-a0)*t*t*(3-2*t))<<24)|rgb; }
        return new LinearGradient(0,y0,0,y1, col, pos, Shader.TileMode.CLAMP);
    }
    /** The playing video becomes the locked one (after Left/Right, or when error/missing-URI skipping moved past the locked video). */
    void lockCurrent(){ if (!locked()) return; String u=uris.get(idx%uris.size()); if (!u.equals(a.prefs().getString(PREF_LOCK_URI, null))) a.prefs().edit().putString(PREF_LOCK_URI, u).apply(); }
    /** Advance on completion/error (while locked, only errors reach here: the next playable video becomes the locked one via lockCurrent); async, and gives up after a full pass of failures (no recursion on bad URIs). */
    void next(){ resumePos=0; idx=(idx+1)%Math.max(1,uris.size()); if (++fails>uris.size()){ release(); return; } swap(); }
    void release(){ prepared=false; if (mp!=null){ try { mp.reset(); mp.release(); } catch (Exception e){} mp=null; } }
    void stop(){ view.animate().cancel(); view.setAlpha(0f); scrim.animate().cancel(); scrim.setAlpha(0f); release(); }

    /** Centre-crop the video to fill the view. */
    void crop(int vw, int vh){
        float w=view.getWidth(), h=view.getHeight(); if (vw<=0||vh<=0||w<=0||h<=0) return;
        float s=Math.max(w/vw, h/vh); Matrix m=new Matrix(); m.setScale(vw*s/w, vh*s/h, w/2f, h/2f); view.setTransform(m);
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h){ surface=new Surface(st); if (visible && a.settings.wallOn()) play(); }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h){ if (mp!=null) crop(mp.getVideoWidth(), mp.getVideoHeight()); }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st){ release(); if (surface!=null) surface.release(); surface=null; return true; }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture st){}
}
