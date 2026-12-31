/*
 * TamperWarning for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import android.app.Activity;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * What a player sees instead of the launcher when the APK is not the build this repository made.
 *
 * <p>It is a plain view rather than a Compose screen on purpose: it is drawn by {@code
 * SetupActivity} before the launcher's tree is installed and by {@code NativeActivity} before SDL
 * loads, so it depends on nothing that a repackaged build could have broken, and it cannot be
 * dismissed - there is no button, no back action and nothing to tap. The only way past it is to
 * install the official APK.
 *
 * <p>The verdict is drawn as one sentence under the explanation, because "signed by another key" and
 * "the manifest was edited" are different things to whoever has to act on it, and the log line
 * {@link AppIntegrity#describe} carries the digests.
 */
final class TamperWarning {

    /** The graphite the launcher's dark scheme uses, as a native colour. */
    private static final int BACKGROUND = StartupSkeletonView.BACKGROUND;

    private static final int TITLE = 0xFFE8C87C;
    private static final int BODY = 0xFFB9BFC8;
    private static final int ACCENT = 0xFFE4695E;

    private TamperWarning() {
    }

    /** The warning, filling its window, for a build that must not be used. */
    static View create(Activity activity, BuildIntegrity.Verdict verdict) {
        final LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_VERTICAL);
        column.setBackgroundColor(BACKGROUND);
        final int padding = dp(activity, 24);
        column.setPadding(padding, padding, padding, padding);

        column.addView(text(activity, R.string.integrity_title, TITLE, 24, true));
        column.addView(text(activity, R.string.integrity_body, BODY, 16, false));
        column.addView(text(activity, reasonText(verdict), ACCENT, 16, false));
        column.addView(text(activity, R.string.integrity_hint, BODY, 16, false));

        final ScrollView scroll = new ScrollView(activity);
        scroll.setBackgroundColor(BACKGROUND);
        scroll.addView(column);
        scroll.setFillViewport(true);
        // Nothing to dismiss: the back gesture must not close it into a launcher that would then run.
        scroll.setOnClickListener(null);
        return scroll;
    }

    /** The one sentence for the verdict that stopped the build. */
    static int reasonText(BuildIntegrity.Verdict verdict) {
        if (verdict == null) {
            return R.string.integrity_reason_unknown;
        }
        switch (verdict) {
            case FOREIGN_SIGNER:
            case STAMP_MISMATCH:
                return R.string.integrity_reason_signer;
            case VERSION_MISMATCH:
                return R.string.integrity_reason_version;
            case UNSIGNED:
                return R.string.integrity_reason_unsigned;
            case MISSING_STAMP:
                return R.string.integrity_reason_stamp;
            case TRUSTED:
            default:
                return R.string.integrity_reason_unknown;
        }
    }

    private static TextView text(Activity activity, int stringId, int color, int sizeSp,
                                 boolean title) {
        final TextView view = new TextView(activity);
        view.setText(stringId);
        view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        final int gap = dp(activity, title ? 4 : 12);
        view.setPadding(0, gap, 0, gap);
        if (title) {
            view.setTypeface(view.getTypeface(), android.graphics.Typeface.BOLD);
        }
        return view;
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
