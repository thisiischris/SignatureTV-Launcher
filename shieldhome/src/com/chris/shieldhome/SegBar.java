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
    /** Label colour follows the moving pill: each label goes dark in proportion to how much of it the pill covers, so text changes colour as the pill flows over it. */
    void color(){
        int dark=Color.rgb(22,22,30),light=Color.rgb(232,232,240);
        if(hw<=0){View highlighted=hi();for(int i=0;i<getChildCount();i++)((TextView)getChildAt(i)).setTextColor(getChildAt(i)==highlighted?dark:light);return;}
        float cx=hx+hw/2, l=cx-hw*hs/2, r=cx+hw*hs/2;
        for(int i=0;i<getChildCount();i++){ View v=getChildAt(i); float cw=v.getWidth(); if(cw<=0)continue;
            float t=Math.max(0f,Math.min(1f,(Math.min(r,v.getLeft()+cw)-Math.max(l,v.getLeft()))/cw));
            ((TextView)v).setTextColor(lerp(light,dark,t)); }
    }
    static int lerp(int a,int b,float t){ return Color.rgb(Math.round(Color.red(a)+(Color.red(b)-Color.red(a))*t),Math.round(Color.green(a)+(Color.green(b)-Color.green(a))*t),Math.round(Color.blue(a)+(Color.blue(b)-Color.blue(a))*t)); }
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
    /** v138 flowing selector: the pill's leading edge sets off first and fast, the trailing edge follows a beat later, so the pill
     *  stretches toward the next tab like liquid and then gathers itself there; while stretched it thins a little (FLOW_SQUISH).
     *  FLOW_LEAD speeds the leading edge, FLOW_TRAIL delays the trailing edge (both as shares of FLOW_MS). */
    static final int FLOW_MS=420; static final float FLOW_LEAD=1.5f, FLOW_TRAIL=0.24f, FLOW_SQUISH=0.14f;
    static final android.view.animation.Interpolator FLOW_EASE=new android.view.animation.PathInterpolator(0.3f,0f,0.12f,1f);
    float squish; final RectF shadowDst=new RectF();
    /** Every segment shares one width (size()). */
    float segRestW(){ View s=hi(); return s.getWidth()>0?s.getWidth():hw; }
    void slide(boolean animate){
        View segment=hi();float nx=segment.getLeft(),nw=segment.getWidth();
        if(nw<=0){post(()->slide(false));return;}
        if(ha!=null)ha.cancel();
        if(!animate||hw<=0){hx=nx;hw=nw;squish=0;invalidate();color();return;}
        final float l0=hx,r0=hx+hw,l1=nx,r1=nx+nw,w0=hw; final boolean right=l1+r1>=l0+r0;
        if(Math.abs(l1-l0)<0.5f&&Math.abs(r1-r0)<0.5f){squish=0;invalidate();color();return;}
        ha=android.animation.ValueAnimator.ofFloat(0,1);ha.setDuration(FLOW_MS);ha.setInterpolator(new android.view.animation.LinearInterpolator());
        ha.addUpdateListener(a->{
            float u=(Float)a.getAnimatedValue();
            float lead=FLOW_EASE.getInterpolation(Math.min(1f,u*FLOW_LEAD)), trail=FLOW_EASE.getInterpolation(Math.max(0f,(u-FLOW_TRAIL)/(1f-FLOW_TRAIL)));
            float l=l0+(l1-l0)*(right?trail:lead), r=r0+(r1-r0)*(right?lead:trail);
            hx=l; hw=Math.max(1f,r-l);
            float rest=w0+(nw-w0)*lead; // the width it would have without the stretch
            squish=FLOW_SQUISH*Math.max(0f,Math.min(1f,(hw-rest)/Math.max(1f,rest)));
            invalidate(); color();
        });
        ha.start();
    }
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){super.onLayout(changed,l,t,r,b);if(ha==null||!ha.isRunning())slide(false);color();}
    @Override protected void dispatchDraw(Canvas c){float w=getWidth(),h=getHeight(),radius=h/2;trackPaint.setColor(activity.theme.surface());c.drawRoundRect(0,0,w,h,radius,radius,trackPaint);if(hw>0){float cx=hx+hw/2,cy=h/2,sw=hw*hs,sh=h*hs*(1f-squish),sr=sh/2;
            // Shadow: one cached bitmap at the bar's rest size, stretched to the moving pill (a new bitmap per frame would pile up in the cache).
            int bw=Math.max(1,Math.round(segRestW()*hs)),bh=Math.max(1,Math.round(h*hs));Bitmap shadow=activity.shadowBmp(bw,bh,bh/2f);
            if(shadow!=null){shadowPaint.setAlpha(Math.max(0,Math.min(130,(int)(130*(hs-1f)/0.04f))));int pad=activity.p(48);shadowDst.set(cx-sw/2-pad,cy-sh/2-pad+activity.p(19),cx+sw/2+pad,cy+sh/2+pad+activity.p(19));c.drawBitmap(shadow,null,shadowDst,shadowPaint);}highlightPaint.setColor(activity.theme.tabHighlight());c.drawRoundRect(cx-sw/2,cy-sh/2,cx+sw/2,cy+sh/2,sr,sr,highlightPaint);}super.dispatchDraw(c);}
}
