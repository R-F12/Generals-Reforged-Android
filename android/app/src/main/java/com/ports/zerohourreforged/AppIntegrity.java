/*
 * AppIntegrity for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import android.util.Log;

/**
 * The Android half of {@link BuildIntegrity}: it reads the facts the verdict is made from, once per
 * process, and answers whether this APK is the build the workflow produced.
 *
 * <p>Two of the three facts come from the installed package rather than from the APK's own claims:
 * the signers are what the platform verified when it installed the package, and the version code is
 * what the installed manifest declares. The third, the expected signer digest and the build number,
 * is {@code BuildConfig} - baked by Gradle from the keystore it signed with and from the version the
 * workflow passed in.
 *
 * <p>One case is deliberately let through: a platform that reports no signing information at all.
 * That is not a repackaged APK - Android will not install a package with no signer - it is a host
 * test harness (Robolectric) that does not model one, and refusing to start there would fail the
 * launcher's own tests rather than protect anybody.
 */
public final class AppIntegrity {

    private static final String TAG = "GeneralsAndroid";

    private static BuildIntegrity.Verdict verdict;
    private static String description = "";

    private AppIntegrity() {
    }

    /** The verdict on this process's APK. Computed once; every later call answers the same. */
    public static BuildIntegrity.Verdict verdict(Context context) {
        if (verdict == null) {
            verdict = compute(context);
        }
        return verdict;
    }

    /** Whether this APK is a repackaged copy and must not be used. */
    public static boolean isTampered(Context context) {
        return verdict(context).isTampered();
    }

    /** One line naming what was checked, for the log and for a report. */
    public static String describe(Context context) {
        verdict(context);
        return description;
    }

    private static BuildIntegrity.Verdict compute(Context context) {
        final String expected = BuildConfig.EXPECTED_SIGNERS;
        final long buildNumber = BuildConfig.BUILD_NUMBER;
        final String stamp = BuildConfig.BUILD_STAMP;
        String actual = "";
        long versionCode = buildNumber;
        try {
            final PackageManager manager = context.getPackageManager();
            final PackageInfo info = manager.getPackageInfo(context.getPackageName(),
                    PackageManager.GET_SIGNING_CERTIFICATES);
            versionCode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? info.getLongVersionCode() : info.versionCode;
            if (info.signingInfo == null) {
                description = "no signing information on this platform; integrity not checked";
                Log.w(TAG, "INTEGRITY: " + description);
                return BuildIntegrity.Verdict.TRUSTED;
            }
            final Signature[] signers = info.signingInfo.getApkContentsSigners();
            final Signature[] history = signers.length > 0
                    ? signers : info.signingInfo.getSigningCertificateHistory();
            final StringBuilder digests = new StringBuilder();
            for (Signature signature : history) {
                if (digests.length() > 0) {
                    digests.append(BuildIntegrity.SEPARATOR);
                }
                digests.append(BuildIntegrity.digest(signature.toByteArray()));
            }
            actual = digests.toString();
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            // The package is not installed under this name, or the platform refused the query: there
            // is nothing to compare against, so nothing is claimed either way.
            description = "could not read this package: " + e;
            Log.w(TAG, "INTEGRITY: " + description, e);
            return BuildIntegrity.Verdict.TRUSTED;
        }
        final BuildIntegrity.Verdict result =
                BuildIntegrity.verify(expected, actual, stamp, buildNumber, versionCode);
        description = "verdict=" + result + " build=" + buildNumber + " installed=" + versionCode
                + " commit=" + BuildIntegrity.stampCommit(stamp)
                + " signer=" + BuildIntegrity.split(actual)
                + " expected=" + BuildIntegrity.split(expected);
        if (result.isTampered()) {
            Log.e(TAG, "INTEGRITY: " + description);
        } else {
            Log.i(TAG, "INTEGRITY: " + description);
        }
        return result;
    }
}
