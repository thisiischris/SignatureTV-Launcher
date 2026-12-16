package com.chris.shieldhome;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.function.Function;

/** v120: optional 4-digit PIN for the Hidden apps list. Only a salted SHA-256 (hex) is stored, never the PIN.
 *  v122: entry is a centred settings-style panel with four dots and an on-screen 0-9 keypad (plus Del and OK) moved with the d-pad;
 *  the remote's number keys type too, Back cancels. A right PIN unlocks until the settings panel closes. There is no recovery: clearing app data removes it. */
class PinLock {
    static final String PREF_HASH="pin_hash", PREF_SALT="pin_salt", PREF_LOCK_HIDDEN="pin_lock_hidden";
    static final int DIGITS=4, SALT_BYTES=16, COLS=3;
    static final String ENTER="Enter PIN", CURRENT="Current PIN", NEW="New PIN", CONFIRM="Confirm New PIN", WRONG="Wrong PIN", MISMATCH="PINs don't match";
    /** Keypad labels, row by row; Del removes the last digit, OK submits (the 4th digit also submits). */
    static final String DEL="Del", OK="OK";
    static final String[] KEYS={"1","2","3","4","5","6","7","8","9",DEL,"0",OK};
    static final int FIRST_DIGIT_KEY=4; // '5', the middle of the keypad, has focus when the entry opens
    /** Entry panel (units): width, dots row, dot radius and gap, keypad keys, key text, message line; a wrong PIN shakes the dots by SHAKE. */
    static final float PANEL_W=200f, DOTS_H=34f, DOT_R=5f, DOT_GAP=18f, DOT_STROKE=1.2f;
    static final float KEY_W=52f, KEY_H=32f, KEY_GAP=6f, KEY_TEXT=14f, KEY_SMALL=11f, MSG=9f, MSG_H=20f, SHAKE=6f;
    static final int KEY_FILL=Color.argb(20,255,255,255), DOT_EMPTY=Color.argb(110,255,255,255);
    static final long FADE_MS=160, SHAKE_MS=320;
    final MainActivity a;
    /** Set by a right PIN; LauncherSettings.close() clears it. */
    boolean unlocked;
    /** Open entry overlay and its parts; check gets the entered PIN and returns an error to show, or null when accepted. */
    FrameLayout overlay; TextView title, msg; Dots dots; Key[] keys; View returnFocus; final StringBuilder entered=new StringBuilder();
    Function<String,String> check;
    PinLock(MainActivity a){ this.a=a; }

    boolean isSet(){ return !a.prefs().getString(PREF_HASH, "").isEmpty(); }
    boolean showing(){ return overlay!=null; }
    static String hex(byte[] b){ StringBuilder s=new StringBuilder(); for (byte x: b) s.append(Character.forDigit((x>>4)&15, 16)).append(Character.forDigit(x&15, 16)); return s.toString(); }
    static String hash(String pin, String salt){
        try { return hex(MessageDigest.getInstance("SHA-256").digest((salt+pin).getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e){ throw new IllegalStateException(e); }
    }
    boolean matches(String pin){ return hash(pin, a.prefs().getString(PREF_SALT, "")).equals(a.prefs().getString(PREF_HASH, "")); }

    /** Runs then at once, or after the right PIN when "Lock hidden apps" is on, a PIN is set and nothing was unlocked since the settings panel opened. */
    void gate(Runnable then){ if (!a.unlock.on() || !isSet() || unlocked || !a.prefs().getBoolean(PREF_LOCK_HIDDEN, false)) then.run(); else verify(ENTER, then); }
    void verify(String prompt, Runnable then){ ask(prompt, p->{ if (!matches(p)) return WRONG; unlocked=true; then.run(); return null; }); }
    /** Set PIN: the new PIN twice, then saved; done runs after. */
    void choose(Runnable done){ ask(NEW, p1->{ ask(CONFIRM, p2->{ if (!p2.equals(p1)) return MISMATCH; save(p2); done.run(); return null; }); return null; }); }
    void change(Runnable done){ verify(CURRENT, ()->choose(done)); }
    /** Remove PIN: after the current PIN, the PIN and the hidden apps lock are cleared. */
    void remove(Runnable done){ verify(CURRENT, ()->{ a.prefs().edit().remove(PREF_HASH).remove(PREF_SALT).remove(PREF_LOCK_HIDDEN).apply(); done.run(); }); }
    void save(String pin){
        byte[] s=new byte[SALT_BYTES]; new SecureRandom().nextBytes(s); String salt=hex(s);
        a.prefs().edit().putString(PREF_SALT, salt).putString(PREF_HASH, hash(pin, salt)).apply();
        unlocked=true;
    }

    /** Shows the entry with prompt (an open entry is reused, so a follow-up step replaces the current one in place). */
    void ask(String prompt, Function<String,String> then){
        check=then;
        if (overlay==null) build();
        title.setText(prompt); msg.setText(""); clear();
    }
    void build(){
        returnFocus=a.getCurrentFocus();
        overlay=new FrameLayout(a); overlay.setBackgroundColor(AppGridController.DIM);
        LinearLayout p=a.launcher.panel("");
        title=(TextView)p.getChildAt(0); // panel()'s centred title
        dots=new Dots(); p.addView(dots, new LinearLayout.LayoutParams(-1, a.p(DOTS_H)));
        keys=new Key[KEYS.length];
        for (int r=0; r<KEYS.length/COLS; r++){
            LinearLayout row=new LinearLayout(a); row.setGravity(Gravity.CENTER);
            for (int c=0; c<COLS; c++){
                int i=r*COLS+c; keys[i]=new Key(KEYS[i]);
                LinearLayout.LayoutParams kp=new LinearLayout.LayoutParams(a.p(KEY_W), a.p(KEY_H));
                if (c>0) kp.leftMargin=a.p(KEY_GAP);
                row.addView(keys[i], kp);
            }
            LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1, -2); if (r>0) rp.topMargin=a.p(KEY_GAP);
            p.addView(row, rp);
        }
        msg=a.text("", MSG, LauncherSettings.SUMMARY_COLOR, "sans-serif"); msg.setGravity(Gravity.CENTER);
        p.addView(msg, new LinearLayout.LayoutParams(-1, a.p(MSG_H)));
        overlay.addView(p, new FrameLayout.LayoutParams(a.p(PANEL_W), -2, Gravity.CENTER));
        a.root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        keys[FIRST_DIGIT_KEY].requestFocus();
        overlay.setAlpha(0f); overlay.animate().alpha(1f).setDuration(FADE_MS).setInterpolator(a.dragIp).start();
        a.grid.lockBehind();
    }
    /** Closes the entry; if focus is still on the keypad, it goes back to where it was. */
    void close(){
        if (overlay==null) return;
        final FrameLayout o=overlay; View back=returnFocus; boolean keypadFocus=inside(o, a.getCurrentFocus());
        overlay=null; title=null; msg=null; dots=null; keys=null; check=null; returnFocus=null;
        o.animate().cancel(); o.animate().alpha(0f).setDuration(FADE_MS).setInterpolator(a.dragIp).withEndAction(()->a.root.removeView(o)).start();
        a.grid.lockBehind();
        if (keypadFocus && back!=null && back.isShown()) back.requestFocus();
    }
    static boolean inside(ViewGroup g, View v){ for (; v!=null; v=v.getParent() instanceof View?(View)v.getParent():null) if (v==g) return true; return false; }
    void clear(){ entered.setLength(0); dots.invalidate(); keys[FIRST_DIGIT_KEY].requestFocus(); }

    void type(char d){
        if (entered.length()>=DIGITS) return;
        entered.append(d); dots.invalidate();
        if (entered.length()==DIGITS) submit();
    }
    void delete(){ if (entered.length()>0){ entered.setLength(entered.length()-1); dots.invalidate(); } }
    /** OK: an incomplete PIN only shakes; otherwise the step decides (an error clears the digits and stays open). */
    void submit(){
        if (entered.length()<DIGITS){ shake(); return; }
        String code=entered.toString();
        Function<String,String> c=check; String err=c.apply(code);
        if (err!=null){ msg.setText(err); clear(); shake(); }
        else if (check==c) close(); // a follow-up step (ask) keeps the entry open
    }
    void shake(){ float s=a.p(SHAKE); android.animation.ObjectAnimator.ofFloat(dots, "translationX", 0, s, -s, s/2, -s/2, 0).setDuration(SHAKE_MS).start(); }
    void press(String label){ if (DEL.equals(label)) delete(); else if (OK.equals(label)) submit(); else type(label.charAt(0)); }

    /** Owns the d-pad while the entry is open (MainActivity routes every key here first). */
    boolean key(KeyEvent e){
        int k=e.getKeyCode();
        if (k==KeyEvent.KEYCODE_BACK){ if (e.getAction()==KeyEvent.ACTION_UP) close(); return true; }
        if (e.getAction()!=KeyEvent.ACTION_DOWN) return true;
        int at=focused();
        if (k==KeyEvent.KEYCODE_DPAD_UP || k==KeyEvent.KEYCODE_DPAD_DOWN){ int to=at+(k==KeyEvent.KEYCODE_DPAD_DOWN?COLS:-COLS); if (to>=0 && to<keys.length) keys[to].requestFocus(); }
        else if (k==KeyEvent.KEYCODE_DPAD_LEFT || k==KeyEvent.KEYCODE_DPAD_RIGHT){ int to=at+(k==KeyEvent.KEYCODE_DPAD_RIGHT?1:-1); if (to/COLS==at/COLS && to>=0 && to<keys.length) keys[to].requestFocus(); }
        else if (e.getRepeatCount()==0){
            if (k>=KeyEvent.KEYCODE_0 && k<=KeyEvent.KEYCODE_9) type((char)('0'+k-KeyEvent.KEYCODE_0));
            else if (k>=KeyEvent.KEYCODE_NUMPAD_0 && k<=KeyEvent.KEYCODE_NUMPAD_9) type((char)('0'+k-KeyEvent.KEYCODE_NUMPAD_0));
            else if (k==KeyEvent.KEYCODE_DEL) delete();
            else if (LauncherSettings.ok(k) || k==KeyEvent.KEYCODE_NUMPAD_ENTER) press(KEYS[at]);
        }
        return true;
    }
    int focused(){ for (int i=0; i<keys.length; i++) if (keys[i].isFocused()) return i; keys[FIRST_DIGIT_KEY].requestFocus(); return FIRST_DIGIT_KEY; }

    /** Four dots: filled for each entered digit, a thin ring for the rest. */
    class Dots extends View {
        final Paint pt=new Paint(Paint.ANTI_ALIAS_FLAG);
        Dots(){ super(a); }
        @Override protected void onDraw(Canvas c){
            float r=a.p(DOT_R), gap=a.p(DOT_GAP), cx=getWidth()/2f-(DIGITS-1)*gap/2f, cy=getHeight()/2f;
            for (int i=0; i<DIGITS; i++, cx+=gap){
                if (i<entered.length()){ pt.setStyle(Paint.Style.FILL); pt.setColor(Color.WHITE); }
                else { pt.setStyle(Paint.Style.STROKE); pt.setStrokeWidth(a.p(DOT_STROKE)); pt.setColor(DOT_EMPTY); }
                c.drawCircle(cx, cy, r, pt);
            }
            pt.setStyle(Paint.Style.FILL);
        }
    }

    /** A keypad key: subtle fill, and the settings focus pill (white, dark text) when focused. */
    class Key extends View {
        final String label; final Paint pt=new Paint(Paint.ANTI_ALIAS_FLAG);
        Key(String label){
            super(a); this.label=label; setFocusable(true); setFocusableInTouchMode(true);
            pt.setTextAlign(Paint.Align.CENTER); pt.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
        @Override protected void onFocusChanged(boolean f, int d, android.graphics.Rect r){ super.onFocusChanged(f, d, r); invalidate(); }
        @Override protected void onDraw(Canvas c){
            float w=getWidth(), h=getHeight(); boolean fo=isFocused();
            pt.setColor(fo?a.theme.rowFocus():KEY_FILL); c.drawRoundRect(0, 0, w, h, h/2, h/2, pt);
            boolean digit=label.length()==1 && Character.isDigit(label.charAt(0));
            pt.setTextSize(a.p(digit?KEY_TEXT:KEY_SMALL)); pt.setColor(fo?SettingsController.Row.FG_FOCUS:digit?Color.WHITE:LauncherSettings.SUMMARY_COLOR);
            Paint.FontMetrics fm=pt.getFontMetrics();
            c.drawText(label, w/2, h/2-(fm.ascent+fm.descent)/2, pt);
        }
    }
}
