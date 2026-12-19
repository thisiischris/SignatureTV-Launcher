package com.chris.shieldhome;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.*;

class CardsController {
    final MainActivity a;
    // Card row geometry (mockup px) and the focus caption shown under the focused card.
    static final float CARD_W=184.4f, CARD_H=112, CARD_GAP=8, ROW_PAD=20;
    // Card row frame (mockup px) as placed by HomeLayout.
    static final float WRAP_X=15, WRAP_Y=320, WRAP_W=994, WRAP_H=160;
    // Caption: the text block height comes from measured font metrics; the badge matches it. CAP_EDGE = right screen margin the title may run to; CAP_TITLE_LINES = title wrap limit.
    static final float CAP_GAP=14, CAP_TITLE=13, CAP_SUB=10.5f, CAP_LINE_GAP=0, CAP_TEXT_GAP=8, CAP_EDGE=35, CAP_GRID_CLEAR=6, ROW_LIFT=35;
    static final int CAP_TITLE_LINES=2;
    // Platform badge (the pre-v80 tile badge, 36x20 aspect) sized to the caption's two-line height.
    static final float BADGE_ASPECT=36f/20f, BADGE_R=4;
    static final float BAR_W=166, BAR_H=2.5f, BAR_X=9, BAR_Y=8;
    static final String SUB_RESUME="Resume watching", SUB_NEW="New";
    static final int FOCUS_MS=220, VISIBLE_CARDS=5;
    final Map<View,String[]> capMeta = new WeakHashMap<>();
    LinearLayout capLine; ImageView capIcon; TextView capText, capSub; int capBlockH; boolean rowLifted;
    String cardsBindSig="";
    String focusApp;
    CardsController(MainActivity a) { this.a = a; }

    String cardSig(){
        StringBuilder b=new StringBuilder(focusApp!=null?"A|"+focusApp+"|":"P|");
        if(focusApp!=null) return b.toString();
        if (a.tab==0){ if (a.wnPickCache!=null) for (Object[] o: a.wnPickCache) b.append(o[0]).append('|').append(o[1]).append('|').append(o[2]).append(','); }
        return b.toString();
    }
    // ---------- Cards ----------
    void addCard(View v, int i){
        int width=a.p(CARD_W), height=a.p(CARD_H), bottom=a.p(CARD_GAP), left=i==0?0:a.p(CARD_GAP);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, height); lp.bottomMargin=bottom; lp.leftMargin=left;
        if (v.getParent()==a.cardRow){ ViewGroup.LayoutParams old=v.getLayoutParams(); if (!(old instanceof LinearLayout.LayoutParams) || old.width!=width || old.height!=height || ((LinearLayout.LayoutParams)old).bottomMargin!=bottom || ((LinearLayout.LayoutParams)old).leftMargin!=left) v.setLayoutParams(lp); return; }
        if (v.getParent()!=null) ((ViewGroup)v.getParent()).removeView(v);
        if (!(v.getLayoutParams() instanceof LinearLayout.LayoutParams)){
            final View.OnFocusChangeListener base = v.getOnFocusChangeListener();
            v.setOnFocusChangeListener((x,f)->{ if (base!=null) base.onFocusChange(x,f); if (f) showCaption(x, snapCardRow(x)); else a.h.post(this::dropCaptionIfLeft); });
        }
        a.cardRow.addView(v, lp);
        if (v instanceof GlowFrame) ((GlowFrame)v).warm(a.p(CARD_W), a.p(CARD_H));
    }
    /** Anchored scroll: the focused card slides to the first slot; returns the target scrollX. */
    int snapCardRow(View v){
        if (a.cardScroll==null) return 0;
        int idx=a.cardRow.indexOfChild(v); if (idx<0) return a.cardScroll.getScrollX();
        int x=anchorX(idx, a.p(CARD_W)+a.p(CARD_GAP));
        if (x!=a.cardScroll.getScrollX()) a.cardScroll.smoothScrollTo(x,0); else updateCardAlphas();
        return x;
    }
    TextView capLabel(float size, int color, String font){
        TextView t=a.text("", size, color, font); t.setSingleLine(); t.setEllipsize(android.text.TextUtils.TruncateAt.END); t.setIncludeFontPadding(false); return t;
    }
    // ---------- Focus caption: app icon + title under the focused card; row and tabs lift to make room ----------
    void showCaption(View card, int scrollX){
        String[] m=capMeta.get(card); if (m==null || a.cardWrap==null) return;
        if (capLine==null){
            capLine=new LinearLayout(a); capLine.setOrientation(LinearLayout.HORIZONTAL); capLine.setGravity(Gravity.CENTER_VERTICAL); capLine.setAlpha(0f);
            capIcon=new ImageView(a); capIcon.setScaleType(ImageView.ScaleType.CENTER_CROP); capIcon.setClipToOutline(true);
            GradientDrawable bb=new GradientDrawable(); bb.setCornerRadius(a.p(BADGE_R)); bb.setColor(Color.BLACK); capIcon.setBackground(bb);
            capText=capLabel(CAP_TITLE, Color.WHITE, "sans-serif-medium");
            capSub=capLabel(CAP_SUB, Color.argb(170,255,255,255), "sans-serif");
            capText.setSingleLine(false); capText.setMaxLines(CAP_TITLE_LINES);
            capLine.addView(capIcon, new LinearLayout.LayoutParams(0, 0));
            LinearLayout col=new LinearLayout(a); col.setOrientation(LinearLayout.VERTICAL); col.setGravity(Gravity.CENTER_VERTICAL);
            col.addView(capText, new LinearLayout.LayoutParams(-1,-2));
            LinearLayout.LayoutParams sl=new LinearLayout.LayoutParams(-1,-2); sl.topMargin=a.p(CAP_LINE_GAP); col.addView(capSub, sl);
            LinearLayout.LayoutParams tl=new LinearLayout.LayoutParams(0,-1,1f); tl.leftMargin=a.p(CAP_TEXT_GAP); capLine.addView(col, tl);
            // Explicit width and height, set per focus in sizeCaption(): cardWrap is shorter than the caption, and a WRAP_CONTENT child would be squeezed.
            a.cardWrap.addView(capLine, a.lp(0, 0, Gravity.TOP|Gravity.START, 0, a.p(capTop()), 0, 0));
        }
        Drawable ic=null; try { if (m[0]!=null){ ic=a.pm.getApplicationBanner(m[0]); if (ic==null) ic=a.pm.getApplicationIcon(m[0]); } } catch (Exception e){}
        capIcon.setImageDrawable(ic); capIcon.setVisibility(ic==null?View.GONE:View.VISIBLE);
        capText.setText(m[1]!=null?m[1]:m[0]!=null?a.tv.appName(m[0]):"");
        capSub.setText(m[2]); capSub.setVisibility(m[2]==null?View.GONE:View.VISIBLE);
        float x=card.getLeft()-scrollX+a.p(ROW_PAD);
        sizeCaption(x);
        if (capLine.getAlpha()<0.05f) capLine.setTranslationX(x);
        capLine.animate().cancel();
        capLine.animate().alpha(1f).translationX(x).setDuration(FOCUS_MS).setInterpolator(a.focusInterpolator).start();
        liftRow(true);
    }
    void dropCaptionIfLeft(){
        View f=a.getCurrentFocus();
        if (f!=null && f.getParent()==a.cardRow) return;
        if (capLine!=null){ capLine.animate().cancel(); capLine.animate().alpha(0f).setDuration(FOCUS_MS).setInterpolator(a.focusInterpolator).start(); }
        if (a.drawerOpen) rowLifted=false; else liftRow(false); // drawer slide owns translationY
    }
    /** Moves the tab bar and card row up together (never the app grid). */
    void liftRow(boolean up){
        if (up==rowLifted && !up) return;
        rowLifted=up;
        float y=up?-liftPx():0;
        for (View v: new View[]{a.tabBar, a.cardWrap}) if (v!=null) v.animate().translationY(y).setDuration(FOCUS_MS).setInterpolator(a.focusInterpolator).start();
    }
    /** Sizes the caption to run from x to CAP_EDGE: the title gets the full width (wrapping to CAP_TITLE_LINES) and the badge matches the text block height. */
    void sizeCaption(float x){
        int w=Math.max(0, a.root.getWidth()-a.p(WRAP_X)-Math.round(x)-a.p(CAP_EDGE));
        int titleLines=1;
        for (int pass=0; pass<2; pass++){
            capBlockH=titleLines*lineH(capText)+(capSub.getVisibility()==View.VISIBLE?a.p(CAP_LINE_GAP)+lineH(capSub):0);
            int iconW=capIcon.getVisibility()==View.VISIBLE?Math.round(capBlockH*BADGE_ASPECT)+a.p(CAP_TEXT_GAP):0;
            int textW=Math.max(0, w-iconW);
            titleLines=capText.getPaint().measureText(capText.getText().toString())>textW?CAP_TITLE_LINES:1;
        }
        ViewGroup.LayoutParams il=capIcon.getLayoutParams(); il.width=Math.round(capBlockH*BADGE_ASPECT); il.height=capBlockH; capIcon.setLayoutParams(il);
        ViewGroup.LayoutParams ll=capLine.getLayoutParams(); ll.width=w; ll.height=capBlockH; capLine.setLayoutParams(ll);
        capLine.requestLayout();
    }
    /** Caption top inside cardWrap: CAP_GAP below the focused card's scaled bottom edge. */
    static float capTop(){ return ROW_PAD+CARD_H*(1+MainActivity.FOCUS_SCALE)/2+CAP_GAP; }
    /** Line height of a caption label without font padding (ascent to descent), so stacked lines touch and the badge spans exactly the text. */
    static int lineH(TextView t){ Paint.FontMetricsInt fm=t.getPaint().getFontMetricsInt(); return fm.descent-fm.ascent; }
    /** ROW_LIFT, or more if the measured caption would otherwise come within CAP_GRID_CLEAR of the app grid. */
    int liftPx(){
        int capBottom=a.p(WRAP_Y+capTop())+capBlockH, limit=a.p(a.APP_GRID_Y-CAP_GRID_CLEAR);
        return Math.max(a.p(ROW_LIFT), capBottom-limit);
    }
    void resetCardRow(){
        if (a.focus!=null){ a.focus.lastIdx[3]=0; a.focus.lastCardX=0; }
        if (a.cardScroll!=null) a.cardScroll.scrollTo(0,0);
        if (a.cardRow!=null && a.cardRow.getChildCount()>0 && a.cardRow.indexOfChild(a.getCurrentFocus())>=0) a.cardRow.getChildAt(0).requestFocus();
        updateCardAlphas();
    }
    void updateCardAlphas(){
        if (a.cardRow==null) return;
        int sx=a.cardScroll==null?0:a.cardScroll.getScrollX(), stride=a.p(CARD_W)+a.p(CARD_GAP);
        for (int i=0;i<a.cardRow.getChildCount();i++){
            View c=a.cardRow.getChildAt(i); float a=tileAlpha(i,sx,stride,VISIBLE_CARDS);
            if (c instanceof GlowFrame){
                GlowFrame g=(GlowFrame)c; g.fade=a; g.setAlpha(1f); g.inner.setAlpha(a); g.syncHalo(); g.invalidate();
                if (a>0.01f){
                    View iv=g.inner.getChildAt(0);
                    if (iv instanceof ImageView){ Object tg=iv.getTag();
                        if (tg instanceof String && (((String)tg).startsWith("pend:")||((String)tg).startsWith("pendf:"))){
                            boolean fit=((String)tg).startsWith("pendf:");
                            this.a.loadInto((ImageView)iv, ((String)tg).substring(fit?6:5), fit); } }
                }
            } else c.setAlpha(a);
        }
    }
    static float tileAlpha(int i, int sx, int stride, int nFit){
        if (stride<=0) return 1f;
        int b=sx/stride; float t=(sx-b*(float)stride)/stride;
        if (i<b) return 0f;
        if (i==b) return 1f-t;
        if (i<b+nFit) return 1f;
        if (i==b+nFit) return t;
        return 0f;
    }
    /** Focused card always at the first slot, including the last cards (trailing row padding makes room). */
    static int anchorX(int idx, int stride){ return Math.max(0, idx)*stride; }

    /** Rounded red-on-grey progress bar used by Play Next resume tiles and live channel tiles. */
    FrameLayout progressBar(float progress){
        int bh=a.p(BAR_H);
        FrameLayout bar = new FrameLayout(a); bar.setBackground(pill(Color.argb(90,255,255,255), bh));
        View fill = new View(a); fill.setBackground(pill(Color.rgb(229,9,20), bh));
        bar.addView(fill, new FrameLayout.LayoutParams(0, -1));
        setProgress(bar, progress); return bar;
    }
    void setProgress(FrameLayout bar, float progress){
        int bh=a.p(BAR_H); View fill=bar.getChildAt(0); ViewGroup.LayoutParams lp=fill.getLayoutParams();
        int w=Math.max(bh, Math.round(a.p(BAR_W)*Math.max(0f, Math.min(1f, progress)))); // never narrower than its height, so both ends stay round
        if (lp.width!=w){ lp.width=w; fill.setLayoutParams(lp); }
    }
    GradientDrawable pill(int color, int h){ GradientDrawable g=new GradientDrawable(); g.setColor(color); g.setCornerRadius(h/2f); return g; }
    /** Video card: art + optional progress bar. pkg and title feed the focus caption, not the tile. */
    View card(Drawable art, String artUri, boolean fitArt, String pkg, String title, String sub, float progress, final Runnable click){
        FrameLayout f = new FrameLayout(a); f.setClipToOutline(true);
        GradientDrawable bg = new GradientDrawable(); bg.setCornerRadius(a.p(a.TILE_R)); bg.setColor(Color.argb(96,190,185,220)); bg.setStroke(Math.max(1,a.p(.6f)), Color.argb(60,255,255,255)); f.setBackground(bg);
        f.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        ImageView iv = new ImageView(a); iv.setScaleType(ImageView.ScaleType.CENTER_CROP); if (art!=null) iv.setImageDrawable(art); if (fitArt){ iv.setScaleType(ImageView.ScaleType.FIT_CENTER); iv.setPadding(a.p(30),a.p(18),a.p(30),a.p(30)); } a.loadInto(iv, artUri, fitArt);
        f.addView(iv, new FrameLayout.LayoutParams(-1,-1));
        View shade = new View(a); shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{Color.TRANSPARENT, Color.argb(70,0,0,0), Color.argb(160,0,0,0), Color.argb(204,0,0,0)}));
        if (progress>=0) f.addView(shade, new FrameLayout.LayoutParams(-1, a.p(56), Gravity.BOTTOM));
        if (progress >= 0) f.addView(progressBar(progress), a.lp(a.p(BAR_W), a.p(BAR_H), Gravity.BOTTOM, a.p(BAR_X), 0, 0, a.p(BAR_Y)));
        View v=a.focusable(f, a.TILE_R, click);
        capMeta.put(v, new String[]{pkg, title, sub});
        return v;
    }

    void refreshCards(){
        if (a.cardRow==null) return;
        if(focusApp!=null){
            List<Object[]> programs=a.tv.guideItems(focusApp);
            if(programs.isEmpty()){ focusApp=null; if(a.tab!=0){ a.applyTabs(); refreshCards(); return; } }
            else {
                StringBuilder sb=new StringBuilder(cardSig());
                for(Object[] o:programs) sb.append(o[1]).append('|').append(TvData.uriOf(o[3])).append(',');
                String sig=sb.toString(); if(sig.equals(cardsBindSig)&&a.cardRow.getChildCount()>0)return;
                cardsBindSig=sig; a.cardRow.removeAllViews(); a.cardRow.setPadding(0,0,(VISIBLE_CARDS-1)*(a.p(CARD_W)+a.p(CARD_GAP)),0); if(a.cardScroll!=null)a.cardScroll.scrollTo(0,0);
                int i=0; for(Object[] o:programs){ final String pkg=(String)o[0]; final Intent in=new Intent((Intent)o[3]).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); View v=card(null,(String)o[2],false,pkg,(String)o[1],null,(Float)o[4],()->startSafe(in,pkg)); addCard(v,i++); }
                a.h.post(this::updateCardAlphas); return;
            }
        }
        if (a.tab==SegBar.LIVE_TAB && a.live!=null){ a.live.load(); a.h.post(this::updateCardAlphas); return; } // dev builds only
        if (a.tab==0 && !a.playNextOn()) a.applyTabs();
        String next=cardSig();
        if (next.equals(cardsBindSig) && a.cardRow.getChildCount()>0) return;
        cardsBindSig=next; a.cardRow.removeAllViews();
        a.cardRow.setPadding(0,0,(VISIBLE_CARDS-1)*(a.p(CARD_W)+a.p(CARD_GAP)),0);
        if (a.cardScroll!=null) a.cardScroll.scrollTo(0,0);
        if (a.tab==0) loadWatchNext();
        a.h.post(this::updateCardAlphas);
    }

    void startSafe(Intent in, String fallbackPkg){ try { if (in.resolveActivity(a.pm)!=null){ a.startActivity(in); return; } } catch (Exception e){} try { a.launchPkg(fallbackPkg); } catch (Exception e){} }

    int loadWatchNext(){
        List<Object[]> pick=a.wnPickCache;
        if (pick==null||pick.isEmpty()) return 0;
        int n=0;
        Map<String,Integer> subs=new TreeMap<>();
        for (Object[] o: pick){ final Intent fi=new Intent((Intent)o[3]).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); final String pk2=(String)o[0]; boolean isNew=(Boolean)o[TvData.PICK_IS_NEW];
            String sub=o.length>TvData.PICK_SUB && o[TvData.PICK_SUB]!=null ? (String)o[TvData.PICK_SUB] : isNew?SUB_NEW:SUB_RESUME; // v95: per-pick label (Resume watching / New / Recommended)
            View v = card(null,(String)o[2],false,pk2,(String)o[1], sub, isNew?-1f:(Float)o[4], ()->{try{a.startActivity(fi);}catch(Exception e){ a.launchPkg(pk2);} });
            addCard(v, n++); subs.merge(sub, 1, Integer::sum); }
        android.util.Log.i("ShieldHome","playnext shown="+n+" "+subs);
        return n;
    }
}
