/*
 * StorageAsk for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

/**
 * When the launcher asks for the storage grant by itself, as it comes up, instead of waiting for the
 * player to press "choose folder".
 *
 * <p>Twice, and only twice: the first launch of this install, and any later launch where the app can
 * no longer reach what it was reading - the game folder was deleted, moved or emptied, or the grant
 * was withdrawn.  A launcher that asks on every start is a launcher players learn to dismiss, so a
 * player who refused the grant and never got a folder chosen is asked once and not again: the screen
 * says what is missing and its own button is the way back in.
 *
 * <p>Repeating the same reason twice in a row is the same nag by another name, so the reason last
 * shown is an input here: a folder that stays deleted does not re-ask on the next launch, and the
 * store forgets the last reason once the app is healthy again, so a folder deleted a second time
 * does ask.
 *
 * <p>Pure Java on purpose - no Android type - so the rule is asserted on the host JVM by
 * {@code GeneralsMD/Code/Tests/run_android_storage_tests.sh}.
 */
public final class StorageAsk {

    /** What the launcher should ask for as it comes up. */
    public enum Ask {
        /** Nothing to ask: the app can read its folder, or it has already been asked this. */
        NONE,
        /** The first launch of this install. */
        FIRST_RUN,
        /** It worked before, and the grant is what is missing now. */
        ACCESS_LOST,
        /** It worked before, and the folder or the files in it are gone. */
        FILES_GONE
    }

    /** Everything the rule reads, so a case is one small object and not six arguments. */
    public static final class Facts {
        /** The app holds "All files access" (or the legacy grant on Android 10). */
        public boolean hasAccess;
        /** A folder was picked, so its loss is something that happened rather than something absent. */
        public boolean folderChosen;
        /** The picked folder is there and still holds Zero Hour's archives. */
        public boolean folderUsable;
        /** The start-up ask has been shown at least once on this install. */
        public boolean askedBefore;
        /** This install has reached a state where the grant and the folder were both good. */
        public boolean workedBefore;
        /** The reason shown last time, or {@link Ask#NONE} when there was none. */
        public Ask lastAsk = Ask.NONE;
    }

    private StorageAsk() {
    }

    public static Ask decide(Facts facts) {
        if (facts == null) {
            return Ask.NONE;
        }
        // The app can read its folder: there is nothing to ask for, and asking would only teach the
        // player to dismiss the next one.
        if (facts.hasAccess && facts.folderUsable) {
            return Ask.NONE;
        }
        // The first launch of this install asks once, before the player has had to find the button.
        if (!facts.askedBefore) {
            return Ask.FIRST_RUN;
        }
        // Asked once and it never got that far: the player refused, or has not picked a folder yet.
        // The screen says so and its button asks again when they want it to.
        if (!facts.workedBefore) {
            return Ask.NONE;
        }
        final Ask reason = facts.hasAccess
                ? (facts.folderChosen ? Ask.FILES_GONE : Ask.NONE)
                : Ask.ACCESS_LOST;
        // The same thing twice in a row is the nag this rule exists to avoid; a folder the player
        // cleared on purpose is not a loss at all.
        return reason == facts.lastAsk ? Ask.NONE : reason;
    }
}
