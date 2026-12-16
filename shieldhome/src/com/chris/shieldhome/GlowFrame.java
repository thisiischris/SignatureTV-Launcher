package com.chris.shieldhome;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

class GlowFrame extends FrameLayout {
        /** v87: colour halo on focus, tinted from the tile's own content: peak alpha, sample size for the colour read, vertical nudge (units). */
        static final int HALO_ALPHA=105, SAMPLE_W=32, SAMPLE_H=18; static final float HALO_DY=3f;
        /** v116: app-tile highlight (units), pre-rendered once per size: outline GAP outside the tile, OUTER-blurred halo starting at the outline's outer edge.
         *  Skia sigma ~ 0.577*BLUR (~4 units) and the fade is gone by ~3 sigma, so it ends ~14.5 units out, inside REACH (no clipped edge). OUTER peaks at half its alpha: GLOW 192 -> ~38% at the outline. */
        static final float HIGHLIGHT_REACH=16f, HIGHLIGHT_GAP=1f, HIGHLIGHT_STROKE=1.5f, HIGHLIGHT_BLUR=6.5f;
        static final int HIGHLIGHT_OUTLINE=Color.argb(180,255,255,255), HIGHLIGHT_GLOW=Color.argb(192,255,255,255);
        final MainActivity activity; FrameLayout inner; float radius; boolean appTile; Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG), hp = new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG); float glow=0, fade=1; Bitmap shBm, haloBm; int shPad, tint=Color.WHITE; android.animation.ValueAnimator glowAnimator; HighlightView highlight;
        Bitmap sample; Canvas sampleC;
        GlowFrame(MainActivity activity, Context c, FrameLayout in, float r){ super(c); this.activity=activity; inner=in; radius=r; setClipChildren(false); setClipToPadding(false); setClipToOutline(false); setWillNotDraw(false); setLayerType(View.LAYER_TYPE_NONE, null); forceHasOverlappingRendering(false);
            shPad=activity.p(48);
            addView(in, new FrameLayout.LayoutParams(-1,-1));
            in.setLayerType(View.LAYER_TYPE_HARDWARE, null); }
        void updateHighlight(){ if (highlight==null && appTile){ highlight=new HighlightView(getContext()); int reach=activity.p(HIGHLIGHT_REACH); FrameLayout.LayoutParams hlp=new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER); hlp.setMargins(-reach,-reach,-reach,-reach); addView(highlight,hlp); } if (highlight!=null) highlight.setVisibility(appTile && isFocused() && activity.prefs().getBoolean(LauncherSettings.PREF_ICON_HIGHLIGHT,false)?View.VISIBLE:View.GONE); }
        class HighlightView extends View {
            final Paint bp=new Paint(Paint.FILTER_BITMAP_FLAG); Bitmap bm;
            HighlightView(Context c){ super(c); setVisibility(View.GONE); }
            @Override protected void onSizeChanged(int w, int h, int ow, int oh){ super.onSizeChanged(w,h,ow,oh); bm=null; }
            @Override protected void onDraw(Canvas c){ if (bm==null) bm=highlightBmp(getWidth(),getHeight()); if (bm!=null) c.drawBitmap(bm,0,0,bp); }
        }
        /** Highlight for a HighlightView of w x h (tile + REACH on each side), software-rendered once and shared through the activity's glow cache. */
        Bitmap highlightBmp(int w, int h){
            if (w<=0||h<=0) return null;
            String k="hl:"+w+"x"+h+":"+(int)radius;
            Bitmap hit=activity.glowBmps.get(k); if (hit!=null && !hit.isRecycled()) return hit;
            int reach=activity.p(HIGHLIGHT_REACH), gap=activity.p(HIGHLIGHT_GAP), stroke=activity.p(HIGHLIGHT_STROKE);
            Bitmap bm=Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c=new Canvas(bm);
            Paint pt=new Paint(Paint.ANTI_ALIAS_FLAG);
            float e=reach-gap-stroke, er=radius+gap+stroke; // outline's outer edge: the halo starts exactly here
            pt.setColor(HIGHLIGHT_GLOW); pt.setMaskFilter(new BlurMaskFilter(activity.p(HIGHLIGHT_BLUR), BlurMaskFilter.Blur.OUTER));
            c.drawRoundRect(e, e, w-e, h-e, er, er, pt);
            float o=reach-gap-stroke/2f, or=radius+gap+stroke/2f; // stroke centre
            pt.setMaskFilter(null); pt.setStyle(Paint.Style.STROKE); pt.setStrokeWidth(stroke); pt.setColor(HIGHLIGHT_OUTLINE);
            c.drawRoundRect(o, o, w-o, h-o, or, or, pt);
            activity.glowBmps.put(k, bm); return bm;
        }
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
        @Override protected void onSizeChanged(int w, int h, int ow, int oh){ super.onSizeChanged(w,h,ow,oh); shBm=null; haloBm=null; if (w>0&&h>0) warm(w,h); }
        @Override public void draw(Canvas c){
            float g=glow*fade;
            if (g>0.02f){
                if (shBm==null) shBm=activity.shadowBmp(getWidth(),getHeight(),radius);
                if (shBm!=null){ sp.setAlpha((int)(160*g)); c.drawBitmap(shBm,-shPad,-shPad+activity.p(19),sp); }
                if (haloBm==null) haloBm=activity.haloBmp(getWidth(),getHeight(),radius);
                if (haloBm!=null){ hp.setColor(tint); hp.setAlpha((int)(HALO_ALPHA*g)); /* ALPHA_8 mask: drawn in the paint colour */ c.drawBitmap(haloBm,-shPad,-shPad+activity.p(HALO_DY),hp); }
            }
            super.draw(c);
        }
    }
