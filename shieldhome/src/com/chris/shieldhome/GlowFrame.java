package com.chris.shieldhome;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

class GlowFrame extends FrameLayout {
        /** v87: colour halo on focus, tinted from the tile's own content: peak alpha, sample size for the colour read, vertical nudge (units). */
        static final int HALO_ALPHA=105, SAMPLE_W=32, SAMPLE_H=18; static final float HALO_DY=3f;
        /** v138 app-icon highlight: a thin light ring set just off the tile, wrapped in a soft accent glow (bitmap from MainActivity.tileGlowBmp).
         *  GAP = space between tile and ring, STROKE = ring width, FADE = how far the glow reaches past the ring (units); CORE_WHITE = how far the ring colour is lifted from the accent toward white. */
        static final float TILE_HIGHLIGHT_GAP=2.5f, TILE_HIGHLIGHT_STROKE=1.25f, TILE_HIGHLIGHT_FADE=18f, TILE_HIGHLIGHT_CORE_WHITE=0.55f;
        static final int TILE_HIGHLIGHT_ALPHA=255, TILE_HIGHLIGHT_OUTLINE_ALPHA=225;
        final MainActivity activity; FrameLayout inner; float radius; boolean appTile, inFolder, dropHover; Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG), hp = new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG), tileHighlightPaint=new Paint(Paint.ANTI_ALIAS_FLAG), tileGlowPaint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG); float glow=0, fade=1; Bitmap shBm, haloBm, tileGlowBm; int shPad, tint=Color.WHITE; android.animation.ValueAnimator glowAnimator;
        Bitmap sample; Canvas sampleC;
        GlowFrame(MainActivity activity, Context c, FrameLayout in, float r){ super(c); this.activity=activity; inner=in; radius=r; setClipChildren(false); setClipToPadding(false); setClipToOutline(false); setWillNotDraw(false); setLayerType(View.LAYER_TYPE_NONE, null); forceHasOverlappingRendering(false);
            shPad=activity.p(48);
            addView(in, new FrameLayout.LayoutParams(-1,-1));
            in.setLayerType(View.LAYER_TYPE_HARDWARE, null); }
        void markAppTile(){ markAppTile(false); }
        void markAppTile(boolean inFolder){ appTile=true; this.inFolder=inFolder; setDefaultFocusHighlightEnabled(false); }
        static int tileHighlightPad(MainActivity a){ return a.p(TILE_HIGHLIGHT_GAP+TILE_HIGHLIGHT_STROKE)+a.p(TILE_HIGHLIGHT_FADE); }
        void warm(int w, int h){ if (w<=0||h<=0) return; shBm=activity.shadowBmp(w,h,radius); haloBm=activity.haloBmp(w,h,radius); }
        void syncHalo(){ invalidate(); }
        /** Re-read the tile's colour (called as focus arrives, so video cards pick up their current thumbnail). */
        void sampleTint(){
            int w=inner.getWidth(), h=inner.getHeight(); if (w<=0||h<=0) return;
            if (sample==null){ sample=Bitmap.createBitmap(SAMPLE_W, SAMPLE_H, Bitmap.Config.ARGB_8888); sampleC=new Canvas(sample); }
            sample.eraseColor(Color.TRANSPARENT);
            int save=sampleC.save();
            try { sampleC.scale(SAMPLE_W/(float)w, SAMPLE_H/(float)h); inner.draw(sampleC); }
            catch (RuntimeException e){ return; } // e.g. a hardware bitmap in the tile: keep the previous tint
            finally { sampleC.restoreToCount(save); }
            tint=activity.glowColor(sample);
        }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh){ super.onSizeChanged(w,h,ow,oh); shBm=null; haloBm=null; tileGlowBm=null; if (w>0&&h>0) warm(w,h); }
        @Override public void draw(Canvas c){
            float g=glow*fade;
            if (g>0.02f){
                if (!inFolder){ if (shBm==null) shBm=activity.shadowBmp(getWidth(),getHeight(),radius); if (shBm!=null){ sp.setAlpha((int)(160*g)); c.drawBitmap(shBm,-shPad,-shPad+activity.p(19),sp); } }
                if (!appTile){ if (haloBm==null) haloBm=activity.haloBmp(getWidth(),getHeight(),radius); if (haloBm!=null){ hp.setColor(tint); hp.setAlpha((int)(HALO_ALPHA*g)); c.drawBitmap(haloBm,-shPad,-shPad+activity.p(HALO_DY),hp); } }
            }
            super.draw(c);
            if (appTile && (dropHover || isFocused() && activity.prefs().getBoolean(LauncherSettings.PREF_ICON_HIGHLIGHT,false))) drawTileHighlight(c,Math.max(0f,Math.min(1f,glow*fade)));
        }
        void drawTileHighlight(Canvas c,float amount){
            if (amount<=0f) return;
            float gap=activity.p(TILE_HIGHLIGHT_GAP), stroke=activity.p(TILE_HIGHLIGHT_STROKE), inset=gap+stroke/2f;
            int color=activity.theme.accentColor();
            if (tileGlowBm==null) tileGlowBm=activity.tileGlowBmp(getWidth(),getHeight(),radius);
            if (tileGlowBm!=null){ int pad=tileHighlightPad(activity); tileGlowPaint.setColor(color); tileGlowPaint.setAlpha((int)(TILE_HIGHLIGHT_ALPHA*amount)); c.drawBitmap(tileGlowBm,-pad,-pad,tileGlowPaint); }
            float k=TILE_HIGHLIGHT_CORE_WHITE; int core=Color.rgb(Math.round(Color.red(color)+(255-Color.red(color))*k), Math.round(Color.green(color)+(255-Color.green(color))*k), Math.round(Color.blue(color)+(255-Color.blue(color))*k));
            tileHighlightPaint.setStyle(Paint.Style.STROKE); tileHighlightPaint.setStrokeWidth(stroke); tileHighlightPaint.setColor((core&0x00ffffff)|((int)(TILE_HIGHLIGHT_OUTLINE_ALPHA*amount)<<24));
            c.drawRoundRect(-inset,-inset,getWidth()+inset,getHeight()+inset,radius+inset,radius+inset,tileHighlightPaint);
        }
    }
