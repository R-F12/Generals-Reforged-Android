/*
 * TamperActivity for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

/**
 * The screen a repackaged APK gets instead of the launcher, and instead of the game.
 *
 * <p>It is an Activity of its own rather than a view inside {@link SetupActivity} or {@link
 * NativeActivity} because both of those would have to be built first: the launcher installs a
 * Compose tree, and the game's host loads the engine's library in {@code super.onCreate}. Starting
 * this one instead means neither happens, so a modified build has no menus and no game, and no
 * engine code runs to be exploited.
 *
 * <p>It is not exported and nothing else starts it: {@link AppIntegrity} is asked by both entry
 * points, and only a tampered verdict gets here.
 */
public class TamperActivity extends Activity {

    private static final String TAG = "GeneralsAndroid";

    /** The {@link BuildIntegrity.Verdict} that stopped the start, by name. */
    public static final String EXTRA_VERDICT = "verdict";

    /**
     * Shows the warning for {@code verdict} and closes the Activity it was started from, so the
     * warning is the only screen left in the task.
     */
    static void show(Activity from, BuildIntegrity.Verdict verdict) {
        final Intent intent = new Intent(from, TamperActivity.class);
        intent.putExtra(EXTRA_VERDICT, verdict == null ? "" : verdict.name());
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        from.startActivity(intent);
        from.finish();
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(AppLanguage.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final BuildIntegrity.Verdict verdict = verdictOf(getIntent());
        Log.e(TAG, "INTEGRITY: warning shown for " + verdict + "; " + AppIntegrity.describe(this));
        setContentView(TamperWarning.create(this, verdict));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        setContentView(TamperWarning.create(this, verdictOf(intent)));
    }

    /** The verdict the caller named, or the one this process computed when it named none. */
    private BuildIntegrity.Verdict verdictOf(Intent intent) {
        final String name = intent == null ? null : intent.getStringExtra(EXTRA_VERDICT);
        if (name != null) {
            for (BuildIntegrity.Verdict candidate : BuildIntegrity.Verdict.values()) {
                if (candidate.name().equals(name)) {
                    return candidate;
                }
            }
        }
        return AppIntegrity.verdict(this);
    }
}
