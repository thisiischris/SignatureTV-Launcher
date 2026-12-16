package com.chris.shieldhome;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

class SegBar extends LinearLayout {
        static final String PLAY="Play Next", LIVE="Live TV";
        /** Segment width = widest shown label + SEG_PAD. v104: SLOTS optional extra pills after Live TV (Launcher settings); tag = tab (Integer) or app package (String). */
        static final float SEG_PAD=36f; static final int SLOTS=2;
        final MainActivity activity; TextView play, live; final TextView[] slots=new TextView[SLOTS]; View sel; float hx, hw, hs=1f; android.animation.ValueAnimator ha, pa;
        final Paint trackPaint=new Paint(Paint.ANTI_ALIAS_FLAG), highlightPaint=new Paint(Paint.ANTI_ALIAS_FLAG), shadowPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        SegBar(MainActivity activity){
            super(activity); this.activity=activity;
            setOrientation(HORIZONTAL); setGravity(Gravity.CENTER_VERTICAL);
            setPadding(0,0,0,0); setWillNotDraw(false); setClipChildren(false); setClipToPadding(false);
            play=seg(PLAY, 0); live=seg(LIVE, 1);
            for (int i=0;i<SLOTS;i++){ slots[i]=seg("", null); show(slots[i], false); slots[i].setOnClickListener(v->{ if (v.getTag() instanceof String) activity.launchPkg((String)v.getTag()); }); }
            size();
        }
        TextView seg(String s, Object tag){
            TextView t=mk(s); t.setTag(tag); t.setId(View.generateViewId());
            t.setOnFocusChangeListener(this::segFocus);
            addView(t, new LinearLayout.LayoutParams(0,-1));
            return t;
        }
        TextView mk(String s){
            TextView t=activity.text(s,12,Color.rgb(232,232,240),"sans-serif");
            t.setFocusable(true); t.setClickable(true); t.setGravity(Gravity.CENTER);
            t.setPadding(0,0,0,0); t.setSingleLine(true);
            t.setDefaultFocusHighlightEnabled(false);
            return t;
        }
        static int tabOf(View v){ return v!=null && v.getTag() instanceof Integer ? (Integer)v.getTag() : -1; }
        /** Focusing a tab segment selects its tab; an app pill only takes the highlight while focused. */
        void segFocus(View v, boolean f){
            if (f){ sel=v; pick(tabOf(v)); lift(true); }
            else post(()->{ if (!hasFocus()){ lift(false); if (tabOf(sel)<0){ slide(true); color(); } } });
        }
        void pick(int t){
            boolean ch=t>=0 && t!=activity.tab;
            if (ch){ activity.tab=t; activity.refreshCards(); activity.resetCardRow(); }
            slide(hw>0); color();
        }
        /** Segment for the current tab: its built-in one, else an extra pill showing it, else whichever built-in is shown. */
        View tabSeg(){
            View b=activity.tab==0?play:live;
            if (b.getVisibility()==VISIBLE) return b;
            for (TextView s: slots) if (s.getVisibility()==VISIBLE && tabOf(s)==activity.tab) return s;
            return play.getVisibility()==VISIBLE?play:live;
        }
        /** Highlighted segment: the last focused one while it still stands for the current tab (an app pill only while focused), else tabSeg(). */
        View hi(){ return sel!=null && sel.getVisibility()==VISIBLE && (tabOf(sel)<0 ? sel.hasFocus() : tabOf(sel)==activity.tab) ? sel : tabSeg(); }
        void color(){
            int d=Color.rgb(22,22,30), l=Color.rgb(232,232,240); View h=hi();
            for (int i=0;i<getChildCount();i++) ((TextView)getChildAt(i)).setTextColor(getChildAt(i)==h?d:l);
        }
        void lift(boolean on){
            float to=on?1.18f:1f;
            if (on && hs>1.02f) return;
            if (Math.abs(hs-to)<0.005f) return;
            if (pa!=null) pa.cancel();
            pa=android.animation.ValueAnimator.ofFloat(hs, to); pa.setDuration(340);
            pa.setInterpolator(new android.view.animation.OvershootInterpolator(1.1f));
            pa.addUpdateListener(a->{ hs=(Float)a.getAnimatedValue(); invalidate(); });
            pa.start();
        }
        static void show(View v, boolean on){ v.setVisibility(on?VISIBLE:GONE); v.setFocusable(on); }
        /** Play Next when it has content; Live TV unless turned off in Launcher settings (kept while Play Next is empty so the bar never goes blank);
         *  extra pills as configured (a Play Next pill hides with Play Next). The tab falls back to a shown one, and focus on a hidden segment moves to it. */
        void apply(boolean pn){
            boolean had=hasFocus();
            show(play, pn); show(live, activity.launcher.liveOn() || !pn);
            for (int i=0;i<SLOTS;i++){
                String[] c=activity.launcher.slot(i);
                Object tag=c==null?null:LauncherSettings.SRC_PLAY.equals(c[0])?(Object)0:LauncherSettings.SRC_LIVE.equals(c[0])?(Object)1:c[0];
                slots[i].setTag(tag); slots[i].setText(c==null?"":c[1]);
                show(slots[i], c!=null && (pn || tabOf(slots[i])!=0));
            }
            activity.tab=tabOf(tabSeg());
            if (had && !hasFocus()) tabSeg().requestFocus();
            size(); slide(false); color();
        }
        void size(){
            int sw=0;
            for (int i=0;i<getChildCount();i++){ TextView t=(TextView)getChildAt(i); if (t==play || t==live || t.getVisibility()==VISIBLE) sw=Math.max(sw, Math.round(t.getPaint().measureText(t.getText().toString()))); }
            sw+=activity.p(SEG_PAD);
            for (int i=0;i<getChildCount();i++) getChildAt(i).getLayoutParams().width=sw;
            requestLayout();
        }
        void slide(boolean anim){
            View s=hi();
            float nx=s.getLeft(), nw=s.getWidth();
            if (nw<=0){ post(()->slide(false)); return; }
            if (!anim){ hx=nx; hw=nw; invalidate(); return; }
            if (ha!=null) ha.cancel();
            float x0=hx, w0=hw;
            ha=android.animation.ValueAnimator.ofFloat(0,1); ha.setDuration(250);
            ha.setInterpolator(new android.view.animation.PathInterpolator(0.16f,1f,0.3f,1f));
            ha.addUpdateListener(a->{ float u=(Float)a.getAnimatedValue(); hx=x0+(nx-x0)*u; hw=w0+(nw-w0)*u; invalidate(); });
            ha.start();
        }
        @Override protected void onLayout(boolean ch, int l, int t, int r, int b){
            super.onLayout(ch,l,t,r,b);
            if (ha==null || !ha.isRunning()) slide(false);
            color();
        }
        @Override protected void dispatchDraw(Canvas c){
            float w=getWidth(), hh=getHeight(), rr=hh/2;
            Paint pt=trackPaint;
            pt.setColor(Color.argb(140,60,58,75));
            c.drawRoundRect(0,0,w,hh,rr,rr,pt);
            pt.setStyle(Paint.Style.FILL);
            if (hw>0){
                float cx=hx+hw/2, cy=hh/2, sw=hw*hs, sh=hh*hs, sr=sh/2;
                Bitmap sb=activity.shadowBmp(Math.max(1,(int)sw), Math.max(1,(int)sh), sr);
                if (sb!=null){ shadowPaint.setAlpha(Math.max(0,Math.min(130,(int)(130*(hs-1f)/0.04f)))); int pad=activity.p(48); c.drawBitmap(sb, cx-sw/2-pad, cy-sh/2-pad+activity.p(19), shadowPaint); }
                highlightPaint.setColor(Color.rgb(229,227,228));
                c.drawRoundRect(cx-sw/2, cy-sh/2, cx+sw/2, cy+sh/2, sr, sr, highlightPaint);
            }
            super.dispatchDraw(c);
        }
    }
