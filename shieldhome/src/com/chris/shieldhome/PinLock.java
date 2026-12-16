package com.chris.shieldhome;

import android.animation.ObjectAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.function.Function;

/** v120: optional 4-digit PIN for Launcher Settings and the Hidden apps list. Only a salted SHA-256 (hex) is stored, never the PIN.
 *  Entry is a centred settings-style panel with a row of digit boxes: Up/Down change the focused digit (or type 0-9), Left/Right move,
 *  Centre confirms, Back cancels. A right PIN unlocks until the settings panel closes. There is no recovery: clearing app data removes it. */
class PinLock {
    static final String PREF_HASH="pin_hash", PREF_SALT="pin_salt", PREF_LOCK_SETTINGS="pin_lock_settings", PREF_LOCK_HIDDEN="pin_lock_hidden";
    static final int DIGITS=4, SALT_BYTES=16, EMPTY=-1;
    static final String ENTER="Enter PIN", CURRENT="Current PIN", NEW="New PIN", CONFIRM="Confirm New PIN", WRONG="Wrong PIN", MISMATCH="PINs don't match", MASK="•";
    /** Entry panel (units): width, digit boxes, digit text, message line; a wrong PIN shakes the boxes by SHAKE. */
    static final float PANEL_W=220f, ROW_H=60f, BOX_W=34f, BOX_H=42f, BOX_GAP=10f, BOX_R=8f, DIGIT=18f, MSG=9f, MSG_H=20f, SHAKE=6f;
    static final int BOX_FILL=Color.argb(26,255,255,255);
    static final long FADE_MS=160, SHAKE_MS=320;
    final MainActivity a;
    /** Set by a right PIN; LauncherSettings.close() clears it. */
    boolean unlocked;
    /** Open entry overlay and its parts; check gets the entered PIN and returns an error to show, or null when accepted. */
    FrameLayout overlay; TextView title, msg; Pad pad; Function<String,String> check;
    PinLock(MainActivity a){ this.a=a; }

    boolean isSet(){ return !a.prefs().getString(PREF_HASH, "").isEmpty(); }
    boolean showing(){ return overlay!=null; }
    static String hex(byte[] b){ StringBuilder s=new StringBuilder(); for (byte x: b) s.append(Character.forDigit((x>>4)&15, 16)).append(Character.forDigit(x&15, 16)); return s.toString(); }
    static String hash(String pin, String salt){
        try { return hex(MessageDigest.getInstance("SHA-256").digest((salt+pin).getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e){ throw new IllegalStateException(e); }
    }
    boolean matches(String pin){ return hash(pin, a.prefs().getString(PREF_SALT, "")).equals(a.prefs().getString(PREF_HASH, "")); }

    /** Runs then at once, or after the right PIN when lockPref is on, a PIN is set and nothing was unlocked since the settings panel opened. */
    void gate(String lockPref, Runnable then){ if (!isSet() || unlocked || !a.prefs().getBoolean(lockPref, false)) then.run(); else verify(ENTER, then); }
    void verify(String prompt, Runnable then){ ask(prompt, p->{ if (!matches(p)) return WRONG; unlocked=true; then.run(); return null; }); }
    /** Set PIN: the new PIN twice, then saved; done runs after. */
    void choose(Runnable done){ ask(NEW, p1->{ ask(CONFIRM, p2->{ if (!p2.equals(p1)) return MISMATCH; save(p2); done.run(); return null; }); return null; }); }
    void change(Runnable done){ verify(CURRENT, ()->choose(done)); }
    /** Remove PIN: after the current PIN, the PIN and both locks are cleared. */
    void remove(Runnable done){ verify(CURRENT, ()->{ a.prefs().edit().remove(PREF_HASH).remove(PREF_SALT).remove(PREF_LOCK_SETTINGS).remove(PREF_LOCK_HIDDEN).apply(); done.run(); }); }
    void save(String pin){
        byte[] s=new byte[SALT_BYTES]; new SecureRandom().nextBytes(s); String salt=hex(s);
        a.prefs().edit().putString(PREF_SALT, salt).putString(PREF_HASH, hash(pin, salt)).apply();
        unlocked=true;
    }

    /** Shows the entry with prompt (an open entry is reused, so a follow-up step replaces the current one in place). */
    void ask(String prompt, Function<String,String> then){
        check=then;
        if (overlay==null) build();
        title.setText(prompt); msg.setText(""); pad.clear();
    }
    void build(){
        overlay=new FrameLayout(a); overlay.setBackgroundColor(AppGridController.DIM);
        LinearLayout p=a.launcher.panel("");
        title=(TextView)p.getChildAt(0); // panel()'s centred title
        pad=new Pad(); p.addView(pad, new LinearLayout.LayoutParams(-1, a.p(ROW_H)));
        msg=a.text("", MSG, LauncherSettings.SUMMARY_COLOR, "sans-serif"); msg.setGravity(Gravity.CENTER);
        p.addView(msg, new LinearLayout.LayoutParams(-1, a.p(MSG_H)));
        overlay.addView(p, new FrameLayout.LayoutParams(a.p(PANEL_W), -2, Gravity.CENTER));
        a.root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        overlay.setAlpha(0f); overlay.animate().alpha(1f).setDuration(FADE_MS).setInterpolator(a.dragIp).start();
    }
    void close(){
        if (overlay==null) return;
        final FrameLayout o=overlay; overlay=null; title=null; msg=null; pad=null; check=null;
        o.animate().cancel(); o.animate().alpha(0f).setDuration(FADE_MS).setInterpolator(a.dragIp).withEndAction(()->a.root.removeView(o)).start();
    }
    /** Centre: an incomplete PIN only shakes; otherwise the step decides (an error clears the boxes and stays open). */
    void submit(){
        String code=pad.code();
        if (code==null){ shake(); return; }
        Function<String,String> c=check; String err=c.apply(code);
        if (err!=null){ msg.setText(err); pad.clear(); shake(); }
        else if (check==c) close(); // a follow-up step (ask) keeps the entry open
    }
    void shake(){ float s=a.p(SHAKE); ObjectAnimator.ofFloat(pad, "translationX", 0, s, -s, s/2, -s/2, 0).setDuration(SHAKE_MS).start(); }

    /** Owns the d-pad while the entry is open (MainActivity routes every key here first). */
    boolean key(KeyEvent e){
        int k=e.getKeyCode();
        if (k==KeyEvent.KEYCODE_BACK){ if (e.getAction()==KeyEvent.ACTION_UP) close(); return true; }
        if (e.getAction()!=KeyEvent.ACTION_DOWN) return true;
        if (k==KeyEvent.KEYCODE_DPAD_UP || k==KeyEvent.KEYCODE_DPAD_DOWN) pad.step(k==KeyEvent.KEYCODE_DPAD_UP?1:-1);
        else if (k==KeyEvent.KEYCODE_DPAD_LEFT || k==KeyEvent.KEYCODE_DPAD_RIGHT) pad.move(k==KeyEvent.KEYCODE_DPAD_RIGHT?1:-1);
        else if (k>=KeyEvent.KEYCODE_0 && k<=KeyEvent.KEYCODE_9) pad.type(k-KeyEvent.KEYCODE_0);
        else if (LauncherSettings.ok(k) && e.getRepeatCount()==0) submit();
        return true;
    }

    /** The digit boxes: the focused one is the settings focus pill colour and shows its digit, the others show a dot once filled. */
    class Pad extends View {
        final int[] digits=new int[DIGITS]; int at; final Paint pt=new Paint(Paint.ANTI_ALIAS_FLAG);
        Pad(){ super(a); pt.setTextAlign(Paint.Align.CENTER); pt.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL)); }
        void clear(){ Arrays.fill(digits, EMPTY); at=0; invalidate(); }
        /** The PIN, or null while a box is empty. */
        String code(){ StringBuilder b=new StringBuilder(); for (int d: digits){ if (d==EMPTY) return null; b.append(d); } return b.toString(); }
        /** Up/Down: 0-9 wrapping; an empty box starts at 0 (Up) or 9 (Down). */
        void step(int by){ digits[at]=digits[at]==EMPTY?(by>0?0:9):(digits[at]+by+10)%10; invalidate(); }
        void move(int by){ at=Math.max(0, Math.min(DIGITS-1, at+by)); invalidate(); }
        /** Number keys: fill the focused box and move on. */
        void type(int d){ digits[at]=d; move(1); }
        @Override protected void onDraw(Canvas c){
            float bw=a.p(BOX_W), bh=a.p(BOX_H), gap=a.p(BOX_GAP), r=a.p(BOX_R);
            float x=(getWidth()-(DIGITS*bw+(DIGITS-1)*gap))/2f, y=(getHeight()-bh)/2f;
            pt.setTextSize(a.p(DIGIT)); Paint.FontMetrics fm=pt.getFontMetrics(); float base=y+bh/2-(fm.ascent+fm.descent)/2;
            for (int i=0;i<DIGITS;i++, x+=bw+gap){
                boolean fo=i==at;
                pt.setColor(fo?a.theme.rowFocus():BOX_FILL); c.drawRoundRect(x, y, x+bw, y+bh, r, r, pt);
                if (digits[i]==EMPTY) continue;
                pt.setColor(fo?SettingsController.Row.FG_FOCUS:Color.WHITE); c.drawText(fo?String.valueOf(digits[i]):MASK, x+bw/2, base, pt);
            }
        }
    }
}
