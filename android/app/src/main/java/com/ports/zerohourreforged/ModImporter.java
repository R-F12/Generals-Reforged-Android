/*
 * ModImporter for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;

/**
 * The Android half of importing a mod: it reads the file a player picked, and hands the bytes to
 * {@link ModImport}, which does the unpacking and the checks.
 *
 * <p>Two entry points, one per button on the Home page. {@link #importArchive} takes the
 * {@code content://} URI the system file picker returns - the Storage Access Framework's grant is
 * enough to read it, so importing a zip needs no storage permission of its own - and
 * {@link #importFolder} takes the real path {@link GameFolderPickerActivity} returns.
 *
 * <p>Both block on the copy, so both are called from a worker thread; {@link SetupActivity} owns
 * that thread and posts the {@link Outcome} back to the UI. Nothing here touches a view.
 */
public final class ModImporter {

    private static final String TAG = "GeneralsAndroid";

    private ModImporter() {
    }

    /** How an import ended: the installed name, or why nothing was installed. */
    public static final class Outcome {

        /** Whether a mod was installed. */
        public final boolean ok;

        /** The name the mod took in the list, or the name that was picked when it failed. */
        public final String name;

        /** Files and bytes written; both zero when nothing was installed. */
        public final int files;
        public final long bytes;

        /** Why it failed, or null when it did not. */
        public final ModImport.Reason reason;

        /** Log detail, never shown to the player. */
        public final String detail;

        private Outcome(boolean ok, String name, int files, long bytes,
                        ModImport.Reason reason, String detail) {
            this.ok = ok;
            this.name = name;
            this.files = files;
            this.bytes = bytes;
            this.reason = reason;
            this.detail = detail;
        }

        static Outcome installed(ModImport.Result result) {
            return new Outcome(true, result.name, result.files, result.bytes, null, "");
        }

        static Outcome refused(String name, ModImport.Reason reason, String detail) {
            return new Outcome(false, name, 0, 0, reason, detail);
        }
    }

    /**
     * Imports the file the player picked: a {@code .zip} is unpacked, a {@code .big} is copied.
     *
     * @param uri what {@code ACTION_OPEN_DOCUMENT} returned. Its read grant is enough.
     */
    public static Outcome importArchive(Context context, Uri uri) {
        if (context == null || uri == null) {
            return Outcome.refused("", ModImport.Reason.BROKEN, "no file was returned");
        }
        final String name = displayName(context.getContentResolver(), uri);
        final File root = ModsStore.userDataRoot();
        try (InputStream content = context.getContentResolver().openInputStream(uri)) {
            if (content == null) {
                return Outcome.refused(name, ModImport.Reason.BROKEN, "the file could not be opened");
            }
            final ModImport.Result result = ModImport.importArchive(content, name, root);
            Log.i(TAG, "MOD_IMPORT: installed " + result.name + " from " + name
                    + " (" + result.files + " files, " + result.bytes + " bytes)");
            return Outcome.installed(result);
        } catch (ModImport.Refused e) {
            Log.w(TAG, "MOD_IMPORT: refused " + name + ": " + e.reason + ": " + e.getMessage());
            return Outcome.refused(name, e.reason, e.getMessage());
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "MOD_IMPORT: failed on " + name, e);
            return Outcome.refused(name, ModImport.Reason.BROKEN, String.valueOf(e.getMessage()));
        }
    }

    /**
     * Imports a folder the player picked, as a mod of that folder's own name.
     *
     * @param folder the real path {@link GameFolderPickerActivity} returned.
     */
    public static Outcome importFolder(Context context, File folder) {
        if (folder == null) {
            return Outcome.refused("", ModImport.Reason.BROKEN, "no folder was returned");
        }
        final File root = ModsStore.userDataRoot();
        try {
            final ModImport.Result result = ModImport.importFolder(folder, root);
            Log.i(TAG, "MOD_IMPORT: installed " + result.name + " from folder " + folder
                    + " (" + result.files + " files, " + result.bytes + " bytes)");
            return Outcome.installed(result);
        } catch (ModImport.Refused e) {
            Log.w(TAG, "MOD_IMPORT: refused folder " + folder + ": " + e.reason + ": "
                    + e.getMessage());
            return Outcome.refused(folder.getName(), e.reason, e.getMessage());
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "MOD_IMPORT: failed on folder " + folder, e);
            return Outcome.refused(folder.getName(), ModImport.Reason.BROKEN,
                    String.valueOf(e.getMessage()));
        }
    }

    /** The one sentence a refusal is drawn as, for the reason it carries. */
    public static int reasonText(ModImport.Reason reason) {
        if (reason == null) {
            return R.string.mods_import_reason_broken;
        }
        switch (reason) {
            case UNSUPPORTED:
                return R.string.mods_import_reason_unsupported;
            case UNSAFE:
                return R.string.mods_import_reason_unsafe;
            case TOO_LARGE:
                return R.string.mods_import_reason_too_large;
            case BROKEN:
            default:
                return R.string.mods_import_reason_broken;
        }
    }

    /**
     * The name the picker showed for a document.
     *
     * <p>{@code OpenableColumns.DISPLAY_NAME} is the name the player saw, which is what the mod
     * should be called; the URI's last segment is the fallback for a provider that does not answer
     * the query, and it is only used to decide whether the file is a zip.
     */
    private static String displayName(ContentResolver resolver, Uri uri) {
        try (Cursor cursor = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                final int column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (column >= 0) {
                    final String name = cursor.getString(column);
                    if (name != null && !name.trim().isEmpty()) {
                        return name;
                    }
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "MOD_IMPORT: no display name for " + uri, e);
        }
        final String last = uri.getLastPathSegment();
        return last == null ? "" : last;
    }
}
