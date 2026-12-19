package com.chris.shieldhome;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** v121: settings and home layout to and from a JSON file the user picks (Storage Access Framework, no permissions).
 *  File: {"format":1,"app":"SignatureTV","versionCode":N,"prefs":{key:{"t":"b|i|l|f|s|ss","v":value}}}; "ss" (string set) is a JSON array.
 *  Every pref is exported except caches, runtime state and the PIN settings (SKIP_PREFIXES incl. pin_*, SKIP_KEYS).
 *  Restore applies the entries whose type tag and value match and ignores the rest; keys missing from the file keep their current
 *  values (nothing is reset to defaults), so an older or partial backup never wipes newer settings. File I/O runs on the pool. */
class Backup {
    static final int REQ_EXPORT=7101, REQ_IMPORT=7102, FORMAT=1, JSON_INDENT=2;
    /** A backup is a few KB; anything bigger is not one (and is not read into memory). */
    static final int MAX_BYTES=1<<20;
    static final String MIME="application/json", ANY_MIME="*/*", FILE_NAME="signature-tv-backup.json", APP="SignatureTV", WRITE_MODE="wt";
    static final String K_FORMAT="format", K_APP="app", K_VERSION="versionCode", K_PREFS="prefs", K_TYPE="t", K_VALUE="v";
    static final String T_BOOL="b", T_INT="i", T_LONG="l", T_FLOAT="f", T_STRING="s", T_SET="ss";
    /** Caches, never exported or restored: MET forecast (met_*), weather values and the IP location cache (wx_*, incl. wx_lat, wx_lon, wx_loc_at), TVmaze (wn_*). */
    static final String[] SKIP_PREFIXES={"met_","wx_","wn_","pin_"}; // pin_*: the PIN hash, salt and "Lock hidden apps" never travel in a backup file
    /** Runtime state: remembered home focus (FocusController), DimService's applied level. */
    static final Set<String> SKIP_KEYS=new HashSet<>(Arrays.asList("f_sec","f_idx","f_key","f_tab","dimpct",WallpaperController.PREF_WALL_PHOTO,LiveTv.PREF_PICKS));
    static final String SAVED="Saved", RESTORED="Restored", READ_FAILED="Couldn't read file", SAVE_FAILED="Couldn't save file", NO_PICKER="No file picker";
    final MainActivity a;
    /** Last result, shown as the Backup and Restore rows' values; "" until one ran. */
    String exportStatus="", importStatus="";
    Backup(MainActivity a){ this.a=a; }

    void export(){ if (!pick(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(MIME).putExtra(Intent.EXTRA_TITLE, FILE_NAME), REQ_EXPORT)){ exportStatus=NO_PICKER; a.launcher.backupChanged(); } }
    /** JSON files, plus any file: some providers report a .json as text/plain or octet-stream. */
    void restore(){ if (!pick(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(MIME).putExtra(Intent.EXTRA_MIME_TYPES, new String[]{MIME, ANY_MIME}), REQ_IMPORT)){ importStatus=NO_PICKER; a.launcher.backupChanged(); } }
    /** Opens the system file picker; false when the device has none (many TVs ship without DocumentsUI). */
    boolean pick(Intent i, int req){
        if (i.resolveActivity(a.pm)==null) return false;
        try { a.startActivityForResult(i, req); return true; } catch (android.content.ActivityNotFoundException e){ return false; }
    }
    /** MainActivity.onActivityResult: the picked file, or nothing on cancel. */
    void onResult(int req, int res, Intent data){
        Uri uri=res==Activity.RESULT_OK && data!=null ? data.getData() : null;
        if (uri==null) return;
        if (req==REQ_EXPORT) a.pool.execute(()->{ boolean ok=write(uri); a.h.post(()->{ exportStatus=ok?SAVED:SAVE_FAILED; a.launcher.backupChanged(); }); });
        else if (req==REQ_IMPORT) a.pool.execute(()->{ boolean ok=read(uri); a.h.post(()->{ if (ok) showRestored(); importStatus=ok?RESTORED:READ_FAILED; a.launcher.backupChanged(); }); });
    }

    static boolean skipped(String key){ if (SKIP_KEYS.contains(key)) return true; for (String p: SKIP_PREFIXES) if (key.startsWith(p)) return true; return false; }
    /** Writes the backup; on failure the half-written document is deleted so no partial file is left behind. */
    boolean write(Uri uri){
        try (java.io.OutputStream out=a.getContentResolver().openOutputStream(uri, WRITE_MODE)){
            if (out==null) throw new java.io.IOException("no stream");
            out.write(json().toString(JSON_INDENT).getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (Exception e){
            android.util.Log.w("ShieldHome", "backup save "+e);
            try { android.provider.DocumentsContract.deleteDocument(a.getContentResolver(), uri); } catch (Exception ignored){}
            return false;
        }
    }
    JSONObject json() throws JSONException {
        JSONObject prefs=new JSONObject();
        for (Map.Entry<String,?> en: a.prefs().getAll().entrySet()){ if (skipped(en.getKey())) continue; JSONObject e=entry(en.getValue()); if (e!=null) prefs.put(en.getKey(), e); }
        android.content.pm.PackageInfo info=a.launcher.packageInfo();
        return new JSONObject().put(K_FORMAT, FORMAT).put(K_APP, APP).put(K_VERSION, info==null?0:info.versionCode).put(K_PREFS, prefs);
    }
    /** {"t":tag,"v":value} for the types SharedPreferences.getAll() returns, or null for anything else. */
    static JSONObject entry(Object v) throws JSONException {
        String t=v instanceof Boolean?T_BOOL : v instanceof Integer?T_INT : v instanceof Long?T_LONG : v instanceof Float?T_FLOAT : v instanceof String?T_STRING : v instanceof Set?T_SET : null;
        return t==null ? null : new JSONObject().put(K_TYPE, t).put(K_VALUE, v instanceof Set?new JSONArray((Set<?>)v):v);
    }
    /** Parses and validates the file, then writes its valid entries in one commit; false when it is not a Signature TV backup or can't be read. */
    boolean read(Uri uri){
        try (java.io.InputStream in=a.getContentResolver().openInputStream(uri)){
            if (in==null) return false;
            JSONObject o=new JSONObject(new String(NetData.drain(in, MAX_BYTES), StandardCharsets.UTF_8));
            if (o.optInt(K_FORMAT)!=FORMAT || !APP.equals(o.optString(K_APP))) return false;
            JSONObject prefs=o.getJSONObject(K_PREFS); SharedPreferences.Editor e=a.prefs().edit();
            for (Iterator<String> it=prefs.keys(); it.hasNext();){ String k=it.next(); if (!skipped(k)) put(e, k, prefs.optJSONObject(k)); }
            return e.commit();
        } catch (Exception e){ android.util.Log.w("ShieldHome", "backup read "+e); return false; }
    }
    /** One entry by its type tag; unknown tags and values of the wrong type are ignored (the key keeps its current value). */
    static void put(SharedPreferences.Editor e, String k, JSONObject entry){
        Object v=entry==null ? null : entry.opt(K_VALUE); String t=entry==null ? "" : entry.optString(K_TYPE);
        if (T_BOOL.equals(t) && v instanceof Boolean) e.putBoolean(k, (Boolean)v);
        else if (T_INT.equals(t) && v instanceof Integer) e.putInt(k, (Integer)v);
        else if (T_LONG.equals(t) && (v instanceof Integer || v instanceof Long)) e.putLong(k, ((Number)v).longValue());
        else if (T_FLOAT.equals(t) && v instanceof Number) e.putFloat(k, ((Number)v).floatValue());
        else if (T_STRING.equals(t) && v instanceof String) e.putString(k, (String)v);
        else if (T_SET.equals(t) && v instanceof JSONArray){ Set<String> s=strings((JSONArray)v); if (s!=null) e.putStringSet(k, s); }
    }
    /** The array's strings, or null when any element is not one. */
    static Set<String> strings(JSONArray arr){ Set<String> s=new HashSet<>(); for (int i=0;i<arr.length();i++){ Object x=arr.opt(i); if (!(x instanceof String)) return null; s.add((String)x); } return s; }
    /** Restored prefs on screen: Featured/Wallpaper (build() keeps them exclusive), wallpaper, dimmer, the settings rows, then grid, status, tabs and theme.
     *  The picker paused the activity, so onPause already closed any open folder or PIN entry. */
    void showRestored(){ a.folders.hiddenChanged(); a.settings.build(); a.wallpaper.apply(); a.applyDim(); a.launcher.reload(); a.launcher.applyLive(); }
}
