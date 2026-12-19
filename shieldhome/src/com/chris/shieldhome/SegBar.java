package com.chris.shieldhome;

import android.graphics.*;
import android.view.*;
import android.widget.*;

class SegBar extends LinearLayout {
    static final String PLAY="Play Next";
    static final float SEG_PAD=36f;
    static final int PLAY_TAB=0, OTHER_TAB=1, LIVE_TAB=2, PILL_COUNT=4; // LIVE_TAB: dev builds only (LiveTv)
    final MainActivity activity;
    TextView play; final TextView[] pills=new TextView[PILL_COUNT];
    View sel;
    float hx, hw, hs=1f;
    android.animation.ValueAnimator ha, pa;
    final Paint trackPaint=new Paint(Paint.ANTI_ALIAS_FLAG), highlightPaint=new Paint(Paint.ANTI_ALIAS_FLAG), shadowPaint=new Paint(Paint.ANTI_ALIAS_FLAG);

    SegBar(MainActivity activity){
        super(activity); this.activity=activity;
        setOrientation(HORIZONTAL); setGravity(Gravity.CENTER_VERTICAL); setPadding(0,0,0,0); setWillNotDraw(false); setClipChildren(false); setClipToPadding(false);
        play=seg(PLAY,PLAY_TAB);
        for(int i=0;i<PILL_COUNT;i++){ final int index=i; pills[i]=seg("",(index+1)); pills[i].setOnClickListener(v->{ String src=activity.launcher.refreshPillSrc(index); if(LauncherSettings.SRC_LIVE.equals(src)){ if(activity.live!=null) activity.live.openApp(); } else if(src!=null) activity.launchPkg(src); }); }
        size();
    }

    TextView seg(String label,Object tag){
        TextView t=activity.text(label,12,Color.rgb(232,232,240),"sans-serif"); t.setTag(tag); t.setId(View.generateViewId()); t.setFocusable(true); t.setClickable(true); t.setGravity(Gravity.CENTER); t.setSingleLine(true); t.setDefaultFocusHighlightEnabled(false); t.setOnFocusChangeListener(this::segFocus); addView(t,new LinearLayout.LayoutParams(0,-1)); return t;
    }
    static int tabOf(View v){ return v!=null && v.getTag() instanceof Integer ? (Integer)v.getTag() : -1; }

    void segFocus(View v,boolean focused){
        if(focused){
            sel=v;
            if(v!=play){ int index=tabOf(v)-1; String src=activity.launcher.refreshPillSrc(index);
                if(LauncherSettings.SRC_LIVE.equals(src)) pick(LIVE_TAB);
                else if(src!=null){ activity.tab=OTHER_TAB; boolean changed=!src.equals(activity.cards.focusApp); activity.cards.focusApp=src; if(changed){activity.refreshCards();activity.resetCardRow();} }
            }else pick(PLAY_TAB);
            lift(true); slide(hw>0); color();
        }else post(()->{ if(!hasFocus()){ lift(false); slide(true); color(); } });
    }
    void pick(int tab){ boolean changed=tab>=0&&(tab!=activity.tab||activity.cards.focusApp!=null); if(tab>=0)activity.tab=tab;activity.cards.focusApp=null;if(changed){activity.refreshCards();activity.resetCardRow();} slide(hw>0);color(); }
    View tabSeg(){ if(activity.tab==PLAY_TAB&&play.getVisibility()==VISIBLE)return play; for(TextView t:pills)if(t.getVisibility()==VISIBLE)return t; return play; }
    View hi(){ if(sel!=null&&sel.getVisibility()==VISIBLE)return sel; return tabSeg(); }
    void color(){ int dark=Color.rgb(22,22,30),light=Color.rgb(232,232,240);View highlighted=hi();for(int i=0;i<getChildCount();i++)((TextView)getChildAt(i)).setTextColor(getChildAt(i)==highlighted?dark:light); }
    void lift(boolean on){float to=on?1.18f:1f;if(on&&hs>1.02f)return;if(Math.abs(hs-to)<0.005f)return;if(pa!=null)pa.cancel();pa=android.animation.ValueAnimator.ofFloat(hs,to);pa.setDuration(340);pa.setInterpolator(new android.view.animation.OvershootInterpolator(1.1f));pa.addUpdateListener(a->{hs=(Float)a.getAnimatedValue();invalidate();});pa.start();}
    static void show(View v,boolean on){v.setVisibility(on?VISIBLE:GONE);v.setFocusable(on);}
    void apply(boolean playNext){
        for(int i=0;i<PILL_COUNT;i++)activity.launcher.refreshPillSrc(i);
        activity.cards.focusApp=null;boolean had=hasFocus();show(play,playNext);boolean any=playNext;
        for(int i=0;i<PILL_COUNT;i++){TextView t=pills[i];t.setTag(i+1);t.setText(activity.launcher.pillName(i));show(t,activity.launcher.pillShown(i));any|=t.getVisibility()==VISIBLE;}
        setVisibility(any?VISIBLE:GONE); View active=sel!=null&&sel.getVisibility()==VISIBLE&&sel.hasFocus()?sel:tabSeg(); activity.tab=any&&active==play?PLAY_TAB:any?OTHER_TAB:PLAY_TAB;
        if(active!=play&&any){String src=activity.launcher.refreshPillSrc(tabOf(active)-1);if(LauncherSettings.SRC_LIVE.equals(src))activity.tab=LIVE_TAB;else if(src!=null)activity.cards.focusApp=src;}
        if(had&&!hasFocus()){if(any)active.requestFocus();else activity.focus.focusHomeApp();} size();slide(false);color();
    }
    void size(){float max=play.getPaint().measureText(play.getText().toString());for(TextView t:pills)max=Math.max(max,t.getPaint().measureText(t.getText().toString()));int width=Math.round(max)+activity.p(SEG_PAD);for(int i=0;i<getChildCount();i++)getChildAt(i).getLayoutParams().width=width;requestLayout();}
    void slide(boolean animate){View segment=hi();float nx=segment.getLeft(),nw=segment.getWidth();if(nw<=0){post(()->slide(false));return;}if(!animate){hx=nx;hw=nw;invalidate();return;}if(ha!=null)ha.cancel();float x0=hx,w0=hw;ha=android.animation.ValueAnimator.ofFloat(0,1);ha.setDuration(250);ha.setInterpolator(new android.view.animation.PathInterpolator(0.16f,1f,0.3f,1f));ha.addUpdateListener(a->{float u=(Float)a.getAnimatedValue();hx=x0+(nx-x0)*u;hw=w0+(nw-w0)*u;invalidate();});ha.start();}
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){super.onLayout(changed,l,t,r,b);if(ha==null||!ha.isRunning())slide(false);color();}
    @Override protected void dispatchDraw(Canvas c){float w=getWidth(),h=getHeight(),radius=h/2;trackPaint.setColor(activity.theme.surface());c.drawRoundRect(0,0,w,h,radius,radius,trackPaint);if(hw>0){float cx=hx+hw/2,cy=h/2,sw=hw*hs,sh=h*hs,sr=sh/2;Bitmap shadow=activity.shadowBmp(Math.max(1,(int)sw),Math.max(1,(int)sh),sr);if(shadow!=null){shadowPaint.setAlpha(Math.max(0,Math.min(130,(int)(130*(hs-1f)/0.04f))));int pad=activity.p(48);c.drawBitmap(shadow,cx-sw/2-pad,cy-sh/2-pad+activity.p(19),shadowPaint);}highlightPaint.setColor(activity.theme.tabHighlight());c.drawRoundRect(cx-sw/2,cy-sh/2,cx+sw/2,cy+sh/2,sr,sr,highlightPaint);}super.dispatchDraw(c);}
}
