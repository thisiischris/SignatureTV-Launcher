package com.chris.shieldhome;

/** Release builds: no Live TV. MainActivity never constructs this (BuildFlags.DEV is false), and the real
 *  Pluto row in src-dev/ is not compiled into the Play build at all. Same members as the dev class. */
final class LiveTv {
    static final String LABEL="Live TV", PREF_PICKS="live_picks";
    LiveTv(MainActivity a, CardsController c){ throw new IllegalStateException("Live TV is dev-only"); }
    boolean available(){ return false; }
    void queryProvider(){}
    void load(){}
    void openApp(){}
    void prewarmSoon(){}
}
