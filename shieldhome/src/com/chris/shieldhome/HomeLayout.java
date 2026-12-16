package com.chris.shieldhome;

import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

class HomeLayout {
    final MainActivity a;
    /** Status pill (weather · time), per Clock size (Normal, Large): height and text size; Normal matches the 28u top-bar pills. Side padding equals the text size.
     *  STATUS_MIN_W holds the time before the first label measure; the pill is anchored at the top right by STATUS_TOP / STATUS_RIGHT. */
    static final float[] STATUS_H={28,34}, STATUS_TEXT={PillView.LABEL_SIZE,15};
    static final float STATUS_MIN_W=88, STATUS_TOP=17, STATUS_RIGHT=46;
    /** v118: hourly forecast row under the status pill: gap below the pill, text size per Clock size, quiet colour; right-aligned with the pill text. */
    static final float HOURLY_GAP=5, HOURLY_ROW_GAP=4;
    static final float[] HOURLY_TEXT={9.5f,11};
    /** v128: gap between the hour, icon and temperature cells; cell widths are measured (sizeHourlyCells). */
    static final float HOURLY_CELL_GAP=7;
    static final String[] HOURLY_HOURS={"12 AM","12 PM","23:00"}, HOURLY_TEMPS={"-10\u00B0F","100\u00B0F","-40\u00B0C","40\u00B0C"};
    static final int HOURLY_COLOR=Color.argb(190,232,232,240);
    /** v117: theme tint layered over the plain background (R.drawable.bg), behind all content; transparent for Signature. */
    final ColorDrawable bgTint=new ColorDrawable(Color.TRANSPARENT);
    GradientDrawable fieldBg;
    HomeLayout(MainActivity a) { this.a = a; }
    void applyTheme(){ bgTint.setColor(a.theme.bgTint()); fieldBg.setColor(a.theme.surfaceFocus()); }
    /** v118: Clock size and Status style, applied live; the pill width follows its label in setPill (showTime runs after this). */
    void applyStatus(){
        int s=a.launcher.clockSize();
        a.statusPill.plain=a.launcher.statusPlain(); a.statusPill.labelSize=STATUS_TEXT[s];
        ViewGroup.LayoutParams lp=a.statusPill.getLayoutParams(); lp.height=a.p(STATUS_H[s]); a.statusPill.setLayoutParams(lp); a.statusPill.invalidate();
        for (int i=0;i<a.hourlyRows.length;i++) for (int j=0;j<a.hourlyRows[i].length;j++) a.ts(a.hourlyRows[i][j], HOURLY_TEXT[s]);
        sizeHourlyCells();
        LinearLayout.LayoutParams hl=(LinearLayout.LayoutParams)a.hourlyList.getLayoutParams(); hl.rightMargin=a.p(STATUS_TEXT[s]); a.hourlyList.setLayoutParams(hl);
    }
    /** v128: hour, icon and temperature cells sized to their widest content at the current text size, so the columns stay aligned but close together. */
    void sizeHourlyCells(){
        android.graphics.Paint pt=a.hourlyRows[0][0].getPaint();
        float hour=0, temp=0, icon=0;
        for (String h: HOURLY_HOURS) hour=Math.max(hour, pt.measureText(h));
        for (String t: HOURLY_TEMPS) temp=Math.max(temp, pt.measureText(t));
        for (int code=0; code<=99; code++) for (boolean day: new boolean[]{true,false}) icon=Math.max(icon, pt.measureText(MainActivity.wxIcon(code, day)));
        int gap=a.p(HOURLY_CELL_GAP);
        for (TextView[] row: a.hourlyRows) for (int j=0;j<3;j++){
            LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)row[j].getLayoutParams();
            lp.width=Math.round(j==0?hour:j==1?icon:temp)+(j==1?0:a.p(1)); lp.leftMargin=j==0?0:gap; row[j].setLayoutParams(lp);
        }
    }
    void place(View v, float x, float y, float w, float hh){ FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w<0?-2:a.p(w), hh<0?-2:a.p(hh)); lp.leftMargin=a.p(x); lp.topMargin=a.p(y); a.root.addView(v, lp); }
    void build() {
        a.root = new FrameLayout(a);
        a.root.setBackground(new LayerDrawable(new Drawable[]{a.getDrawable(R.drawable.bg), bgTint}));
        a.root.setClipChildren(false);

        // v83: weather + time share one pill ("icon temp · time"), width wraps the label via setPill
        // v118: a right-aligned column holds the pill and the hourly row under it; a.clk (fades and slides with the top bar) is the column
        a.statusPill = new PillView(a, a, "", 4, false); a.statusPill.setFocusable(false); a.statusPill.setClickable(false);
        a.hourlyRows = new TextView[MainActivity.HOURLY_SHOWN][3];
        LinearLayout hourly = new LinearLayout(a); hourly.setOrientation(LinearLayout.VERTICAL); hourly.setGravity(Gravity.END); hourly.setVisibility(View.GONE);
        for (int i=0;i<a.hourlyRows.length;i++) {
            LinearLayout row=new LinearLayout(a); row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);
            int[] gravities={Gravity.END|Gravity.CENTER_VERTICAL,Gravity.CENTER,Gravity.END|Gravity.CENTER_VERTICAL};
            for(int j=0;j<3;j++) {
                TextView cell=a.text("", HOURLY_TEXT[0], HOURLY_COLOR, "sans-serif"); cell.setGravity(gravities[j]);
                cell.setShadowLayer(a.p(PillView.TEXT_SHADOW_R),0,a.p(PillView.TEXT_SHADOW_DY),PillView.TEXT_SHADOW);
                a.hourlyRows[i][j]=cell; row.addView(cell,new LinearLayout.LayoutParams(-2,-2));
            }
            LinearLayout.LayoutParams rowLp=new LinearLayout.LayoutParams(-2,-2); if(i>0) rowLp.topMargin=a.p(HOURLY_ROW_GAP); hourly.addView(row,rowLp);
        }
        LinearLayout status = new LinearLayout(a); status.setOrientation(LinearLayout.VERTICAL); status.setGravity(Gravity.END); status.setClipChildren(false);
        status.addView(a.statusPill, new LinearLayout.LayoutParams(a.p(STATUS_MIN_W), a.p(STATUS_H[0])));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-2, -2); hl.topMargin = a.p(HOURLY_GAP); hl.rightMargin=a.p(STATUS_TEXT[0]); status.addView(hourly, hl); a.hourlyList=hourly;
        a.clk = status;
        a.root.addView(a.clk, a.lp(-2, -2, Gravity.TOP|Gravity.END, 0, a.p(STATUS_TOP), a.p(STATUS_RIGHT), 0));
        applyStatus();

        // Quick settings a.gear + inline options
        a.gear = new PillView(a, a, "", 5, false); a.gear.setId(View.generateViewId());
        a.gear.setOnClickListener(v->a.openDimSlide());
        a.gear.setOnFocusChangeListener((v,f)->{ if (!f && a.dimSlide) a.closeDimSlide(); });
        place(a.gear, 35, 17, 28, 28);
        a.topSettings = new PillView(a, a, "", 8, false); a.topSettings.setOnClickListener(v->{ if(a.dimSlide)a.closeDimSlide(); a.settingsReturnView=a.topSettings; a.launcher.show(); });
        place(a.topSettings, 71, 17, 28, 28);
        PillView search = a.searchV = new PillView(a, a, "Search", 3, false);
        search.setOnFocusChangeListener((v,f)->{ if (f && !a.dimSlide) a.expandSearch(); });
        place(search, 107, 17, -2, 28); // width wraps the Assistant icon + label (PillView.onMeasure)
        a.searchSplit = new LinearLayout(a); a.searchSplit.setOrientation(LinearLayout.HORIZONTAL); a.searchSplit.setGravity(Gravity.CENTER_VERTICAL);
        a.searchSplit.setVisibility(View.GONE);
        a.speakV = new PillView(a, a, "", 6, false); a.typeV = new PillView(a, a, "", 7, false);
        a.speakV.setId(View.generateViewId()); a.typeV.setId(View.generateViewId());
        a.speakV.setNextFocusRightId(a.typeV.getId()); a.typeV.setNextFocusLeftId(a.speakV.getId());
        a.speakV.setNextFocusDownId(View.NO_ID); a.typeV.setNextFocusDownId(View.NO_ID);
        a.speakV.setNextFocusUpId(View.NO_ID); a.typeV.setNextFocusUpId(View.NO_ID);
        a.speakV.setOnClickListener(v->a.openAssistant()); a.typeV.setOnClickListener(v->a.openSearchField());
        a.speakV.setOnFocusChangeListener((v,f)->{ if (!f) a.h.post(a::maybeCollapseSearch); });
        a.typeV.setOnFocusChangeListener((v,f)->{ if (!f) a.h.post(a::maybeCollapseSearch); });
        a.searchSplit.addView(a.speakV, new LinearLayout.LayoutParams(a.p(49), a.p(28)));
        a.searchSplit.addView(new View(a), new LinearLayout.LayoutParams(a.p(6), a.p(28)));
        a.searchSplit.addView(a.typeV, new LinearLayout.LayoutParams(a.p(49), a.p(28)));
        place(a.searchSplit, 107, 17, -2, 28);
        a.searchField = new EditText(a);
        a.searchField.setSingleLine(true);
        a.searchField.setHint("Search");
        a.searchField.setTextColor(Color.rgb(232,232,240));
        a.searchField.setHintTextColor(Color.argb(140,232,232,240));
        a.searchField.setHighlightColor(Color.argb(80,64,156,255));
        a.ts(a.searchField, 12);
        a.searchField.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        a.searchField.setIncludeFontPadding(false);
        a.searchField.setGravity(Gravity.CENTER_VERTICAL);
        a.searchField.setPadding(a.p(14), 0, a.p(14), 0);
        a.searchField.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        a.searchField.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        a.searchField.setMinHeight(0); a.searchField.setMinimumHeight(0);
        a.searchField.setFocusableInTouchMode(true);
        fieldBg=new GradientDrawable();
        fieldBg.setCornerRadius(a.p(14));
        fieldBg.setStroke(1, Color.argb(40,255,255,255));
        applyTheme();
        a.searchField.setBackground(fieldBg);
        a.searchField.setVisibility(View.GONE);
        a.searchField.setOnEditorActionListener((v,id,ev)->{
            if (id!=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH && id!=android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
            String q=v.getText().toString().trim();
            if (!q.isEmpty()) a.launchSearch(q);
            return true;
        });
        a.searchField.setOnFocusChangeListener((v,f)->{ if (!f) a.closeSearchField(); });
        place(a.searchField, 107, 17, 200, 28);
        a.dimBar = new PillView(a, a, "", 5, false);
        a.dimBar.setFocusable(false); a.dimBar.setClickable(false); a.dimBar.setVisibility(View.GONE);
        a.dimBar.setPivotX(a.p(100)); a.dimBar.setPivotY(a.p(14));
        place(a.dimBar, 107, 17, 200, 28);

        FrameLayout hero = new FrameLayout(a); hero.setClipChildren(false);
        FrameLayout artHost = new FrameLayout(a); artHost.setClipChildren(true);
        ImageView art = new ImageView(a); art.setImageResource(R.drawable.hero); art.setScaleType(ImageView.ScaleType.FIT_XY);
        a.heroArt2 = new ImageView(a); a.heroArt2.setScaleType(ImageView.ScaleType.FIT_XY); a.heroArt2.setAlpha(0f);
        artHost.addView(art, new FrameLayout.LayoutParams(-1,-1));
        artHost.addView(a.heroArt2, new FrameLayout.LayoutParams(-1,-1));
        hero.addView(artHost, a.lp(-1, a.p(400), Gravity.TOP, 0,0,0,0));
        LinearLayout meta = new LinearLayout(a); meta.setOrientation(LinearLayout.VERTICAL);
        a.heroArt = art;
        a.heroBadge = new ImageView(a); a.heroBadge.setScaleType(ImageView.ScaleType.FIT_START); a.heroBadge.setAlpha(0.7f);
        a.heroLabel = a.text("", 11, Color.rgb(190,188,205), "sans-serif-medium");
        a.heroTitle = a.text("Your Library", 23, Color.rgb(220,220,230), "sans-serif-medium");
        a.heroTitle.setSingleLine(false); a.heroTitle.setMaxLines(2); a.heroTitle.setEllipsize(android.text.TextUtils.TruncateAt.END); a.heroTitle.setHorizontallyScrolling(false);
        a.heroTitle.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE); a.heroTitle.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE);
        a.heroSub = a.text("Movies and shows from your Plex Media Server", 14, Color.rgb(190,188,205), "sans-serif");
        a.heroSub.setLineSpacing(a.p(3),1f); a.heroSub.setSingleLine(false); a.heroSub.setMaxLines(3); a.heroSub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        a.heroSub.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE); a.heroSub.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE);
        a.heroLabel.setSingleLine(false); a.heroLabel.setMaxLines(2); a.heroLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        a.heroLabel.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE); a.heroLabel.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE);
        a.heroLabel.setVisibility(View.GONE);
        a.heroFocus = new View(a); a.heroFocus.setBackgroundColor(Color.WHITE); a.heroFocus.setAlpha(1f);
        meta.addView(a.heroBadge, new LinearLayout.LayoutParams(a.p(80), a.p(22)));
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(-2,-2); ml.topMargin=a.p(6); meta.addView(a.heroLabel, ml);
        LinearLayout.LayoutParams mt = new LinearLayout.LayoutParams(-1,-2); mt.topMargin=a.p(10); meta.addView(a.heroTitle, mt);
        LinearLayout.LayoutParams mf = new LinearLayout.LayoutParams(a.p(40), Math.max(2,a.p(1.4f))); mf.topMargin=a.p(6); meta.addView(a.heroFocus, mf);
        LinearLayout.LayoutParams ms = new LinearLayout.LayoutParams(-1,-2); ms.topMargin=a.p(8); meta.addView(a.heroSub, ms);
        a.heroMeta = meta;
        hero.addView(meta, a.lp(a.p(360),-2,Gravity.TOP|Gravity.START,a.p(35),a.p(72),0,0));
        a.heroBtn = new PillView(a, a, "Play Now", 4, true);
        a.heroBtn.setAlpha(0f); a.heroBtn.setTranslationY(a.p(8));
        a.heroBtn.setOnClickListener(v->a.hero.heroAction());
        hero.addView(a.heroBtn, a.lp(a.p(138), a.p(34), Gravity.TOP|Gravity.START, a.p(35), a.p(237), 0, 0));
        a.heroDots = new HeroDots(a);
        hero.addView(a.heroDots, a.lp(-2, a.p(HeroDots.PILL_H), Gravity.TOP|Gravity.START, 0, a.p(HeroDots.PILL_CENTER_Y-HeroDots.PILL_H/2), 0, 0));
        View.OnLayoutChangeListener dotsLay=(v,a,b,c,d,e,f,g,h2)->HomeLayout.this.a.placeDots();
        hero.addOnLayoutChangeListener(dotsLay);
        a.heroDots.addOnLayoutChangeListener(dotsLay);
        art.post(()->{ int w=art.getWidth(), h=art.getHeight(); if (w>0){ Drawable d=art.getDrawable(); if (d!=null){ int iw=Math.max(1,d.getIntrinsicWidth()), ih=Math.max(1,d.getIntrinsicHeight()); Bitmap src=Bitmap.createBitmap(iw,ih,Bitmap.Config.ARGB_8888); Canvas cv=new Canvas(src); d.setBounds(0,0,iw,ih); d.draw(cv); art.setImageBitmap(a.hero.maskHero("hero", src, w, h)); } } });
        a.heroG = hero; hero.setFocusable(false); hero.setClickable(false);
        a.heroBtn.setOnFocusChangeListener((x,f)-> a.hero.showHeroAction(f));
        a.root.addView(hero, 0, a.lp(-1, a.p(400), Gravity.TOP, 0,0,0,0));

        a.tabBar = new SegBar(a); a.tabPlay=a.tabBar.play; a.tabLive=a.tabBar.pills[0];
        place(a.tabBar, 35, 298, -2, 31);

        // Cards row: 5-tile viewport; clip off so scale+glow can draw; 6th hidden by alpha
        a.cardWrap = new FrameLayout(a);
        a.cardWrap.setClipChildren(false); a.cardWrap.setClipToPadding(false);
        a.cardScroll = new HorizontalScrollView(a){
            @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect r){ return 0; }
        };
        a.cardScroll.setHorizontalScrollBarEnabled(false);
        a.cardScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        a.cardScroll.setClipChildren(false); a.cardScroll.setClipToPadding(false);
        a.cardScroll.setPadding(a.p(20),a.p(20),a.p(20),a.p(20));
        a.cardRow = new LinearLayout(a); a.cardRow.setClipChildren(false); a.cardRow.setClipToPadding(false);
        a.cardScroll.addView(a.cardRow, new ViewGroup.LayoutParams(-2,-1));
        a.cardWrap.addView(a.cardScroll, new FrameLayout.LayoutParams(-1,-1));
        place(a.cardWrap, CardsController.WRAP_X, CardsController.WRAP_Y, CardsController.WRAP_W, CardsController.WRAP_H);
        a.cardScroll.getViewTreeObserver().addOnScrollChangedListener(a::updateCardAlphas);

        a.homeGrid = new GridLayout(a); a.homeGrid.setColumnCount(6); a.homeGrid.setClipChildren(false); a.homeGrid.setClipToPadding(false);
        place(a.homeGrid, 35, MainActivity.APP_GRID_Y, 954, MainActivity.APP_H+MainActivity.APP_ROW_GAP);
        a.grid.ensureDim();
        a.grid.buildHomeGrid();

        a.setContentView(a.root);
        a.h.post(()->{ if (a.tabBar.getVisibility()==View.VISIBLE) a.tabBar.hi().requestFocus(); else a.focus.focusHomeApp(); });
    
    }
}
