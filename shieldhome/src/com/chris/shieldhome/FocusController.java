package com.chris.shieldhome;

import android.content.Intent;
import android.view.KeyEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

/** D-pad sections + one BACK path. ACTION_UP is not swallowed. */
class FocusController {
    final MainActivity a;
    final int[] lastIdx = new int[16];
    int lastCardX;
    int savedSec = -1, savedIdx = 0;
    /** App-grid tiles are restored by identity (tile tag = package, or "folder:<id>" for a folder tile), so a rebuilt or reordered grid still lands on the launched app. */
    String savedKey;
    boolean backLong, pendingRestore;
    /** Set on resume and on a Home press: the next restore lands on the home screen if the saved focus was in the app gallery. */
    boolean homeLanding;
    /** v91: held Left/Right in the app grid repeats at the system rate (~50 ms), which crosses a 6-app row in ~0.25 s and reads as a snap
     *  to the end. Repeats (not first presses) are paced to one move per GRID_REPEAT_MS so the focus visibly walks the row. */
    static final long GRID_REPEAT_MS = 80;
    long lastGridHz;

    FocusController(MainActivity a) { this.a = a; }

    void prepare() {
        pendingRestore = true; homeLanding = true;
        if (savedSec < 0) {
            savedSec = a.prefs().getInt("f_sec", -1);
            savedIdx = a.prefs().getInt("f_idx", 0);
            savedKey = a.prefs().getString("f_key", null);
            int ft = a.prefs().getInt("f_tab", 0);
            if (a.wnPickCache != null && a.wnPickCache.isEmpty()) ft = 1;
            if (ft != a.tab) a.tab = ft;
        }
    }

    /** After every bind: the first one after resume restores, and so does any rebuild that dropped the focused view. */
    void afterBind() {
        if (!pendingRestore && a.getCurrentFocus() != null) return;
        pendingRestore = false;
        restoreNow();
    }

    /** Remember focused section+index before any overlay/transition. */
    void remember() {
        try {
            View f = a.getCurrentFocus();
            if (f == null) return;
            for (View x = f; x != null; x = x.getParent() instanceof View ? (View) x.getParent() : null)
                if (x == a.appMenu) return;
            int sc = secOf(f);
            if (sc < 0) return;
            View root = secRoot(f, sc);
            int idx = sc == 0 ? topIdx(root) : secItems(sc).indexOf(root);
            if (idx < 0) return;
            savedSec = sc;
            savedIdx = idx;
            savedKey = sc >= 4 && root.getTag() instanceof String ? (String) root.getTag() : null;
            if (sc == 3 && a.cardScroll != null) lastCardX = a.cardScroll.getScrollX();
        } catch (Exception e) {}
    }

    /** The app menu, an open folder or the settings panel (v121: also across a file picker's resume) owns focus; restores wait until it closes. */
    boolean overlayOpen() { return a.appMenu != null || a.folders.overlay != null || a.launcher.open; }

    /** Posted requestFocus after layout. */
    void restore() {
        if (savedSec < 0 || overlayOpen()) return;
        if (savedView() == null) return;
        a.root.post(() -> { // resolve after layout so a rebuild in between can't leave us holding a detached view
            View t = savedView();
            if (t == null || overlayOpen()) return;
            t.setFocusable(true);
            if (savedSec == 3 && a.cardScroll != null) a.cardScroll.scrollTo(lastCardX, 0);
            t.requestFocus();
            android.util.Log.i("ShieldHome", "focus restored " + name(t));
        });
    }

    void save() {
        remember();
        if (savedSec < 0) return;
        try {
            a.prefs().edit().putInt("f_sec", savedSec).putInt("f_idx", savedIdx).putString("f_key", savedKey).putInt("f_tab", a.tab).apply();
            android.util.Log.i("ShieldHome", "focus saved sec=" + savedSec + " idx=" + savedIdx);
        } catch (Exception e) {}
    }

    boolean restoreNow() {
        if (overlayOpen() || a.editMode) return false;
        boolean landing = homeLanding; homeLanding = false;
        if (landing && a.drawerOpen) { savedSec = -1; savedKey = null; a.grid.setDrawer(false); focusHomeTab(); return true; } // Home pressed inside the gallery
        if (savedSec < 0) return false;
        resolveKey();
        if (savedSec >= 5 && landing) {
            // v138: the last focus was down in the app gallery. Launching, reinstalling or pressing Home always lands on the home
            // screen with the gallery closed, never back inside it.
            savedSec = -1; savedKey = null;
            if (a.drawerOpen) a.grid.setDrawer(false);
            focusHomeTab();
            return true;
        }
        restore();
        return savedView() != null;
    }
    /** Re-derive section/index from savedKey against the current grid. */
    void resolveKey() {
        if (savedKey == null || a.homeGrid == null) return;
        for (int i = 0; i < a.homeGrid.getChildCount(); i++)
            if (savedKey.equals(a.homeGrid.getChildAt(i).getTag())) { savedSec = 4 + i / 6; savedIdx = i % 6; return; }
    }

    boolean dispatch(KeyEvent e) {
        int k = e.getKeyCode();
        boolean v = k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN;
        boolean hz = k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT;
        if (!(v || hz) || a.homeGrid == null || overlayOpen() || a.editMode || a.dragIdx >= 0) // an open folder keeps the platform's d-pad search, confined to it by lockBehind
            return false;
        if (a.searchTyping && hz) return false;
        View f = a.getCurrentFocus();
        if (f == null) return e.getAction() == KeyEvent.ACTION_DOWN && restoreNow(); // focus lost to a rebuild: recover instead of a dead d-pad
        int sec = secOf(f);
        if (sec < 0) return false;
        if (e.getAction() != KeyEvent.ACTION_DOWN) return false; // ponytail: let ACTION_UP through
        if (sec == 1 && hz) { if (f == a.wallpaper.lock) a.wallpaper.step(k == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1); else a.hero.heroStep(k == KeyEvent.KEYCODE_DPAD_RIGHT); return true; }
        if (k == KeyEvent.KEYCODE_DPAD_DOWN && sec >= 4 && sec == nSecs() - 1)
            return true;
        View t;
        if (v) t = navTarget(f, sec, k == KeyEvent.KEYCODE_DPAD_UP);
        else {
            if (sec >= 4) {
                long now = android.os.SystemClock.uptimeMillis();
                if (e.getRepeatCount() > 0 && now - lastGridHz < GRID_REPEAT_MS) return true; // swallow: too soon after the last move
                lastGridHz = now;
            }
            List<View> it = secItems(sec);
            int ix = it.indexOf(secRoot(f, sec));
            int ni = ix + (k == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
            t = (ix >= 0 && ni >= 0 && ni < it.size()) ? it.get(ni) : f;
            if (t != f && ni >= 0 && sec >= 0 && sec < lastIdx.length) lastIdx[sec] = ni;
        }
        if (t != null && t != f) {
            if (t == a.heroBtn) { t.setVisibility(View.VISIBLE); t.setFocusable(true); }
            t.requestFocus();
            if (t.getParent() == a.homeGrid){
                int i = a.homeGrid.indexOfChild(t);
                if (a.drawerOpen && i < 6) a.grid.setDrawer(false);
                else a.grid.slideHome();
            }
            android.util.Log.i("ShieldHome", "nav " + name(f) + " -> " + name(t));
        }
        return true;
    }

    /** Overlays close themselves. Returns true if consumed (not the home short/long path). */
    boolean closeOverlay() {
        if (a.appMenu != null) { a.grid.closeMenu(); return true; }
        if (a.folders.overlay != null) { a.folders.close(); return true; }
        if (a.searchTyping) { a.closeSearchField(); if (a.searchV!=null) a.searchV.requestFocus(); return true; }
        if (a.dimSlide) { a.closeDimSlide(); return true; }
        if (a.editMode || a.dragIdx >= 0) { a.grid.exitEdit(); return true; }
        if (a.drawerOpen) { a.grid.setDrawer(false); focusHomeTab(); return true; }
        return false;
    }

    boolean keyDown(int k, KeyEvent e) {
        if (k != KeyEvent.KEYCODE_BACK) return false;
        if (closeOverlay()) return true;
        if (e.getRepeatCount() == 0) { e.startTracking(); backLong = false; }
        return true;
    }

    boolean keyLong(int k, KeyEvent e) {
        if (k != KeyEvent.KEYCODE_BACK || closeOverlay()) return k == KeyEvent.KEYCODE_BACK;
        backLong = true;
        android.util.Log.i("ShieldHome", "back long -> settings");
        a.openAndroidSettings();
        return true;
    }

    boolean keyUp(int k, KeyEvent e) {
        if (k != KeyEvent.KEYCODE_BACK) return false;
        if (e.isTracking()) {
            if (!backLong && !e.isCanceled() && !closeOverlay()) back();
            backLong = false;
            return true;
        }
        if (backLong) { backLong = false; return true; }
        return false;
    }

    void back() {
        if (closeOverlay()) return;
        View f = a.getCurrentFocus();
        if (f != null && a.cardRow != null && f.getParent() == a.cardRow) {
            int i = a.cardRow.indexOfChild(f);
            if (i > 0 || (a.cardScroll != null && a.cardScroll.getScrollX() > 0)) {
                a.resetCardRow();
                android.util.Log.i("ShieldHome", "back -> card0");
                return;
            }
        }
        focusHomeTab();
    }

    void focusHomeTab() {
        if (a.tabBar != null && a.tabBar.getVisibility() == View.VISIBLE) {
            if (a.tabBar.play.getVisibility() == View.VISIBLE) { a.tabBar.play.requestFocus(); return; }
            for (View pill : a.tabBar.pills) if (pill.getVisibility() == View.VISIBLE) { pill.requestFocus(); return; }
        }
        focusHomeApp();
    }

    void focusHomeApp() {
        if (a.homeGrid == null) return;
        if (a.drawerOpen) a.grid.setDrawer(false);
        lastIdx[4] = 0;
        for (int i = 0; i < a.homeGrid.getChildCount(); i++) {
            View c = a.homeGrid.getChildAt(i);
            if (c != null && c.isFocusable() && c.getVisibility() == View.VISIBLE) {
                c.requestFocus();
                android.util.Log.i("ShieldHome", "back -> " + name(c));
                return;
            }
        }
    }

    List<View> secItems(int sec) {
        List<View> o = new ArrayList<>();
        if (sec == 0) {
            if (a.gear != null) o.add(a.gear);
            if (a.topSettings != null) o.add(a.topSettings);
            if (a.searchOpen){ if (a.speakV!=null) o.add(a.speakV); if (a.typeV!=null) o.add(a.typeV); }
            else if (a.searchTyping && a.searchField!=null) o.add(a.searchField);
            else if (a.searchV != null && a.searchV.getVisibility() == View.VISIBLE) o.add(a.searchV);
        } else if (sec == 1) { if (a.heroShown() && a.heroBtn != null) o.add(a.heroBtn); else if (a.wallpaper.lockShown()) o.add(a.wallpaper.lock); }
        else if (sec == 2) { if (a.tabBar.getVisibility()==View.VISIBLE) for (int i = 0; i < a.tabBar.getChildCount(); i++) addVisibleFocusable(o, a.tabBar.getChildAt(i)); }
        else if (sec == 3) {
            for (int i = 0; i < a.cardRow.getChildCount(); i++) {
                View c = a.cardRow.getChildAt(i);
                addVisibleFocusable(o, c);
            }
        } else {
            int r = sec - 4;
            for (int i = r * 6; i < Math.min(r * 6 + 6, a.homeGrid.getChildCount()); i++) {
                View c = a.homeGrid.getChildAt(i);
                addVisibleFocusable(o, c);
            }
        }
        return o;
    }

    void addVisibleFocusable(List<View> out, View v) {
        if (v.isFocusable() && v.getVisibility() == View.VISIBLE) out.add(v);
    }

    int nSecs() { return 4 + (a.homeGrid.getChildCount() + 5) / 6; }

    View secRoot(View f, int sec) {
        List<View> it = secItems(sec);
        View x = f;
        while (x != null) {
            if (it.contains(x)) return x;
            x = x.getParent() instanceof View ? (View) x.getParent() : null;
        }
        return f;
    }

    int secOf(View f) {
        if (a.homeGrid == null || a.cardRow == null) return -1;
        for (View x = f; x != null; x = x.getParent() instanceof View ? (View) x.getParent() : null) {
            if (x == a.gear || x == a.topSettings || x == a.searchV || x == a.speakV || x == a.typeV || x == a.searchField) return 0;
            if (x == a.heroG || x == a.wallpaper.lock) return 1;
            if (x.getParent() == a.tabBar) return 2;
            if (x.getParent() == a.cardRow) return 3;
            if (x.getParent() == a.homeGrid) return 4 + a.homeGrid.indexOfChild(x) / 6;
        }
        return -1;
    }

    int topIdx(View v) {
        return secItems(0).indexOf(v);
    }
    View savedView() {
        resolveKey();
        if (savedSec == 0) {
            List<View> top=secItems(0);
            return top.isEmpty()?null:top.get(Math.min(savedIdx,top.size()-1));
        }
        List<View> it = secItems(savedSec);
        int s2 = savedSec;
        while (it.isEmpty() && s2 < nSecs() - 1) it = secItems(++s2);
        if (it.isEmpty()) return null;
        return it.get(Math.min(savedIdx, it.size() - 1));
    }
    View tabV() { return a.tabBar.hi(); }
    View topTarget() { return a.searchOpen && a.speakV!=null ? a.speakV : (a.searchV!=null && a.searchV.getVisibility()==View.VISIBLE ? a.searchV : a.gear); }

    View navTarget(View f, int sec, boolean up) {
        View fr = secRoot(f, sec);
        List<View> cur = secItems(sec);
        int ix = Math.max(0, cur.indexOf(fr));
        if (sec >= 0 && sec < lastIdx.length) lastIdx[sec] = ix;
        if (sec == 3 && a.cardScroll != null) lastCardX = a.cardScroll.getScrollX();
        boolean multi = sec >= 3;
        for (int s2 = sec + (up ? -1 : 1); s2 >= 0 && s2 < nSecs(); s2 += up ? -1 : 1) {
            List<View> it = secItems(s2);
            if (it.isEmpty()) continue;
            if (s2 == 0) return (a.searchOpen || a.searchTyping) ? topTarget() : a.gear; // Up into the top bar lands on the dim pill first (search keeps focus while it is open)
            if (s2 == 2) return tabV();
            int ti = s2 == 3 ? lastIdx[3] : (s2 == 4 && sec == 3) ? 0 : (multi ? ix : (s2 < lastIdx.length ? lastIdx[s2] : 0));
            View dest = it.get(Math.max(0, Math.min(ti, it.size() - 1)));
            if (s2 == 3 && a.cardScroll != null) a.cardScroll.scrollTo(lastCardX, 0);
            if (s2 >= 5) a.grid.setDrawer(true);
            return dest;
        }
        return f;
    }

    String name(View v) {
        if (v == a.gear) return "gear";
        if (v == a.searchV || v == a.searchField) return "search";
        if (v == a.topSettings) return "settings";
        if (v == a.speakV) return "speak";
        if (v == a.typeV) return "type";
        if (v == a.heroG || v == a.heroBtn) return "hero";
        if (v == a.tabPlay) return "tabPlay";
        if (v.getParent() == a.tabBar) return "tab" + a.tabBar.indexOfChild(v);
        if (v.getParent() == a.cardRow) return "card" + a.cardRow.indexOfChild(v);
        if (v.getParent() == a.homeGrid) return "app" + a.homeGrid.indexOfChild(v);
        return v.getClass().getSimpleName();
    }
}
