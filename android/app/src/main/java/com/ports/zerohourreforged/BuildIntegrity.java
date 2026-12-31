/*
 * BuildIntegrity for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Whether the APK running is the one this repository's workflow built, or a repackaged copy of it.
 *
 * <p>Two facts decide it, and both are baked into the build rather than read from anything the
 * running APK could be made to say twice:
 *
 * <ul>
 *   <li><b>The signing key.</b> Gradle reads the certificate of the keystore the variant is actually
 *       signed with and writes its SHA-256 into {@code BuildConfig.EXPECTED_SIGNERS}. At run time the
 *       same digest is taken from the installed package's own signers. A repackaged APK - decoded
 *       with apktool, edited, rebuilt with MT Manager - cannot be signed with the release key, so it
 *       carries a different certificate and is refused. The key is never in the APK: only its digest
 *       is, and a digest cannot sign anything.
 *   <li><b>The build number.</b> The workflow passes the release's version code in, Gradle writes it
 *       into {@code BuildConfig.BUILD_NUMBER}, and the check compares it with the version code of the
 *       installed package. Editing {@code AndroidManifest.xml} - the first thing a repackaging tool
 *       offers - changes one and not the other.
 * </ul>
 *
 * <p>{@code BuildConfig.BUILD_STAMP} is {@code <commit>:<signer digest>}: the commit the APK was
 * built from, and the certificate the build expected. The commit is what a report names; the digest
 * is checked a second time against the signers the package actually carries, so an APK whose stamp
 * was edited to name a different key is refused as well.
 *
 * <p>This is not a lock on a determined attacker: anyone who patches the check out of the DEX has
 * removed it, and nothing inside the APK can prevent that. What it does stop is the ordinary case -
 * an APK decoded, edited and re-signed by a repackaging tool, which is what a re-distributor does -
 * and it leaves a log line naming the commit an unmodified build came from.
 *
 * <p>Pure Java, no {@code android.*}: {@code Tests/android-storage} runs this on the host, and
 * {@link AppIntegrity} is the Android half that supplies the facts.
 */
public final class BuildIntegrity {

    /** What the check concluded. Everything but {@link #TRUSTED} is a refusal to run. */
    public enum Verdict {
        /** Signed by the key this build was made with, and stamped with the version code it claims. */
        TRUSTED,
        /** The package reports no signer at all, which no installed APK does. */
        UNSIGNED,
        /** Signed by a key this build was not made with: a repackaged copy. */
        FOREIGN_SIGNER,
        /** The manifest's version code is not the one this build was given: the manifest was edited. */
        VERSION_MISMATCH,
        /** The build carries no usable stamp, so it does not identify the build it came from. */
        MISSING_STAMP,
        /** The stamp names a signer the package is not signed by: the stamp itself was edited. */
        STAMP_MISMATCH;

        /** Whether this verdict forbids using the application. */
        public boolean isTampered() {
            return this != TRUSTED;
        }
    }

    /** What separates two digests in {@code BuildConfig.EXPECTED_SIGNERS}. */
    public static final String SEPARATOR = ";";

    /** What separates a stamp's commit from its signer digest. */
    private static final String STAMP_SEPARATOR = ":";

    private BuildIntegrity() {
    }

    /**
     * The verdict on a running APK.
     *
     * @param expectedSigners {@code BuildConfig.EXPECTED_SIGNERS}: lowercase hex SHA-256 digests of
     *   the certificate the build was signed with, {@link #SEPARATOR}-separated.
     * @param actualSigners the same digests, read from the installed package's own signers.
     * @param stamp {@code BuildConfig.BUILD_STAMP}: {@code <commit>:<signer digest>}.
     * @param buildNumber {@code BuildConfig.BUILD_NUMBER}: the version code the workflow gave.
     * @param installedVersionCode the version code the installed manifest declares.
     */
    public static Verdict verify(String expectedSigners, String actualSigners, String stamp,
                                 long buildNumber, long installedVersionCode) {
        final Set<String> actual = split(actualSigners);
        if (actual.isEmpty()) {
            return Verdict.UNSIGNED;
        }
        if (Collections.disjoint(actual, split(expectedSigners))) {
            return Verdict.FOREIGN_SIGNER;
        }
        if (buildNumber <= 0 || buildNumber != installedVersionCode) {
            return Verdict.VERSION_MISMATCH;
        }
        final String stampedSigner = stampSigner(stamp);
        if (stampedSigner.isEmpty()) {
            return Verdict.MISSING_STAMP;
        }
        if (!actual.contains(stampedSigner)) {
            return Verdict.STAMP_MISMATCH;
        }
        return Verdict.TRUSTED;
    }

    /** The commit a stamp names, or an empty string when the stamp is not one. */
    public static String stampCommit(String stamp) {
        final int separator = stamp == null ? -1 : stamp.indexOf(STAMP_SEPARATOR);
        return separator <= 0 ? "" : stamp.substring(0, separator).trim();
    }

    /** The signer digest a stamp names, or an empty string when the stamp is not one. */
    public static String stampSigner(String stamp) {
        final int separator = stamp == null ? -1 : stamp.indexOf(STAMP_SEPARATOR);
        if (separator < 0 || separator + 1 >= stamp.length()) {
            return "";
        }
        return stamp.substring(separator + 1).trim().toLowerCase(Locale.ROOT);
    }

    /** A {@link #SEPARATOR}-separated list as a set of lowercase digests, ignoring empty entries. */
    public static Set<String> split(String digests) {
        final Set<String> result = new LinkedHashSet<>();
        if (digests == null) {
            return result;
        }
        for (String part : digests.split(SEPARATOR)) {
            final String digest = part.trim().toLowerCase(Locale.ROOT);
            if (!digest.isEmpty()) {
                result.add(digest);
            }
        }
        return result;
    }

    /** The lowercase hex SHA-256 of an encoded X.509 certificate, as both sides of the check spell it. */
    public static String digest(byte[] certificate) {
        if (certificate == null || certificate.length == 0) {
            return "";
        }
        try {
            final byte[] hash = MessageDigest.getInstance("SHA-256").digest(certificate);
            final StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte value : hash) {
                hex.append(Character.forDigit((value >> 4) & 0xF, 16));
                hex.append(Character.forDigit(value & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is required of every Java platform; this cannot happen on a device.
            return "";
        }
    }
}
