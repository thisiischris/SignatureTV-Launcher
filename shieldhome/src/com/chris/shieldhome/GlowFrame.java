package com.chris.shieldhome;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

class GlowFrame extends FrameLayout {
        /** v87: colour halo on focus, tinted from the tile's own content: peak alpha, sample size for the colour read, vertical nudge (units). */
        static final int HALO_ALPHA=105, SAMPLE_W=32, SAMPLE_H=18; static final float HALO_DY=3f;
        /** v138 app-icon highlight: no outline. The selected icon is lit from behind by its own brand colour: a wide, soft
         *  bloom (BACKLIGHT_*) under a brighter, tighter core (CORE_*) that hugs the tile edges, both drawn behind the tile.
         *  Bitmaps from MainActivity.backlightBmp; DY nudges the light down so it pools below the tile like a real backlight (units). */
        static final int BACKLIGHT_ALPHA=170, CORE_ALPHA=115, FOLDER_BACKLIGHT_ALPHA=125; static final float BACKLIGHT_DY=6f, CORE_DY=2f;
        final MainActivity activity; FrameLayout inner; float radius; boolean appTile, inFolder, dropHover; Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG), hp = new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG), lightPaint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG); float glow=0, fade=1; Bitmap shBm, haloBm, backBm, coreBm; int shPad, tint=Color.WHITE; android.animation.ValueAnimator glowAnimator;
        Bitmap sample; Canvas sampleC;
        GlowFrame(MainActivity activity, Context c, FrameLayout in, float r){ super(c); this.activity=activity; inner=in; radius=r; setClipChildren(false); setClipToPadding(false); setClipToOutline(false); setWillNotDraw(false); setLayerType(View.LAYER_TYPE_NONE, null); forceHasOverlappingRendering(false);
            shPad=activity.p(48);
            addView(in, new FrameLayout.LayoutParams(-1,-1));
            in.setLayerType(View.LAYER_TYPE_HARDWARE, null); }
        void markAppTile(){ markAppTile(false); }
        void markAppTile(boolean inFolder){ appTile=true; this.inFolder=inFolder; setDefaultFocusHighlightEnabled(false); }
        void warm(int w, int h){ if (w<=0||h<=0) return; shBm=activity.shadowBmp(w,h,radius); haloBm=activity.haloBmp(w,h,radius); }
        void syncHalo(){ invalidate(); }
        /** Re-read the tile's colour (called as focus arrives, so video cards pick up their current thumbnail and app icons their brand colour). */
        void sampleTint(){
            int w=inner.getWidth(), h=inner.getHeight(); if (w<=0||h<=0) return;
            if (sample==null){ sample=Bitmap.createBitmap(SAMPLE_W, SAMPLE_H, Bitmap.Config.ARGB_8888); sampleC=new Canvas(sample); }
            sample.eraseColor(Color.TRANSPARENT);
            int save=sampleC.save();
            try { sampleC.scale(SAMPLE_W/(float)w, SAMPLE_H/(float)h); inner.draw(sampleC); }
            catch (RuntimeException e){ return; } // e.g. a hardware bitmap in the tile: keep the previous tint
            finally { sampleC.restoreToCount(save); }
            tint=appTile?activity.glowColor(sample, 0.004):activity.glowColor(sample);
        }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh){ super.onSizeChanged(w,h,ow,oh); shBm=null; haloBm=null; backBm=null; coreBm=null; if (w>0&&h>0) warm(w,h); }
        boolean highlightOn(){ return appTile && (dropHover || isFocused() && activity.prefs().getBoolean(LauncherSettings.PREF_ICON_HIGHLIGHT,false)); }
        @Override public void draw(Canvas c){
            float g=glow*fade;
            if (g>0.02f){
                if (!inFolder){ if (shBm==null) shBm=activity.shadowBmp(getWidth(),getHeight(),radius); if (shBm!=null){ sp.setAlpha((int)(160*g)); c.drawBitmap(shBm,-shPad,-shPad+activity.p(19),sp); } }
                if (!appTile){ if (haloBm==null) haloBm=activity.haloBmp(getWidth(),getHeight(),radius); if (haloBm!=null){ hp.setColor(tint); hp.setAlpha((int)(HALO_ALPHA*g)); c.drawBitmap(haloBm,-shPad,-shPad+activity.p(HALO_DY),hp); } }
                else if (highlightOn()) drawBacklight(c, Math.min(1f, g));
            }
            super.draw(c);
        }
        /** Coloured light behind the selected app icon; the tile itself covers the middle, so only the glow around it shows. */
        void drawBacklight(Canvas c, float amount){
            int w=getWidth(), h=getHeight(); if (w<=0||h<=0) return;
            if (backBm==null) backBm=activity.backlightBmp(w,h,radius,MainActivity.BACKLIGHT_BLUR,MainActivity.BACKLIGHT_SPREAD);
            if (coreBm==null) coreBm=activity.backlightBmp(w,h,radius,MainActivity.CORE_BLUR,MainActivity.CORE_SPREAD);
            lightPaint.setColor(tint);
            int save=c.save();
            // Keep the light off the tile itself: translucent tiles (e.g. icon-on-glass) would otherwise be tinted through.
            tileClip.rewind(); tileClip.addRoundRect(0,0,w,h,radius,radius,Path.Direction.CW); c.clipOutPath(tileClip);
            lightPaint.setAlpha((int)((inFolder?FOLDER_BACKLIGHT_ALPHA:BACKLIGHT_ALPHA)*amount)); int bp=activity.backlightPad(MainActivity.BACKLIGHT_BLUR,MainActivity.BACKLIGHT_SPREAD); c.drawBitmap(backBm,-bp,-bp+activity.p(BACKLIGHT_DY),lightPaint);
            // v138: no tight core in folders: on the folder glass it read as a see-through frame around the selected icon, so only the soft bloom shows there.
            if (!inFolder){ lightPaint.setAlpha((int)(CORE_ALPHA*amount)); int cp=activity.backlightPad(MainActivity.CORE_BLUR,MainActivity.CORE_SPREAD); c.drawBitmap(coreBm,-cp,-cp+activity.p(CORE_DY),lightPaint); }
            c.restoreToCount(save);
        }
        final Path tileClip=new Path();
    }
