/*
 * OnlineSignOut for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The launcher's Sign out: forget the session the game saved on this phone.
 *
 * <p>The engine remembers a sign-in as three things under the user-data root: a session token in
 * {@code GeneralsOnline/OnlineTokens.ini}, the account the login screen resumes in
 * {@code GameSpyLogin.ini}, and the card the launcher reads from
 * {@code GeneralsOnline/LauncherOnline.ini}.  Signing out from the launcher removes all three for
 * the account on screen, so the next start asks for the password instead of resuming a session the
 * player ended.  No password is involved: the launcher passes it to the engine once and never writes
 * it, and an online login stores only an empty {@code pass_} entry.  Removing any {@code pass_}
 * line this file still finds also clears entries an older build left behind.
 *
 * <p>The account's entries are removed rather than blanked: a blank {@code lastEmail} is not an
 * account the login screen can select, while a missing one lets the page say "sign in" without
 * naming a player who is no longer signed in.  Other accounts in the same files are kept exactly as
 * they were; only the login being signed out is touched.
 *
 * <p>Pure Java (no {@code android.*}) on purpose, so {@code StorageTests} can run it on the host.
 */
public final class OnlineSignOut {

    /** The engine's session folder below the user-data root. */
    public static final String TOKEN_DIRECTORY = "GeneralsOnline";

    /** The session tokens, one per login. */
    public static final String TOKEN_FILE = "OnlineTokens.ini";

    /** The state of the last sign-in and the account's card. */
    public static final String STATUS_FILE = "LauncherOnline.ini";

    private static final String LAST_EMAIL = "lastEmail";
    private static final String LAST_NAME = "lastName";
    private static final String USE_PROFILES = "useProfiles";

    /** The prefixes of the per-account entries the login screen keeps. */
    private static final String[] ACCOUNT_PREFIXES = { "pass_", "nick_", "date_" };

    private OnlineSignOut() {
    }

    /**
     * Forgets the session saved for {@code login} under the engine's user-data root, and marks the
     * launcher's own record as signed out.  A null or blank {@code login} forgets every session.
     *
     * @return whether everything that had to be written was written.  A null root, or a root whose
     *   session folder cannot be created, is a failure the caller can report.
     */
    public static boolean signOut(File userDataRoot, String login) {
        if (userDataRoot == null) {
            return false;
        }
        File sessionFolder = new File(userDataRoot, TOKEN_DIRECTORY);
        return signOut(
                OnlineAccountFile.of(userDataRoot),
                new File(sessionFolder, TOKEN_FILE),
                new File(sessionFolder, STATUS_FILE),
                login);
    }

    /**
     * {@link #signOut(File, String)} over the three files the engine keeps.  A null account or token
     * file is treated as absent; a null status file is a failure, because the page would otherwise
     * keep showing a card whose session is gone.
     */
    public static boolean signOut(File accountFile, File tokenFile, File statusFile, String login) {
        final String account = login == null ? "" : login.trim();
        boolean written = true;
        if (tokenFile != null) {
            written &= forgetTokens(tokenFile, account);
        }
        if (accountFile != null) {
            written &= forgetAccount(accountFile, account);
        }
        if (statusFile != null) {
            written &= writeSignedOut(statusFile);
        } else {
            written = false;
        }
        return written;
    }

    /** Removes the token lines for {@code account}; a blank account removes every token. */
    private static boolean forgetTokens(File file, String account) {
        List<String> lines = lines(file);
        if (lines == null) {
            return false;
        }
        if (lines.isEmpty()) {
            return true;
        }
        List<String> kept = new ArrayList<>();
        for (String line : lines) {
            String key = keyOf(line);
            if (key.isEmpty()) {
                kept.add(line);
            } else if (account.isEmpty() || key.equalsIgnoreCase(account)) {
                // signed out: the token is what the caller came to remove
            } else {
                kept.add(line);
            }
        }
        return kept.size() == lines.size() || write(file, kept);
    }

    /**
     * Removes the account the login screen would resume and that account's own entries.  The rest of
     * the file - other accounts, and any line this class does not know - is preserved.
     */
    private static boolean forgetAccount(File file, String account) {
        List<String> lines = lines(file);
        if (lines == null) {
            return false;
        }
        if (lines.isEmpty()) {
            return true;
        }
        // Whether the login being signed out is the one the login screen would resume, worked out
        // before the loop so the outcome does not depend on the order the engine wrote the keys in.
        boolean forgetLast = account.isEmpty();
        if (!forgetLast) {
            for (String line : lines) {
                if (keyOf(line).equalsIgnoreCase(LAST_EMAIL)
                        && valueOf(line).equalsIgnoreCase(account)) {
                    forgetLast = true;
                    break;
                }
            }
        }
        List<String> kept = new ArrayList<>();
        for (String line : lines) {
            String key = keyOf(line);
            if (key.equalsIgnoreCase(LAST_EMAIL)) {
                if (account.isEmpty() || valueOf(line).equalsIgnoreCase(account)) {
                    continue;
                }
            } else if (key.equalsIgnoreCase(LAST_NAME) || key.equalsIgnoreCase(USE_PROFILES)) {
                if (forgetLast) {
                    continue;
                }
            } else if (isAccountEntry(key, account)) {
                continue;
            }
            kept.add(line);
        }
        if (forgetLast) {
            // The engine always writes these three, and "no" is the value it writes when a login is
            // forgotten (WOLLoginMenu).  Writing it back keeps the file in the shape the engine
            // expects instead of leaving a key the login screen would read as "profiles are on".
            kept.add(USE_PROFILES + " = no");
        }
        return write(file, kept);
    }

    private static boolean isAccountEntry(String key, String account) {
        for (String prefix : ACCOUNT_PREFIXES) {
            if (key.regionMatches(true, 0, prefix, 0, prefix.length())) {
                String owner = key.substring(prefix.length());
                if (account.isEmpty() || owner.equalsIgnoreCase(account)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Writes the launcher's record as signed out, with no card left behind. */
    private static boolean writeSignedOut(File file) {
        List<String> lines = new ArrayList<>();
        lines.add("state = signedout");
        lines.add("updated = " + System.currentTimeMillis());
        return write(file, lines);
    }

    private static String keyOf(String line) {
        if (line == null) {
            return "";
        }
        int separator = line.indexOf('=');
        return separator < 0 ? "" : line.substring(0, separator).trim();
    }

    private static String valueOf(String line) {
        if (line == null) {
            return "";
        }
        int separator = line.indexOf('=');
        return separator < 0 ? "" : line.substring(separator + 1).trim();
    }

    /**
     * The file's lines, an empty list when it does not exist, or null when it exists but cannot be
     * read.  The difference matters: a sign-out that cannot read the tokens has not removed them.
     */
    private static List<String> lines(File file) {
        List<String> lines = new ArrayList<>();
        if (file == null || !file.isFile()) {
            return lines;
        }
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lines.add(line);
            }
        } catch (IOException unreadable) {
            return null;
        }
        return lines;
    }

    private static boolean write(File file, List<String> lines) {
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            return false;
        }
        File temporary = new File(file.getPath() + ".tmp");
        try (OutputStreamWriter writer = new OutputStreamWriter(
                new FileOutputStream(temporary), StandardCharsets.UTF_8)) {
            for (String line : lines) {
                writer.write(line);
                writer.write('\n');
            }
        } catch (IOException e) {
            temporary.delete();
            return false;
        }
        try {
            java.nio.file.Files.move(
                    temporary.toPath(),
                    file.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException | UnsupportedOperationException atomicFailed) {
            try {
                java.nio.file.Files.move(
                        temporary.toPath(),
                        file.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return true;
            } catch (IOException e) {
                temporary.delete();
                return false;
            }
        }
    }
}
