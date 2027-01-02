/*
 * StorageTests for Zero Hour Reforged (Android)
 * Copyright 2026 İlyas Akın
 * GPL-3.0-or-later
 */
package com.ports.zerohourreforged;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Host tests for the Android storage rules: the three storage roots, the install-folder validator
 * over real directories, the shared layout contract with the C++ engine, the arguments the launcher
 * hands SDL's native entry point, and the directory probe.
 *
 * <p>No JUnit and no Android types: these are the classes that decide what the engine is rooted at
 * and where user files go, they are pure Java on purpose, and a rule that can only be checked on a
 * device is a rule that is not checked.  Run with
 * {@code GeneralsMD/Code/Tests/run_android_storage_tests.sh}.
 */
public final class StorageTests {

    private static int passed;
    private static int failed;

    private StorageTests() {
    }

    public static void main(String[] args) {
        appStorage();
        folderValidator();
        baseGameAutoDetection();
        gameFolderPaths();
        sharedInstallLayouts();
        launchArguments();
        gameLanguage();
        cameraLimits();
        frameRateLimits();
        storageAsk();
        onlineAccountFile();
        onlineSignOut();
        displayResolution();
        displayScaling();
        graphicsQuality();
        mods();
        modStack();
        modImport();
        buildIntegrity();
        gameFileSync();
        optionsIni();
        storagePreflight();
        bigArchive();
        gameDataRequirements();
        userDataMigration();
        reforgedArt();
        reforgedArtLaunchAndCache();
        logFiles();
        systemSummary();
        graphicsFrameReport();
        gameRunJournal();
        gameRunSession();

        System.out.println();
        System.out.println(passed + " passed, " + failed + " failed");
        if (failed != 0) {
            System.exit(1);
        }
    }

    // --- The three storage roots ----------------------------------------------------------

    private static void appStorage() {
        section("AppStorage: application, selected-game and user-data roots");

        File files = new File("/storage/emulated/0/Android/data/pkg/files");
        check("the overlay is application storage", AppStorage.overlayDir(files).getPath()
                .equals(files.getPath() + "/Assets"), AppStorage.overlayDir(files));
        check("logs are application storage", AppStorage.logsDir(files).getName().equals("logs"),
                AppStorage.logsDir(files));
        check("config is application storage", AppStorage.configDir(files).getName().equals("config"),
                AppStorage.configDir(files));
        check("the app directories include the root and its three owners",
                AppStorage.appDirectories(files).size() == 4, AppStorage.appDirectories(files));

        File shared = new File("/storage/emulated/0");
        File userData = AppStorage.userDataRoot(shared);
        check("user data is 0/Documents/Generals/Reforged", userData.getPath()
                .equals("/storage/emulated/0/Documents/Generals/Reforged"), userData);
        check("the user-data root is below Documents",
                userData.getParentFile().getParentFile().getName().equals("Documents"), userData);
        check("the user-data root's grandparent is the shared storage root",
                userData.getParentFile().getParentFile().getParentFile().equals(shared), userData);
        List<File> userDirs = AppStorage.userDataDirectories(shared);
        check("the user-data layout has the root, four engine folders and art",
                userDirs.size() == 6, userDirs);
        for (String name : AppStorage.USER_DATA_SUBDIRECTORIES) {
            check("user data holds " + name,
                    new File(userData, name).isDirectory() || userDirs.contains(new File(userData, name)),
                    name);
        }

        check("a child is under its parent",
                AppStorage.isUnder(new File("/a/b/c"), new File("/a/b")), "");
        check("a sibling with the same prefix is not under it",
                !AppStorage.isUnder(new File("/a/bc"), new File("/a/b")), "");

        check("a safe asset path is accepted", AppStorage.isSafeRelativeAssetPath("Data/INI/a.ini"), "");
        check("an absolute asset path is refused", !AppStorage.isSafeRelativeAssetPath("/etc/passwd"), "");
        check("a .. segment is refused", !AppStorage.isSafeRelativeAssetPath("Data/../x"), "");
        check("a backslash is refused", !AppStorage.isSafeRelativeAssetPath("Data\\x"), "");
    }

    // --- The install-folder validator over real directories -------------------------------

    private static void folderValidator() {
        section("GameFolderValidator: real installation folders");

        File base = tempDirectory("zh-validator");
        File zh = new File(base, "Zero Hour");
        make(zh, "INIZH.big", "Textures.big", "Terrain.big");
        check("Zero Hour with the base game is OK",
                GameFolderValidator.validate(zh).result == GameFolderValidator.Result.OK, "");

        File zhGenerals = new File(base, "ZH_Generals");
        make(zhGenerals, "INIZH.big", "ZH_Generals/Textures.big", "ZH_Generals/Terrain.big");
        check("the base game in ZH_Generals is OK",
                GameFolderValidator.validate(zhGenerals).result == GameFolderValidator.Result.OK, "");

        File siblingParent = new File(base, "sibling");
        make(new File(siblingParent, "Command & Conquer Generals"), "Textures.big", "Terrain.big");
        make(new File(siblingParent, "Zero Hour"), "INIZH.big");
        check("a sibling Command & Conquer Generals is OK",
                GameFolderValidator.validate(new File(siblingParent, "Zero Hour")).result
                        == GameFolderValidator.Result.OK, "");

        File firstDecade = new File(base, "first-decade");
        make(firstDecade, "INIZH.big", "Command & Conquer(tm) Generals/Textures.big",
                "Command & Conquer(tm) Generals/Terrain.big");
        check("a First Decade subfolder is OK",
                GameFolderValidator.validate(firstDecade).result == GameFolderValidator.Result.OK, "");

        File zhOnly = new File(base, "zh-only");
        make(zhOnly, "INIZH.big");

        File badArchive = new File(base, "bad-archive");
        make(badArchive, "INIZH.big", "Terrain.big");
        write(new File(badArchive, "Textures.big"), "not a BIGF archive");
        check("a Textures.big that is not a BIGF archive is still detected",
                GameFolderValidator.validate(badArchive).result == GameFolderValidator.Result.OK, "");

        File missingWater = new File(base, "missing-water");
        make(missingWater, "INIZH.big", "Terrain.big");
        writeBig(new File(missingWater, "Textures.big"), "Art/Textures/Other.dds");
        check("a Textures.big without TWWater01.dds is still detected",
                GameFolderValidator.validate(missingWater).result == GameFolderValidator.Result.OK, "");

        File missingTerrain = new File(base, "missing-terrain");
        make(missingTerrain, "INIZH.big", "Textures.big");
        new File(missingTerrain, "Terrain.big").delete();
        GameFolderValidator.Verdict noTerrainVerdict = GameFolderValidator.validate(missingTerrain);
        check("a base game without Terrain.big is NO_BASE_GAME",
                noTerrainVerdict.result == GameFolderValidator.Result.NO_BASE_GAME,
                noTerrainVerdict.result);
        check("a base game without Terrain.big is not entered",
                !noTerrainVerdict.isComplete(), "");
        check("a base game without Terrain.big is still mountable on its own",
                noTerrainVerdict.isLaunchable(), "");

        // Zero Hour detection is presence-only.  A parsable INIZH.big that lacks GameData.ini,
        // an unparseable file and the reported 2264924160-entry header are all accepted.
        File badIni = new File(base, "bad-ini");
        make(badIni, "Textures.big", "Terrain.big");
        writeBig(new File(badIni, "INIZH.big"), "Data/INI/Other.ini");
        check("Zero Hour is detected without GameData.ini",
                GameDataRequirements.zeroHour(badIni).ok(),
                GameDataRequirements.zeroHour(badIni).detail);
        check("a Zero Hour core without GameData.ini still has a valid base game",
                GameFolderValidator.validate(badIni).result == GameFolderValidator.Result.OK, "");

        File unparseable = new File(base, "unparseable-inizh");
        make(unparseable, "Textures.big", "Terrain.big");
        write(new File(unparseable, "INIZH.big"), "not a BIGF archive");
        check("an unparseable INIZH.big is still a detected Zero Hour core",
                GameFolderValidator.validate(unparseable).result == GameFolderValidator.Result.OK, "");

        File unusualCount = new File(base, "unusual-count-inizh");
        make(unusualCount, "Textures.big", "Terrain.big");
        writeBigHeader(new File(unusualCount, "INIZH.big"), 12L, 2264924160L);
        check("an implausible INIZH.big entry count is not rejected",
                GameFolderValidator.validate(unusualCount).result == GameFolderValidator.Result.OK, "");

        GameFolderValidator.Verdict zhOnlyVerdict = GameFolderValidator.validate(zhOnly);
        check("Zero Hour without the base game is NO_BASE_GAME",
                zhOnlyVerdict.result == GameFolderValidator.Result.NO_BASE_GAME,
                zhOnlyVerdict.result);
        check("Zero Hour without the base game is not entered", !zhOnlyVerdict.isComplete(), "");
        check("the gate and isComplete() are one answer", !zhOnlyVerdict.isOk(), "");
        check("the Zero Hour core is still mountable without the base game",
                zhOnlyVerdict.isLaunchable(), "");
        check("a complete installation has no warning",
                GameFolderValidator.validate(zh).isComplete(), "");
        check("a complete installation is entered", GameFolderValidator.validate(zh).isOk(), "");

        File empty = new File(base, "empty");
        empty.mkdirs();
        check("an empty folder is NO_ZERO_HOUR",
                GameFolderValidator.validate(empty).result
                        == GameFolderValidator.Result.NO_ZERO_HOUR, "");

        check("a missing folder is NOT_A_FOLDER",
                GameFolderValidator.validate(new File(base, "missing")).result
                        == GameFolderValidator.Result.NOT_A_FOLDER, "");

        File generals = new File(base, "generals");
        make(generals, "Textures.big", "Terrain.big");
        check("a separately chosen Generals folder completes Zero Hour",
                GameFolderValidator.validate(zhOnly, generals).result
                        == GameFolderValidator.Result.OK, "");
        check("a separately chosen folder is a Generals folder",
                GameFolderValidator.isGeneralsFolder(generals), "");

        File lower = new File(base, "lower");
        make(lower, "inizh.big", "textures.big", "terrain.big");
        check("names are matched without regard to case",
                GameFolderValidator.validate(lower).result == GameFolderValidator.Result.OK, "");
    }

    // --- The base game's folder is found, not asked for -------------------------------------

    private static void baseGameAutoDetection() {
        section("GameFolderValidator: the base game is found without a second picker");

        File base = tempDirectory("zh-auto-base");
        File zh = new File(base, "Zero Hour");
        make(zh, "INIZH.big");
        File zGenerals = new File(zh, "Z_Generals");
        make(zGenerals, "Textures.big", "Terrain.big");
        check("a Z_Generals subfolder completes Zero Hour",
                GameFolderValidator.validate(zh).result == GameFolderValidator.Result.OK, "");
        check("Z_Generals is the folder the launcher records",
                zGenerals.equals(GameFolderValidator.findBaseGameFolder(zh)),
                GameFolderValidator.findBaseGameFolder(zh));

        File root = new File(base, "arbitrary");
        File namedZh = new File(root, "Zero Hour");
        make(namedZh, "INIZH.big");
        File anything = new File(namedZh, "Generals Data");
        make(anything, "Textures.big", "Terrain.big");
        check("the folder's name is evidence of nothing: Textures.big decides",
                anything.equals(GameFolderValidator.findBaseGameFolder(namedZh)),
                GameFolderValidator.findBaseGameFolder(namedZh));

        File siblingRoot = new File(base, "sibling-z");
        File siblingZh = new File(siblingRoot, "Zero Hour");
        make(siblingZh, "INIZH.big");
        File sibling = new File(siblingRoot, "Z_Generals");
        make(sibling, "Textures.big", "Terrain.big");
        check("a sibling Z_Generals is found",
                sibling.equals(GameFolderValidator.findBaseGameFolder(siblingZh)),
                GameFolderValidator.findBaseGameFolder(siblingZh));

        File onlyTextures = new File(base, "only-textures");
        make(onlyTextures, "INIZH.big", "Z_Generals/Textures.big");
        check("a folder with only Textures.big is not handed to the engine as -generals",
                GameFolderValidator.findBaseGameFolder(onlyTextures) == null,
                GameFolderValidator.findBaseGameFolder(onlyTextures));

        File noBase = new File(base, "no-base");
        make(noBase, "INIZH.big");
        check("no base game anywhere is null",
                GameFolderValidator.findBaseGameFolder(noBase) == null, "");
        check("no Zero Hour folder is null",
                GameFolderValidator.findBaseGameFolder(null) == null, "");
    }

    private static void gameFolderPaths() {
        section("GameFolderPath: the selected folder is canonical");

        File root = tempDirectory("zh-paths");
        File game = new File(root, "Generals");
        game.mkdirs();
        check("a selected path is canonicalized",
                GameFolderPath.resolve(game.getAbsolutePath(), root).equals(GameFolderPath.canonical(game)), "");
        check("a SAF URI is not converted to a path",
                GameFolderPath.resolve("content://com.android.externalstorage.documents/tree/primary%3AGenerals", root) == null,
                "");
        check("a SAF URI is detected", GameFolderPath.isSafUri("content://provider/tree/primary%3AGenerals"), "");

        File duplicate = new File(root, "storage/Generals");
        duplicate.mkdirs();
        check("a duplicated storage prefix is repaired",
                GameFolderPath.resolve(duplicate.getAbsolutePath(), root).equals(GameFolderPath.canonical(game)),
                GameFolderPath.resolve(duplicate.getAbsolutePath(), root));
    }

    private static void sharedInstallLayouts() {
        section("GameFolderValidator: the layouts PosixInstallRoot.cpp also checks");

        String path = System.getenv("ZH_INSTALL_CASES_FILE");
        if (path == null || path.isEmpty()) {
            check("ZH_INSTALL_CASES_FILE names the shared cases", false, path);
            return;
        }
        int cases = 0;
        try (BufferedReader reader = new BufferedReader(new FileReader(path))) {
            String line;
            int lineNumber = 0;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (line.trim().isEmpty() || line.startsWith("#")) {
                    continue;
                }
                String[] columns = line.split("\t", -1);
                if (columns.length != 3) {
                    check("case " + lineNumber + " has three columns", false, line);
                    continue;
                }
                GameFolderValidator.Result expected = GameFolderValidator.Result.valueOf(columns[0]);
                String root = columns[1];
                File base = tempDirectory("zh-case-" + lineNumber);
                boolean listedTerrain = columns[2].toLowerCase(java.util.Locale.ROOT).contains("terrain.big");
                for (String file : columns[2].split(";")) {
                    if (!file.isEmpty()) {
                        make(base, file);
                        if (!listedTerrain && file.toLowerCase(java.util.Locale.ROOT).endsWith("textures.big")) {
                            File terrain = new File(base, file.substring(0,
                                    file.length() - "Textures.big".length()) + "Terrain.big");
                            terrain.delete();
                        }
                    }
                }
                File rootDir = "-".equals(root) ? base : new File(base, root);
                GameFolderValidator.Verdict verdict = GameFolderValidator.validate(rootDir);
                check("case " + lineNumber + ": " + columns[2] + " -> " + expected,
                        verdict.result == expected, verdict.result);
                cases++;
            }
        } catch (IOException e) {
            check("the shared cases file reads", false, e);
            return;
        }
        check("the shared cases file holds the whole contract", cases == 21, cases);
    }

    // --- The picture cap's ladder ----------------------------------------------------------

    private static void frameRateLimits() {
        section("FrameRateLimits: the picture cap the engine's phone box offers");

        check("five positions, 144 down to 30",
                FrameRateLimits.entries() == 5
                        && FrameRateLimits.rateAt(0) == 144
                        && FrameRateLimits.rateAt(1) == 120
                        && FrameRateLimits.rateAt(2) == 90
                        && FrameRateLimits.rateAt(3) == 60
                        && FrameRateLimits.rateAt(4) == 30,
                FrameRateLimits.entries());

        check("the levels are the engine's own: 144 is 2, 120 is 3, 60 is 4, 30 is 7, 90 is 8",
                FrameRateLimits.levelAt(0) == 2
                        && FrameRateLimits.levelAt(1) == 3
                        && FrameRateLimits.levelAt(2) == 8
                        && FrameRateLimits.levelAt(3) == 4
                        && FrameRateLimits.levelAt(4) == 7,
                FrameRateLimits.levelAt(2));

        boolean roundTrips = true;
        for (int entry = 0; entry < FrameRateLimits.entries(); entry++) {
            roundTrips = roundTrips
                    && FrameRateLimits.entryOf(FrameRateLimits.levelAt(entry)) == entry
                    && FrameRateLimits.rateOf(FrameRateLimits.levelAt(entry))
                            == FrameRateLimits.rateAt(entry);
        }
        check("every position names its own level and back", roundTrips, "");

        check("the bar opens on 60, the level the launcher defaults to",
                FrameRateLimits.entryOf(FrameRateLimits.DEFAULT) == 3
                        && FrameRateLimits.rateOf(FrameRateLimits.DEFAULT) == 60,
                FrameRateLimits.DEFAULT);

        check("a level the phone box has no row for reads as 60: off, 240, 180 and 165",
                FrameRateLimits.normalise(0) == FrameRateLimits.DEFAULT
                        && FrameRateLimits.normalise(1) == FrameRateLimits.DEFAULT
                        && FrameRateLimits.normalise(5) == FrameRateLimits.DEFAULT
                        && FrameRateLimits.normalise(6) == FrameRateLimits.DEFAULT
                        && FrameRateLimits.normalise(-1) == FrameRateLimits.DEFAULT
                        && FrameRateLimits.normalise(99) == FrameRateLimits.DEFAULT,
                FrameRateLimits.normalise(1));

        check("and a row it has stays, 30 included",
                FrameRateLimits.normalise(2) == 2
                        && FrameRateLimits.normalise(8) == 8
                        && FrameRateLimits.normalise(7) == 7,
                FrameRateLimits.normalise(7));

        check("a position past either end is the end",
                FrameRateLimits.levelAt(-5) == FrameRateLimits.levelAt(0)
                        && FrameRateLimits.rateAt(99) == FrameRateLimits.rateAt(4),
                FrameRateLimits.rateAt(99));

        final String root = System.getenv("ZH_REPO_ROOT");
        if (root == null || root.isEmpty()) {
            System.out.println("  ..   ZH_REPO_ROOT is not set, the engine's ladder was not read");
            return;
        }
        final String catalog = readWhole(new File(root,
                "GeneralsMD/Code/GameEngine/Source/Common/OptionsCatalog.cpp"));
        final String header = readWhole(new File(root,
                "GeneralsMD/Code/GameEngine/Include/Common/OptionsCatalog.h"));
        if (catalog == null || header == null) {
            check("the engine's catalogue and header read", false, root);
            return;
        }
        final java.util.Map<String, Integer> levels = new java.util.HashMap<>();
        final java.util.regex.Matcher named = java.util.regex.Pattern
                .compile("FRAME_RATE_LIMIT_([A-Z0-9_]+)\\s*=\\s*(\\d+)").matcher(header);
        while (named.find()) {
            levels.put("FRAME_RATE_LIMIT_" + named.group(1), Integer.valueOf(named.group(2)));
        }
        final java.util.List<Integer> rates = numberList(catalog, "TheFrameRateLimits", levels);
        final java.util.List<Integer> box = numberList(catalog, "ThePhoneFrameRateLimitEntries", levels);
        check("the engine's table was read", rates.size() == 9 && !box.isEmpty(), rates);

        boolean sameRates = rates.size() > FrameRateLimits.levelAt(FrameRateLimits.entries() - 1);
        for (int entry = 0; entry < FrameRateLimits.entries() && sameRates; entry++) {
            final int level = FrameRateLimits.levelAt(entry);
            sameRates = level < rates.size()
                    && rates.get(level) == FrameRateLimits.rateAt(entry)
                    && FrameRateLimits.rateOf(level) == rates.get(level);
        }
        check("every rate on the bar is the engine's own for that level", sameRates, rates);

        boolean sameBox = box.size() == FrameRateLimits.entries();
        for (int entry = 0; entry < box.size() && sameBox; entry++) {
            sameBox = box.get(entry) == FrameRateLimits.levelAt(entry);
        }
        check("the bar's positions are the phone box's rows, in the box's order", sameBox, box);
    }

    /** The numbers of {@code name[] = { 0, 1, FRAME_RATE_LIMIT_90 }} with the header's names resolved. */
    private static java.util.List<Integer> numberList(String text, String name,
            java.util.Map<String, Integer> named) {
        final java.util.List<Integer> found = new java.util.ArrayList<>();
        final java.util.regex.Matcher list = java.util.regex.Pattern
                .compile(name + "\\s*\\[[^]]*]\\s*=\\s*\\{([^}]*)}").matcher(text);
        if (!list.find()) {
            return found;
        }
        final java.util.regex.Matcher word = java.util.regex.Pattern
                .compile("(-?\\d+|FRAME_RATE_LIMIT_[A-Z0-9_]+)").matcher(list.group(1));
        while (word.find()) {
            final String token = word.group(1);
            final Integer value = token.startsWith("FRAME_RATE_LIMIT_")
                    ? named.get(token) : Integer.valueOf(token);
            if (value == null) {
                System.out.println("  ..   " + token + " has no number in the header");
                return new java.util.ArrayList<>();
            }
            found.add(value);
        }
        return found;
    }

    // --- The camera rows' ladders ---------------------------------------------------------

    private static void cameraLimits() {
        section("CameraLimits: the two ladders the camera rows offer");

        check("a missing value is the game's own range",
                CameraLimits.normaliseZoomOut(0) == CameraLimits.DEFAULT
                        && CameraLimits.normaliseZoomOut(CameraLimits.DEFAULT) == CameraLimits.DEFAULT,
                Integer.toString(CameraLimits.normaliseZoomOut(0)));
        check("a value below the game's own range cannot shrink a map's framing",
                CameraLimits.normaliseZoomOut(10) == CameraLimits.ZOOM_OUT_MIN,
                Integer.toString(CameraLimits.normaliseZoomOut(10)));
        check("a value above the ladder stops at its top",
                CameraLimits.normaliseZoomOut(900) == CameraLimits.ZOOM_OUT_MAX
                        && CameraLimits.normaliseZoomIn(900) == CameraLimits.ZOOM_IN_MAX, "");
        check("values snap to the 25% steps",
                CameraLimits.normaliseZoomOut(137) == 125 && CameraLimits.normaliseZoomOut(288) == 300, "");
        check("the zoom-in ladder reaches closer than the game's own range",
                CameraLimits.ZOOM_IN_MIN < CameraLimits.DEFAULT
                        && CameraLimits.normaliseZoomIn(200) == 200, "");
        check("a row's steps count fits its range",
                CameraLimits.steps(CameraLimits.ZOOM_OUT_MIN, CameraLimits.ZOOM_OUT_MAX) == 8
                        && CameraLimits.steps(CameraLimits.ZOOM_IN_MIN, CameraLimits.ZOOM_IN_MAX) == 10, "");
        check("100% is recognised as the game's own, so no switch is passed",
                CameraLimits.isDefault(CameraLimits.DEFAULT)
                        && !CameraLimits.isDefault(CameraLimits.ZOOM_OUT_MAX), "");
    }

    // --- The arguments the launcher hands the engine --------------------------------------

    private static void launchArguments() {
        section("LaunchArguments: -root and -generals");

        String[] both = LaunchArguments.forEngine(null, "/games/Zero Hour", "/games/Generals");
        check("the Zero Hour folder and the base game are four arguments before the render size",
                both.length == 8, Arrays.toString(both));
        check("the Zero Hour folder follows -root", both[0].equals("-root")
                && both[1].equals("/games/Zero Hour"), Arrays.toString(both));
        check("the base game follows -generals", both[2].equals("-generals")
                && both[3].equals("/games/Generals"), Arrays.toString(both));
        check("the automatic render size follows the folders",
                both[4].equals("-xres") && both[5].equals("auto")
                        && both[6].equals("-yres") && both[7].equals("auto"),
                Arrays.toString(both));
        check("a path with spaces stays one argument", both[1].contains(" "), both[1]);
        check("the arguments are recognised", LaunchArguments.hasRootOption(both)
                && LaunchArguments.hasGeneralsOption(both), "");

        String[] extra = LaunchArguments.forEngine("-headless", "/games/Zero Hour");
        check("a developer argument comes first", extra[0].equals("-headless")
                && extra[1].equals("-root") && extra[2].equals("/games/Zero Hour"),
                Arrays.toString(extra));

        String[] explicit = LaunchArguments.forEngine("-root /explicit", "/games/Zero Hour");
        check("an explicit -root in the extras wins",
                Arrays.toString(explicit).equals("[-root, /explicit, -xres, auto, -yres, auto]"),
                Arrays.toString(explicit));
        check("an explicit -root is not duplicated by the stored folder",
                Collections.frequency(Arrays.asList(explicit), "-root") == 1,
                Arrays.toString(explicit));

        String[] sized = LaunchArguments.forEngine(null, "/games/Zero Hour", null, "1280x720");
        check("a render size follows the folder as -xres <w> -yres <h>",
                Arrays.toString(sized).equals("[-root, /games/Zero Hour, -xres, 1280, -yres, 720]"),
                Arrays.toString(sized));

        String[] automatic = LaunchArguments.forEngine(null, "/games/Zero Hour", null, "auto");
        check("Automatic is passed on as -xres auto -yres auto",
                Arrays.toString(automatic).equals("[-root, /games/Zero Hour, -xres, auto, -yres, auto]"),
                Arrays.toString(automatic));
        check("Automatic is not translated into a fixed size here",
                !Arrays.asList(automatic).contains("800") && !Arrays.asList(automatic).contains("600"),
                Arrays.toString(automatic));

        String[] unset = LaunchArguments.forEngine(null, "/games/Zero Hour", null, null);
        check("an unset resolution is Automatic", Arrays.toString(unset).equals(Arrays.toString(automatic)),
                Arrays.toString(unset));

        String[] unknown = LaunchArguments.forEngine(null, "/games/Zero Hour", null, "1234x567");
        check("a size the launcher does not offer is Automatic",
                Arrays.toString(unknown).equals(Arrays.toString(automatic)), Arrays.toString(unknown));

        String[] pair = LaunchArguments.forEngine(null, "/games/Zero Hour", null, "1920x1080");
        check("a manual size keeps both numbers, as one pair",
                Arrays.toString(pair).equals("[-root, /games/Zero Hour, -xres, 1920, -yres, 1080]"),
                Arrays.toString(pair));

        String[] overridden = LaunchArguments.forEngine("-xres 800", "/games/Zero Hour", null, "1920x1080");
        check("a developer's own -xres wins over the launcher's",
                Arrays.toString(overridden).equals("[-xres, 800, -root, /games/Zero Hour]"),
                Arrays.toString(overridden));

        String[] overriddenAuto = LaunchArguments.forEngine("-yres 600", "/games/Zero Hour", null, "auto");
        check("a developer's own -yres wins over Automatic too",
                Arrays.toString(overriddenAuto).equals("[-yres, 600, -root, /games/Zero Hour]"),
                Arrays.toString(overriddenAuto));

        // The camera rows: percentages of the game's own range.  100% is the game's own range and is
        // passed as no switch at all, which is why the exact-equality checks above - written before
        // these rows existed - still hold for a player who never opens them.
        String[] cameraDefault = LaunchArguments.forEngine(null, "/games/Zero Hour", null, "auto",
                CameraLimits.DEFAULT, CameraLimits.DEFAULT);
        check("camera rows at 100% add no switch",
                Arrays.toString(cameraDefault).equals(Arrays.toString(automatic)),
                Arrays.toString(cameraDefault));

        String[] camera = LaunchArguments.forEngine(null, "/games/Zero Hour", null, "auto", 150, 200);
        check("the camera rows follow the render size as -cameraZoomOut/-cameraZoomIn",
                Arrays.toString(camera).equals("[-root, /games/Zero Hour, -xres, auto, -yres, auto, "
                        + "-cameraZoomOut, 150, -cameraZoomIn, 200]"),
                Arrays.toString(camera));

        String[] cameraOneRow = LaunchArguments.forEngine(null, "/games/Zero Hour", null, "auto", 300, 100);
        check("a row left at 100% is left out on its own",
                Arrays.toString(cameraOneRow).equals("[-root, /games/Zero Hour, -xres, auto, "
                        + "-yres, auto, -cameraZoomOut, 300]"),
                Arrays.toString(cameraOneRow));

        String[] cameraDeveloper = LaunchArguments.forEngine("-cameraZoomOut 200", "/games/Zero Hour",
                null, "auto", 150, 100);
        check("a developer's own -cameraZoomOut wins over the row",
                Collections.frequency(Arrays.asList(cameraDeveloper), "-cameraZoomOut") == 1
                        && Arrays.asList(cameraDeveloper).get(1).equals("200"),
                Arrays.toString(cameraDeveloper));

        String[] cameraClamped = LaunchArguments.forEngine(null, "/games/Zero Hour", null, "auto", 900, 1);
        check("a percentage outside the ladder is clamped into it",
                Arrays.toString(cameraClamped).equals("[-root, /games/Zero Hour, -xres, auto, "
                        + "-yres, auto, -cameraZoomOut, 300, -cameraZoomIn, 50]"),
                Arrays.toString(cameraClamped));

        // The Home page's two checkboxes: bare switches that follow the camera, each only when on.
        String[] switches = LaunchArguments.forEngine(null, "/games/Zero Hour", null, "auto",
                CameraLimits.DEFAULT, CameraLimits.DEFAULT, true, true);
        check("the Home page switches follow the camera as -quickstart -nologo",
                Arrays.toString(switches).equals("[-root, /games/Zero Hour, -xres, auto, -yres, auto, "
                        + "-quickstart, -nologo]"),
                Arrays.toString(switches));

        String[] quickOnly = LaunchArguments.forEngine(null, "/games/Zero Hour", null, "auto",
                CameraLimits.DEFAULT, CameraLimits.DEFAULT, true, false);
        check("Quick start alone adds only -quickstart",
                Arrays.toString(quickOnly).equals("[-root, /games/Zero Hour, -xres, auto, -yres, auto, "
                        + "-quickstart]"),
                Arrays.toString(quickOnly));

        String[] bothOff = LaunchArguments.forEngine(null, "/games/Zero Hour", null, "auto",
                CameraLimits.DEFAULT, CameraLimits.DEFAULT, false, false);
        check("both checkboxes off leave the command line unchanged",
                Arrays.toString(bothOff).equals("[-root, /games/Zero Hour, -xres, auto, -yres, auto]"),
                Arrays.toString(bothOff));

        String[] developerSwitch = LaunchArguments.forEngine("-quickstart", "/games/Zero Hour", null,
                "auto", CameraLimits.DEFAULT, CameraLimits.DEFAULT, true, false);
        check("a developer's own -quickstart wins over the checkbox",
                Collections.frequency(Arrays.asList(developerSwitch), "-quickstart") == 1,
                Arrays.toString(developerSwitch));

        // The Menu layout row: the horizontal layout is the engine's own default and adds no switch,
        // so only the vertical one reaches the command line, and only once.
        String[] menusTop = LaunchArguments.forEngine(null, "/games/Zero Hour", null, "auto",
                CameraLimits.DEFAULT, CameraLimits.DEFAULT, false, false, null, null,
                LaunchArguments.MENU_LAYOUT_HORIZONTAL);
        check("the horizontal menu layout leaves the command line unchanged",
                Arrays.toString(menusTop).equals("[-root, /games/Zero Hour, -xres, auto, -yres, auto]"),
                Arrays.toString(menusTop));
        String[] menusSide = LaunchArguments.forEngine(null, "/games/Zero Hour", null, "auto",
                CameraLimits.DEFAULT, CameraLimits.DEFAULT, false, false, null, null,
                LaunchArguments.MENU_LAYOUT_VERTICAL);
        check("the vertical menu layout is -menuLayout vertical",
                Arrays.toString(menusSide).equals("[-root, /games/Zero Hour, -xres, auto, -yres, auto, "
                        + "-menuLayout, vertical]"),
                Arrays.toString(menusSide));
        check("the vertical layout is read back off the line",
                LaunchArguments.MENU_LAYOUT_VERTICAL.equals(LaunchArguments.menuLayoutOf(menusSide)),
                LaunchArguments.menuLayoutOf(menusSide));
        check("a line without -menuLayout is the horizontal layout",
                LaunchArguments.MENU_LAYOUT_HORIZONTAL.equals(LaunchArguments.menuLayoutOf(menusTop)), "");
        String[] menusTwice = LaunchArguments.forEngine("-menuLayout vertical", "/games/Zero Hour", null,
                "auto", CameraLimits.DEFAULT, CameraLimits.DEFAULT, false, false, null, null,
                LaunchArguments.MENU_LAYOUT_VERTICAL);
        check("a developer's own -menuLayout wins over the row",
                Collections.frequency(Arrays.asList(menusTwice), "-menuLayout") == 1,
                Arrays.toString(menusTwice));
        check("a layout name neither of the two reads as the horizontal one",
                LaunchArguments.MENU_LAYOUT_HORIZONTAL.equals(LaunchArguments.normaliseMenuLayout("diagonal"))
                        && LaunchArguments.MENU_LAYOUT_HORIZONTAL.equals(LaunchArguments.normaliseMenuLayout(null))
                        && LaunchArguments.MENU_LAYOUT_VERTICAL.equals(LaunchArguments.normaliseMenuLayout(" Vertical ")),
                LaunchArguments.normaliseMenuLayout("diagonal"));

        // The Online page's start: the engine dials this address and opens its own login screen, so
        // the two switches are what make the online screens reach a service at all.
        String online = LaunchArguments.onlineSwitches("eu1.zerohour.gg", 7000);
        check("a server is -online host:port and -onlinelogin",
                online.equals("-online eu1.zerohour.gg:7000 -onlinelogin"), online);
        String[] onlineArguments = LaunchArguments.forEngine(online, "/games/Zero Hour");
        check("the online line is read as separate arguments, the address one of them",
                Arrays.asList(onlineArguments).containsAll(Arrays.asList("-online", "eu1.zerohour.gg:7000", "-onlinelogin")),
                Arrays.toString(onlineArguments));
        check("the online switches are recognised", LaunchArguments.hasOnlineOption(onlineArguments), "");
        check("an offline start carries no online switch",
                !LaunchArguments.hasOnlineOption(LaunchArguments.forEngine(null, "/games/Zero Hour")), "");
        check("no server is no online line", LaunchArguments.onlineSwitches(null, 7000).isEmpty()
                && LaunchArguments.onlineSwitches("", 7000).isEmpty()
                && LaunchArguments.onlineSwitches("eu1.zerohour.gg", 0).isEmpty(), "");

        // The launcher reads the login whose token the game kept and hands it over, so the engine's
        // login screen presses Login by itself instead of waiting for the player to type it again.
        String remembered = LaunchArguments.onlineSwitches("eu1.zerohour.gg", 7000, "player@example.com");
        check("a remembered login rides on the line as -onlineuser",
                remembered.equals("-online eu1.zerohour.gg:7000 -onlinelogin -onlineuser player@example.com"),
                remembered);
        String[] rememberedArguments = LaunchArguments.forEngine(remembered, "/games/Zero Hour");
        check("the login is one argument of its own",
                Arrays.asList(rememberedArguments).containsAll(
                        Arrays.asList("-onlineuser", "player@example.com")),
                Arrays.toString(rememberedArguments));
        check("a login that would split into two arguments is left out",
                LaunchArguments.onlineSwitches("eu1.zerohour.gg", 7000, "two words")
                        .equals("-online eu1.zerohour.gg:7000 -onlinelogin")
                        && LaunchArguments.onlineSwitches("eu1.zerohour.gg", 7000, "-onlinelogin")
                        .equals("-online eu1.zerohour.gg:7000 -onlinelogin")
                        && LaunchArguments.onlineSwitches("eu1.zerohour.gg", 7000, " ")
                        .equals("-online eu1.zerohour.gg:7000 -onlinelogin"), "");

        // The site sign-in's password rides on the same line once, so the engine can sign in and
        // save its own token; the log and the journal must see only the redacted form.
        String fresh = LaunchArguments.onlineSwitches("eu1.zerohour.gg", 7000, "player@example.com", "s3cret!");
        check("a fresh sign-in carries the password once",
                fresh.equals("-online eu1.zerohour.gg:7000 -onlinelogin -onlineuser player@example.com -onlinepass s3cret!"),
                fresh);
        String[] freshArguments = LaunchArguments.forEngine(fresh, "/games/Zero Hour");
        check("the password is one argument of its own",
                Arrays.asList(freshArguments).containsAll(Arrays.asList("-onlinepass", "s3cret!")),
                Arrays.toString(freshArguments));
        check("a password that would split into two arguments is left out",
                LaunchArguments.onlineSwitches("eu1.zerohour.gg", 7000, "player@example.com", "two words")
                        .equals("-online eu1.zerohour.gg:7000 -onlinelogin -onlineuser player@example.com"), "");
        check("the password is redacted from logs and the journal",
                LaunchArguments.redactOnlinePassword(fresh)
                        .equals("-online eu1.zerohour.gg:7000 -onlinelogin -onlineuser player@example.com -onlinepass ***"),
                LaunchArguments.redactOnlinePassword(fresh));
    }

    private static void onlineAccountFile() {
        section("OnlineAccountFile: the account the launcher hands the engine");

        File root = tempDirectory("zh-account");
        File file = OnlineAccountFile.of(root);
        check("the file is GameSpyLogin.ini in the user-data root",
                file != null && file.getName().equals("GameSpyLogin.ini")
                        && file.getParentFile().equals(root), file);

        check("a fresh file writes the account and the profile",
                OnlineAccountFile.writeAccount(file, "player@example.com", "Raptor"), "");
        String text = read(file);
        check("lastEmail is the account", text.contains("lastEmail = player@example.com\n"), text);
        check("lastName is the profile", text.contains("lastName = Raptor\n"), text);
        check("the account is listed with an empty password",
                text.contains("pass_player@example.com = \n"), text);
        check("the profile is listed for the account",
                text.contains("nick_player@example.com = Raptor\n"), text);
        check("the engine offers the remembered profiles", text.contains("useProfiles = yes\n"), text);

        OnlineAccountFile.Account account = OnlineAccountFile.read(file);
        check("the account reads back", account != null
                && account.login.equals("player@example.com") && "Raptor".equals(account.nick), account);

        // A password the game already saved is the game's: the launcher must not replace it.
        write(file, "lastEmail = old@example.com\n"
                + "pass_player@example.com = saved-secret\n"
                + "date_player@example.com = 2020-01-01\n");
        check("a saved password survives the write",
                OnlineAccountFile.writeAccount(file, "player@example.com", "Raptor"), "");
        text = read(file);
        check("the saved password is unchanged", text.contains("pass_player@example.com = saved-secret\n"), text);
        check("the saved password is not duplicated",
                Collections.frequency(Arrays.asList(text.split("\n")), "pass_player@example.com = saved-secret") == 1,
                text);
        check("the account's date survives too", text.contains("date_player@example.com = 2020-01-01\n"), text);

        // The login screen keeps every profile name the player has used for one account.
        write(file, "nick_player@example.com = Raptor,Hawk\n");
        check("another profile name is merged",
                OnlineAccountFile.writeAccount(file, "player@example.com", "Falcon"), "");
        text = read(file);
        check("the old profile names are kept and the new one follows",
                text.contains("nick_player@example.com = Raptor,Hawk,Falcon\n"), text);

        // A nick with spaces is a real account: the file can carry it, but -onlineuser cannot, so
        // the launcher leaves the switch off and the login screen presses Login itself.
        File spaced = OnlineAccountFile.of(tempDirectory("zh-account-spaced"));
        check("a login with a space is written", OnlineAccountFile.writeAccount(spaced, "two words", "Raptor"), "");
        check("the spaced login reads back", OnlineAccountFile.read(spaced) != null
                && "two words".equals(OnlineAccountFile.read(spaced).login), OnlineAccountFile.read(spaced));
        check("the spaced login is not a command-line switch", !OnlineAccountFile.isPlainLogin("two words"), "");

        File option = OnlineAccountFile.of(tempDirectory("zh-account-option"));
        check("an option-like login is written", OnlineAccountFile.writeAccount(option, "-onlinelogin", "Raptor"), "");
        check("an option-like login is not a command-line switch",
                !OnlineAccountFile.isPlainLogin("-onlinelogin"), "");

        // A login the engine's key = value lines cannot carry is refused, not written broken.
        File bad = OnlineAccountFile.of(tempDirectory("zh-account-bad"));
        check("a login with an equals sign is refused", !OnlineAccountFile.writeAccount(bad, "a=b", "Raptor"), "");
        check("an empty login is refused", !OnlineAccountFile.writeAccount(bad, " ", "Raptor"), "");
        check("a refused login writes no file", bad == null || !bad.isFile(), bad);

        // A profile the site did not give is still an account: the game asks for the name as before.
        File nameless = OnlineAccountFile.of(tempDirectory("zh-account-nameless"));
        check("an account without a profile is written",
                OnlineAccountFile.writeAccount(nameless, "player@example.com", null), "");
        OnlineAccountFile.Account namelessAccount = OnlineAccountFile.read(nameless);
        check("the account reads back without a profile", namelessAccount != null
                && namelessAccount.login.equals("player@example.com") && namelessAccount.nick == null,
                namelessAccount);

        // The nick_ line is the fallback when lastName is absent.
        write(file, "lastEmail = player@example.com\nnick_player@example.com = Raptor,Hawk\n");
        OnlineAccountFile.Account fromNicks = OnlineAccountFile.read(file);
        check("the first remembered profile names the account",
                fromNicks != null && "Raptor".equals(fromNicks.nick), fromNicks);
    }

    private static void onlineSignOut() {
        section("OnlineSignOut: Sign out forgets the game's session");

        File root = tempDirectory("zh-signout");
        File account = OnlineAccountFile.of(root);
        File session = new File(root, OnlineSignOut.TOKEN_DIRECTORY);
        File tokens = new File(session, OnlineSignOut.TOKEN_FILE);
        File status = new File(session, OnlineSignOut.STATUS_FILE);
        if (!session.isDirectory() && !session.mkdirs()) {
            check("the session folder is created", false, session);
        }

        write(account,
                "lastEmail = player@example.com\n"
                        + "lastName = Raptor\n"
                        + "useProfiles = yes\n"
                        + "pass_player@example.com = \n"
                        + "pass_other@example.com = other-secret\n"
                        + "nick_player@example.com = Raptor\n"
                        + "nick_other@example.com = Other\n"
                        + "date_player@example.com = 2020-01-01\n");
        write(tokens, "player@example.com = 0123456789abcdef\nother@example.com = fedcba9876543210\n");
        write(status, "state = signedin\nnick = Raptor\nrating = 1387\nwins = 74\nlosses = 54\n");

        check("signing out writes", OnlineSignOut.signOut(root, "player@example.com"), "");

        String tokenText = read(tokens);
        check("the account's token is gone", !tokenText.contains("player@example.com"), tokenText);
        check("another account's token is kept", tokenText.contains("other@example.com = fedcba9876543210"), tokenText);

        String accountText = read(account);
        check("the login screen no longer resumes the account",
                !accountText.contains("lastEmail = player@example.com"), accountText);
        check("the account's password entry is gone",
                !accountText.contains("pass_player@example.com"), accountText);
        check("the account's profile entry is gone",
                !accountText.contains("nick_player@example.com"), accountText);
        check("the account's date entry is gone",
                !accountText.contains("date_player@example.com"), accountText);
        check("the remembered profiles are turned off", accountText.contains("useProfiles = no\n"), accountText);
        check("another account's password entry is kept",
                accountText.contains("pass_other@example.com = other-secret"), accountText);
        check("another account's profile entry is kept",
                accountText.contains("nick_other@example.com = Other"), accountText);
        check("the launcher reads no account after a sign-out", OnlineAccountFile.read(account) == null, "");

        String statusText = read(status);
        check("the launcher's record says signed out", statusText.contains("state = signedout\n"), statusText);
        check("the card is gone with the session",
                !statusText.contains("nick") && !statusText.contains("rating"), statusText);

        // The engine writes the token key in lower case; a login typed with another case is the same
        // account and must not survive under a second spelling.
        write(tokens, "player@example.com = 0123456789abcdef\n");
        check("the login is matched without regard to case",
                OnlineSignOut.signOut(root, "PLAYER@EXAMPLE.COM") && read(tokens).isEmpty(), read(tokens));

        // A blank login is "sign out of everything", which is what a phone with no account on screen
        // means when it is asked to forget its sessions.
        write(tokens, "a@example.com = 1111\nb@example.com = 2222\n");
        check("a blank login forgets every session",
                OnlineSignOut.signOut(root, "") && read(tokens).isEmpty(), read(tokens));

        // A fresh installation has nothing to forget; the sign-out still leaves the record the page
        // reads as "signed out" instead of failing on files that were never written.
        File emptyRoot = tempDirectory("zh-signout-empty");
        check("a sign-out with nothing to forget still writes",
                OnlineSignOut.signOut(emptyRoot, "player@example.com"), "");
        File emptyStatus = new File(new File(emptyRoot, OnlineSignOut.TOKEN_DIRECTORY), OnlineSignOut.STATUS_FILE);
        check("the empty installation is signed out", read(emptyStatus).contains("state = signedout\n"), read(emptyStatus));
        check("no root is no sign-out", !OnlineSignOut.signOut((File) null, "player@example.com"), "");
    }

    private static void displayResolution() {
        section("DisplayResolution: the offered render sizes");

        check("Automatic is the stored default", DisplayResolution.AUTO.equals("auto"), "");
        check("an unset value is Automatic", DisplayResolution.isAuto(null), "");
        check("an unknown size is Automatic", DisplayResolution.isAuto("1234x567"), "");
        check("the offered sizes number sixteen", DisplayResolution.modes().size() == 16,
                DisplayResolution.modes().size());
        // 800x600 is the size the game's layouts were drawn at, and the engine keeps a font at its
        // designed size under it, so nothing smaller is offered - and the engine's own list
        // (RenderSizes.h, compared by run_render_sizes_test.sh) holds the same sixteen.
        boolean atOrAboveTheFloor = true;
        for (DisplayResolution.Mode mode : DisplayResolution.modes()) {
            atOrAboveTheFloor &= mode.width >= 800 && mode.height >= 600;
        }
        check("no size is under the game's 800x600 floor", atOrAboveTheFloor, "");
        check("640x480 is no longer offered", DisplayResolution.parse("640x480") == null, "");
        // The ladder runs by long side, and by area within one long side: 1280x720 then 1280x800
        // then 1280x960, 1366x768 after them, and so on down to 3840x2160.
        boolean ascending = true;
        for (int i = 1; i < DisplayResolution.modes().size(); i++) {
            DisplayResolution.Mode previous = DisplayResolution.modes().get(i - 1);
            DisplayResolution.Mode current = DisplayResolution.modes().get(i);
            final int previousSide = Math.max(previous.width, previous.height);
            final int currentSide = Math.max(current.width, current.height);
            ascending &= previousSide < currentSide
                    || (previousSide == currentSide
                        && previous.width * previous.height <= current.width * current.height);
        }
        check("the sizes are listed smallest first", ascending, "");
        check("1280x720 is offered", DisplayResolution.parse("1280x720") != null, "");
        check("a spacing and a multiplication sign are accepted",
                DisplayResolution.parse(" 1280 x 720 ") != null
                        && DisplayResolution.parse("1920×1080") != null, "");
        check("3840x2160 is offered", DisplayResolution.width("3840x2160") == 3840
                && DisplayResolution.height("3840x2160") == 2160, "");
        check("every mode round-trips through normalise", everyModeRoundTrips(), "");
    }

    // --- The screen fit ------------------------------------------------------------------
    //
    // The engine reads the same choice from Options.ini's FullscreenScaling, so the numbers here
    // are the ones the renderer must receive - a swap would give the player the opposite picture.

    private static void displayScaling() {
        section("DisplayScaling: how the picture fills the screen");

        check("black bars is the stored default", DisplayScaling.BARS.equals("bars"), "");
        check("an unset choice is black bars", DisplayScaling.normalise(null).equals(DisplayScaling.BARS),
                "");
        check("an unknown choice is black bars",
                DisplayScaling.normalise("fillEverything").equals(DisplayScaling.BARS), "");
        check("the stretch choice survives normalise",
                DisplayScaling.normalise(DisplayScaling.STRETCH).equals(DisplayScaling.STRETCH), "");
        check("a spacing and the case are accepted",
                DisplayScaling.normalise("  Stretch ").equals(DisplayScaling.STRETCH), "");
        check("the engine's own 0 reads as stretch", DisplayScaling.normalise("0").equals(DisplayScaling.STRETCH),
                "");
        check("the engine's own 1 reads as black bars", DisplayScaling.normalise("1").equals(DisplayScaling.BARS),
                "");
        check("black bars asks the engine for 1", DisplayScaling.engineValue(DisplayScaling.BARS).equals("1"), "");
        check("stretch asks the engine for 0", DisplayScaling.engineValue(DisplayScaling.STRETCH).equals("0"), "");
        check("an unset choice asks the engine for 1", DisplayScaling.engineValue(null).equals("1"), "");
        check("only the stretch choice stretches",
                !DisplayScaling.isStretch(DisplayScaling.BARS) && DisplayScaling.isStretch(DisplayScaling.STRETCH),
                "");
        check("every choice round-trips through normalise", everyScalingRoundTrips(), "");
    }

    private static boolean everyScalingRoundTrips() {
        for (String choice : new String[] {DisplayScaling.BARS, DisplayScaling.STRETCH}) {
            final String stored = DisplayScaling.normalise(choice);
            if (!stored.equals(choice)) {
                return false;
            }
            if (DisplayScaling.isStretch(stored) != choice.equals(DisplayScaling.STRETCH)) {
                return false;
            }
            if (!DisplayScaling.normalise(DisplayScaling.engineValue(stored)).equals(choice)) {
                return false;
            }
        }
        return true;
    }

    // --- The graphics levels the launcher offers ------------------------------------------

    private static void graphicsQuality() {
        section("GraphicsQuality: the preset and the detail rows the launcher offers");

        check("the levels run cheapest first, Custom last",
                GraphicsQuality.presets().equals(Arrays.asList("verylow", "low", "medium", "high",
                        "ultra", "custom")), GraphicsQuality.presets());
        check("a level is stored as the engine's own token",
                GraphicsQuality.enginePreset(GraphicsQuality.ULTRA).equals("Ultra")
                        && GraphicsQuality.enginePreset(" custom ").equals("Custom")
                        && GraphicsQuality.enginePreset(GraphicsQuality.VERY_LOW).equals("Custom"),
                "");
        check("the engine's token reads back as the stored preset",
                GraphicsQuality.fromEnginePreset("High").equals(GraphicsQuality.HIGH)
                        && GraphicsQuality.fromEnginePreset("ultra").equals(GraphicsQuality.ULTRA),
                "");
        check("the token Very Low is written with reads back as Custom, which is what it is",
                GraphicsQuality.fromEnginePreset("Custom").equals(GraphicsQuality.CUSTOM), "");
        check("a token the game never writes reads as no preset at all",
                GraphicsQuality.fromEnginePreset("Fastest").isEmpty()
                        && GraphicsQuality.fromEnginePreset(null).isEmpty(), "");
        check("an unknown preset reads as the template's", GraphicsQuality.normalise("insane")
                .equals(GraphicsQuality.HIGH) && GraphicsQuality.normalise(null)
                .equals(GraphicsQuality.HIGH), "");

        check("every row carries the engine's key and the quality table's control",
                GraphicsQuality.details().size() == 7 && GraphicsQuality.detail("textures").key
                        .equals("TextureReduction")
                        && GraphicsQuality.detail("textures").control.equals("LowResSlider"), "");
        check("no row is one a phone clamps, or the launcher would offer a level nothing applies",
                !offersClampedRow(), "");
        check("the texture slider is the table's position, the file's reduction is 2 - it",
                GraphicsQuality.detail("textures").isInverted()
                        && GraphicsQuality.detail("textures").entries() == 3, "");
        check("a check box row has two entries", GraphicsQuality.detail("shadows3d").entries() == 2,
                "");
        check("a value outside a row's range is held to it",
                GraphicsQuality.detail("shadows3d").normalise(7) == 1
                        && GraphicsQuality.detail("shadows3d").normalise(-4) == 0
                        && GraphicsQuality.detail("textures").normalise(9) == 2, "");

        check("High puts the sun's map on and the texture reduction at none",
                GraphicsQuality.presetChoice(GraphicsQuality.HIGH).value("shadows3d") == 1
                        && GraphicsQuality.presetChoice(GraphicsQuality.HIGH).value("textures") == 0,
                "");
        check("Low neither draws shadows nor lights the ground",
                GraphicsQuality.presetChoice(GraphicsQuality.LOW).value("shadows3d") == 0
                        && GraphicsQuality.presetChoice(GraphicsQuality.LOW).value("shadows2d") == 0
                        && GraphicsQuality.presetChoice(GraphicsQuality.LOW).value("groundLighting")
                        == 0
                        && GraphicsQuality.presetChoice(GraphicsQuality.LOW).value("textures") == 1,
                "");

        check("Very low is below Low: every texture two levels down, nothing else on",
                GraphicsQuality.presetChoice(GraphicsQuality.VERY_LOW).value("textures") == 2
                        && GraphicsQuality.presetChoice(GraphicsQuality.VERY_LOW).value("shadows2d")
                        == 0
                        && GraphicsQuality.presetChoice(GraphicsQuality.VERY_LOW).value("waterEdge")
                        == 0
                        && GraphicsQuality.anchor(GraphicsQuality.VERY_LOW) == 0, "");

        check("every level but Ultra is the Classic picture, and Ultra is the Reforged one",
                isClassic(GraphicsQuality.VERY_LOW) && isClassic(GraphicsQuality.LOW)
                        && isClassic(GraphicsQuality.MEDIUM) && isClassic(GraphicsQuality.HIGH)
                        && GraphicsQuality.levelKeys(GraphicsQuality.ULTRA)
                                .get(GraphicsQuality.CLASSIC_ART_KEY).equals("no")
                        && GraphicsQuality.levelKeys(GraphicsQuality.ULTRA)
                                .get(GraphicsQuality.WATER_STYLE_KEY).equals("1")
                        && GraphicsQuality.levelKeys(GraphicsQuality.ULTRA)
                                .get(GraphicsQuality.WATER_SPLASHES_KEY).equals("yes"), "");
        check("a picture the game's own page made owns no key of its own",
                GraphicsQuality.levelKeys(GraphicsQuality.CUSTOM).isEmpty(), "");

        final List<String> veryLow = OptionsIni.updateGraphics(Arrays.asList("Gamma = 50"),
                GraphicsQuality.presetChoice(GraphicsQuality.VERY_LOW));
        check("Very low is written as Custom, because the engine has no lower preset",
                veryLow.contains("StaticGameLOD = Custom") && veryLow.contains("TextureReduction = 2"),
                veryLow);
        check("a Custom picture that is exactly Very Low's reads back as Very Low",
                OptionsIni.readGraphics(veryLow).preset.equals(GraphicsQuality.VERY_LOW),
                OptionsIni.readGraphics(veryLow).preset);

        check("the columns are the quality table's own, read out of the engine",
                columnsMatchTheEngineTable(), "");
    }

    /** Whether {@code level} writes the Classic picture: EA's art, EA's light and EA's water. */
    private static boolean isClassic(String level) {
        final Map<String, String> keys = GraphicsQuality.levelKeys(level);
        return "yes".equals(keys.get(GraphicsQuality.CLASSIC_ART_KEY))
                && "0".equals(keys.get(GraphicsQuality.LIGHTING_KEY))
                && "0".equals(keys.get(GraphicsQuality.WATER_STYLE_KEY))
                && "no".equals(keys.get(GraphicsQuality.WATER_SPLASHES_KEY));
    }

    /** Whether a row names a setting the phone clamps, which the launcher must not offer. */
    private static boolean offersClampedRow() {
        for (String key : new String[] {"MaxParticleCount", "Anisotropy", "ShadowQuality", "MSAA",
                "Bloom", "ReforgedWater"}) {
            for (GraphicsQuality.Detail detail : GraphicsQuality.details()) {
                if (detail.key.equals(key)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Every column of every row against {@code TheGraphicsQualityTable}: the table is where the
     * price of a setting is written down, so a launcher column that drifts from it would show the
     * player a level the engine does not apply.  The table, its anchors and the texture slider's
     * inversion are read from {@code OptionsCatalog.cpp} and from the engine's own
     * {@code applyGraphicsQualityStep}, not copied here.
     */
    private static boolean columnsMatchTheEngineTable() {
        final String root = System.getenv("ZH_REPO_ROOT");
        if (root == null || root.isEmpty()) {
            System.out.println("  ..   ZH_REPO_ROOT is not set, the engine table was not read");
            return true;
        }
        final File catalog = new File(root,
                "GeneralsMD/Code/GameEngine/Source/Common/OptionsCatalog.cpp");
        final String text = readWhole(catalog);
        if (text == null) {
            return false;
        }
        final int[] anchors = parseAnchors(text);
        if (anchors == null || anchors.length != 4) {
            return false;
        }
        // Very Low has no column: it is below the table's cheapest step, so only the four named
        // presets are the table's own.
        final String[] columns = {GraphicsQuality.LOW, GraphicsQuality.MEDIUM,
                GraphicsQuality.HIGH, GraphicsQuality.ULTRA};
        for (GraphicsQuality.Detail detail : GraphicsQuality.details()) {
            final int[] column = parseTableRow(text, detail.control);
            if (column == null) {
                System.out.println("  ..   " + detail.control + " is not in the table");
                return false;
            }
            for (int preset = 0; preset < columns.length; preset++) {
                int expected = column[anchors[preset]];
                if (detail.isInverted()) {
                    expected = 2 - expected;
                }
                if (detail.valueFor(columns[preset]) != expected) {
                    System.out.println("  ..   " + detail.key + " at " + columns[preset] + " is "
                            + detail.valueFor(columns[preset]) + ", the table says " + expected);
                    return false;
                }
            }
        }
        // The anchors themselves: the launcher writes GraphicsQuality from these, and the engine
        // reads that line to decide whether a phone keeps the fork's Reforged picture.
        for (int preset = 0; preset < columns.length; preset++) {
            if (GraphicsQuality.anchor(columns[preset]) != anchors[preset]) {
                System.out.println("  ..   " + columns[preset] + "'s step is "
                        + GraphicsQuality.anchor(columns[preset])
                        + ", TheGraphicsQualityAnchors says " + anchors[preset]);
                return false;
            }
        }
        if (GraphicsQuality.anchor(GraphicsQuality.VERY_LOW) != 0) {
            System.out.println("  ..   Very Low must sit on the table's cheapest step");
            return false;
        }
        if (GraphicsQuality.anchor(GraphicsQuality.CUSTOM) != -1) {
            System.out.println("  ..   Custom must have no step of its own");
            return false;
        }
        return true;
    }

    /** {@code TheGraphicsQualityAnchors}'s four steps, or null. */
    private static int[] parseAnchors(String text) {
        final java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("TheGraphicsQualityAnchors\\[\\]\\s*=\\s*\\{([^}]*)\\}")
                .matcher(text);
        if (!matcher.find()) {
            return null;
        }
        return numbers(matcher.group(1));
    }

    /** One row of {@code TheGraphicsQualityTable}, its eleven steps, or null when it has none. */
    private static int[] parseTableRow(String text, String control) {
        final java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("\\{\\s*\"" + java.util.regex.Pattern.quote(control)
                        + "\"\\s*,\\s*[0-9.]+f\\s*,\\s*\\{([^}]*)\\}\\s*\\}")
                .matcher(text);
        return matcher.find() ? numbers(matcher.group(1)) : null;
    }

    /** The integers of a comma-separated list of them. */
    private static int[] numbers(String list) {
        final String[] parts = list.split(",");
        final int[] values = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            values[i] = Integer.parseInt(parts[i].trim());
        }
        return values;
    }

    /**
     * One choice, two screens: the launcher's Language setting is the engine's {@code TextLanguage}
     * and its {@code -language} switch, so a launcher in Arabic cannot start an English game.  The
     * list is read out of the engine's own sources - {@code TextLanguageType} in GlobalData.h, the
     * names CommandLine.cpp accepts - so a name that drifts from them fails here rather than on a
     * phone in a language nobody tested.
     */
    private static void gameLanguage() {
        section("GameLanguage: the launcher's choice, the engine's list");

        check("eight languages, as TextLanguageType has", GameLanguage.count() == 8,
                Integer.toString(GameLanguage.count()));
        check("English is TEXT_LANGUAGE_ENGLISH, the first",
                "english".equals(GameLanguage.nameOf(0)), GameLanguage.nameOf(0));
        check("Arabic is TEXT_LANGUAGE_ARABIC, the last",
                "arabic".equals(GameLanguage.nameOf(6)), GameLanguage.nameOf(6));
        check("a name is read without regard to case", GameLanguage.indexOf("Arabic") == 6,
                Integer.toString(GameLanguage.indexOf("Arabic")));
        check("a name the engine does not have is -1", GameLanguage.indexOf("klingon") == -1,
                Integer.toString(GameLanguage.indexOf("klingon")));
        check("no name at all is -1", GameLanguage.indexOf(null) == -1,
                Integer.toString(GameLanguage.indexOf(null)));
        check("the two-letter tags the launcher stored before are read as their language",
                GameLanguage.indexOf("ar") == 6 && GameLanguage.indexOf("en") == 0,
                GameLanguage.indexOf("ar") + "/" + GameLanguage.indexOf("en"));
        check("every language has a label and a locale tag",
                allLanguagesHaveALabel(), "");

        check("a device tag names the engine's language for it",
                GameLanguage.forLocaleTag("ar") == 6 && GameLanguage.forLocaleTag("fr") == 5,
                GameLanguage.forLocaleTag("ar") + "/" + GameLanguage.forLocaleTag("fr"));
        check("a language the game was never translated into reads English",
                GameLanguage.forLocaleTag("ja") == 0 && GameLanguage.forLocaleTag(null) == 0
                        && GameLanguage.forLocaleTag("") == 0,
                Integer.toString(GameLanguage.forLocaleTag("ja")));
        check("Follow system resolves to the device's language",
                "arabic".equals(GameLanguage.engineName(GameLanguage.SYSTEM, "ar"))
                        && "english".equals(GameLanguage.engineName(GameLanguage.SYSTEM, "en")),
                GameLanguage.engineName(GameLanguage.SYSTEM, "ar"));
        check("an explicit language ignores the device",
                "german".equals(GameLanguage.engineName("german", "ar")),
                GameLanguage.engineName("german", "ar"));
        check("the same choice gives Options.ini its index",
                GameLanguage.optionIndex(GameLanguage.SYSTEM, "ar") == 6
                        && GameLanguage.optionIndex("french", "en") == 5,
                Integer.toString(GameLanguage.optionIndex(GameLanguage.SYSTEM, "ar")));
        check("a stored value the engine has no language for is Follow system",
                GameLanguage.SYSTEM.equals(GameLanguage.normalise("nonsense")),
                GameLanguage.normalise("nonsense"));
        check("an engine name is stored as itself",
                "arabic".equals(GameLanguage.normalise("ar")), GameLanguage.normalise("ar"));

        final String root = System.getenv("ZH_REPO_ROOT");
        if (root == null || root.isEmpty()) {
            System.out.println("  ..   ZH_REPO_ROOT is not set, the engine's list was not read");
        } else {
            final String commandLine = readWhole(new File(root,
                    "GeneralsMD/Code/GameEngine/Source/Common/CommandLine.cpp"));
            final String globalData = readWhole(new File(root,
                    "GeneralsMD/Code/GameEngine/Include/Common/GlobalData.h"));
            final List<String> names = quotedList(commandLine, "TheTextLanguageNames");
            check("the names are CommandLine.cpp's -language names, in its order",
                    names.equals(Arrays.asList(GameLanguage.NAMES)), String.valueOf(names));
            final List<String> types = textLanguageTypes(globalData);
            boolean sameOrder = types.size() == GameLanguage.count();
            for (int i = 0; sameOrder && i < types.size(); i++) {
                sameOrder = types.get(i).equalsIgnoreCase(GameLanguage.nameOf(i));
            }
            check("the indices are TextLanguageType's own", sameOrder, String.valueOf(types));
        }

        section("LaunchArguments: -language follows the launcher");

        final String[] arabic = LaunchArguments.forEngine(null, "/games/Zero Hour", null, "auto",
                100, 100, false, false, "arabic");
        check("the language follows the render size as -language <name>",
                Arrays.toString(arabic).equals(
                        "[-root, /games/Zero Hour, -xres, auto, -yres, auto, -language, arabic]"),
                Arrays.toString(arabic));
        check("the language is read back", "arabic".equals(LaunchArguments.languageOf(arabic)),
                LaunchArguments.languageOf(arabic));
        final String[] noLanguage = LaunchArguments.forEngine(null, "/games/Zero Hour", null, "auto");
        check("no language, no switch", LaunchArguments.languageOf(noLanguage).isEmpty(),
                LaunchArguments.languageOf(noLanguage));
        final String[] own = LaunchArguments.forEngine("-language french", "/games/Zero Hour", null,
                "auto", 100, 100, false, false, "arabic");
        check("a developer's own -language wins, once",
                "french".equals(LaunchArguments.languageOf(own))
                        && Collections.frequency(Arrays.asList(own), "-language") == 1,
                Arrays.toString(own));
        final String[] blank = LaunchArguments.forEngine(null, "/games/Zero Hour", null, "auto",
                100, 100, false, false, "  ");
        check("a blank language is no switch", LaunchArguments.languageOf(blank).isEmpty(),
                Arrays.toString(blank));
    }

    /** Whether every language the picker shows has a label and a locale tag. */
    private static boolean allLanguagesHaveALabel() {
        for (int i = 0; i < GameLanguage.count(); i++) {
            if (GameLanguage.labelOf(i).isEmpty() || GameLanguage.tagOf(i).length() != 2) {
                System.out.println("  ..   " + GameLanguage.nameOf(i) + " has no label or tag");
                return false;
            }
        }
        return GameLanguage.nameOf(GameLanguage.count()).isEmpty()
                && GameLanguage.labelOf(-1).isEmpty();
    }

    /** The strings of {@code name[] = { "a", "b" }} in {@code text}, in their order. */
    private static List<String> quotedList(String text, String name) {
        final List<String> found = new ArrayList<>();
        if (text == null) {
            return found;
        }
        final java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile(name + "\\s*\\[[^]]*]\\s*=\\s*\\{([^}]*)}")
                .matcher(text);
        if (!matcher.find()) {
            return found;
        }
        final java.util.regex.Matcher word = java.util.regex.Pattern.compile("\"([^\"]*)\"")
                .matcher(matcher.group(1));
        while (word.find()) {
            found.add(word.group(1));
        }
        return found;
    }

    /** {@code TEXT_LANGUAGE_*} names, in the order of the numbers they are given. */
    private static List<String> textLanguageTypes(String text) {
        final List<String> types = new ArrayList<>();
        if (text == null) {
            return types;
        }
        final java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("TEXT_LANGUAGE_([A-Z]+)\\s*=\\s*(\\d+)")
                .matcher(text);
        while (matcher.find()) {
            final int index = Integer.parseInt(matcher.group(2));
            final String name = matcher.group(1).toLowerCase(java.util.Locale.ROOT);
            if ("count".equals(name)) {
                continue;
            }
            while (types.size() <= index) {
                types.add("");
            }
            types.set(index, name);
        }
        return types;
    }

    // --- The Options.ini lines ------------------------------------------------------------

    private static void optionsIni() {
        section("OptionsIni: the graphics lines the launcher writes");

        final List<String> start = Arrays.asList(
                "; the player's own file",
                "StaticGameLOD = Medium",
                "UseShadowVolumes = no",
                "UseShadowVolumes = no",
                "UseTrees = yes",
                "TextureReduction = 1");

        final List<String> high = OptionsIni.updateGraphics(start,
                GraphicsQuality.presetChoice(GraphicsQuality.HIGH));
        check("the preset is written with the engine's token", high.contains("StaticGameLOD = High"),
                high);
        check("a duplicate detail line collapses to one",
                Collections.frequency(high, "UseShadowVolumes = yes") == 1
                        && Collections.frequency(high, "UseShadowVolumes = no") == 0, high);
        check("a check box is written as the word the engine reads",
                high.contains("UseShadowDecals = yes") && high.contains("ShowSoftWaterEdge = yes"),
                high);
        check("a slider is written as its number", high.contains("TextureReduction = 0"), high);
        check("every detail row has its line", detailLines(high) == 7, high);
        check("a line the launcher does not own is untouched", high.contains("UseTrees = yes")
                && high.contains("; the player's own file"), high);
        check("the positions of the lines the file had are kept",
                high.indexOf("StaticGameLOD = High") < high.indexOf("UseTrees = yes"), high);

        final GraphicsQuality.Choice readBack = OptionsIni.readGraphics(high);
        check("what was written reads back as what was chosen",
                readBack.preset.equals(GraphicsQuality.HIGH)
                        && readBack.value("shadows3d") == 1 && readBack.value("textures") == 0,
                readBack);

        final List<String> appended = OptionsIni.updateGraphics(
                Arrays.asList("Gamma = 50"), GraphicsQuality.presetChoice(GraphicsQuality.LOW));
        check("a file without the lines gains them, the preset first",
                appended.get(0).equals("Gamma = 50")
                        && appended.get(1).equals("StaticGameLOD = Low")
                        && appended.size() == 14, appended);
        // The step the preset's column is at, which is what the rest of the quality table - the rows
        // the phone does not draw, the Reforged picture among them - is set from.
        check("a preset writes the quality slider's own step",
                appended.get(2).equals("GraphicsQuality = 0")
                        && OptionsIni.updateGraphics(Arrays.asList("Gamma = 50"),
                                GraphicsQuality.presetChoice(GraphicsQuality.ULTRA))
                                .contains("GraphicsQuality = 10"), appended);
        final GraphicsQuality.Choice custom = new GraphicsQuality.Choice(GraphicsQuality.CUSTOM,
                GraphicsQuality.values(GraphicsQuality.HIGH));
        check("a custom picture writes no step of its own",
                custom.preset.equals(GraphicsQuality.CUSTOM)
                        && OptionsIni.updateGraphics(Arrays.asList("GraphicsQuality = 10"), custom)
                                .contains("GraphicsQuality = 10"), custom.preset);
        check("a custom picture leaves the art, the light and the water alone",
                OptionsIni.updateGraphics(Arrays.asList("ClassicGraphics = no", "ReforgedWater = 1"),
                        custom).equals(Arrays.asList("ClassicGraphics = no", "ReforgedWater = 1",
                                "StaticGameLOD = Custom", "UseShadowVolumes = yes",
                                "UseShadowDecals = yes", "TextureReduction = 0",
                                "UseLightMap = yes", "ShowSoftWaterEdge = yes",
                                "UseShadowVolumesForSkins = yes", "ExtraAnimations = yes")),
                OptionsIni.updateGraphics(Arrays.asList("ClassicGraphics = no", "ReforgedWater = 1"),
                        custom));

        final List<String> ultra = OptionsIni.updateGraphics(
                Arrays.asList("ClassicGraphics = yes", "StaticGameLOD = High"),
                GraphicsQuality.presetChoice(GraphicsQuality.ULTRA));
        check("Ultra is the Reforged picture, so it writes the art line off",
                ultra.contains("ClassicGraphics = no") && !ultra.contains("ClassicGraphics = yes"),
                ultra);
        check("the art line stays where the file had it",
                ultra.indexOf("ClassicGraphics = no") < ultra.indexOf("StaticGameLOD = Ultra"), ultra);

        final List<String> highIsClassic = OptionsIni.updateGraphics(
                Arrays.asList("ClassicGraphics = no"),
                GraphicsQuality.presetChoice(GraphicsQuality.HIGH));
        check("every level below Ultra turns the art back to Classic, not only Ultra turns it off",
                highIsClassic.contains("ClassicGraphics = yes")
                        && !highIsClassic.contains("ClassicGraphics = no")
                        && highIsClassic.contains("ReforgedWater = 0"), highIsClassic);

        final List<String> seeded = OptionsIni.linesOf("IdealStaticGameLOD = High\n"
                + "StaticGameLOD = High\nUseShadowVolumes = yes\nTextureReduction = 0\n");
        final GraphicsQuality.Choice seededChoice = OptionsIni.readGraphics(seeded);
        check("the template's rows read as High's own picture",
                seededChoice.preset.equals(GraphicsQuality.HIGH)
                        && seededChoice.value("shadows3d") == 1
                        && seededChoice.isPreset(), seededChoice);

        final GraphicsQuality.Choice noPreset = OptionsIni.readGraphics(Arrays.asList(
                "UseShadowVolumes = no", "UseShadowDecals = no"));
        check("a file with no preset line reads as the template's, its rows from the preset",
                noPreset.preset.equals(GraphicsQuality.HIGH) && noPreset.value("shadows3d") == 0
                        && noPreset.value("waterEdge") == 1, noPreset);

        final GraphicsQuality.Choice garbage = OptionsIni.readGraphics(Arrays.asList(
                "StaticGameLOD = Fastest", "TextureReduction = 9"));
        check("a hand-typed preset and an out-of-range value are held to the file's meaning",
                garbage.preset.equals(GraphicsQuality.HIGH) && garbage.value("textures") == 2,
                garbage);

        section("OptionsIni: the language line the launcher writes");

        final List<String> languageStart = OptionsIni.linesOf(
                "Resolution = 1920 1080\nTextLanguage = 0\n");
        final List<String> arabicLines = OptionsIni.updateLanguage(languageStart, 6);
        check("the language replaces its own line in place",
                arabicLines.get(1).equals("TextLanguage = 6"), arabicLines.toString());
        check("nothing else on the line above moves",
                arabicLines.get(0).equals("Resolution = 1920 1080"), arabicLines.toString());
        check("an added language line stands at the end",
                OptionsIni.updateLanguage(OptionsIni.linesOf("Resolution = 1 1\n"), 2)
                        .equals(Arrays.asList("Resolution = 1 1", "TextLanguage = 2")),
                OptionsIni.updateLanguage(OptionsIni.linesOf("Resolution = 1 1\n"), 2).toString());
        check("a duplicate collapses to one line, the value kept",
                Collections.frequency(OptionsIni.updateLanguage(Arrays.asList(
                        "TextLanguage = 0", "TextLanguage = 6"), 6), "TextLanguage = 6") == 1,
                OptionsIni.updateLanguage(Arrays.asList(
                        "TextLanguage = 0", "TextLanguage = 6"), 6).toString());

        section("OptionsIni: the picture cap line the launcher writes");

        final List<String> rateStart = OptionsIni.linesOf(
                "Resolution = 1920 1080\nFrameRateLimit = 4\n");
        final List<String> ninety = OptionsIni.updateFrameRate(rateStart, 8);
        check("the cap replaces its own line in place",
                ninety.get(1).equals("FrameRateLimit = 8"), ninety.toString());
        check("and reads back as the level it wrote",
                OptionsIni.readFrameRate(ninety) == 8, OptionsIni.readFrameRate(ninety));
        check("a file with no cap line reads as 60's level",
                OptionsIni.readFrameRate(OptionsIni.linesOf("Resolution = 1 1\n"))
                        == FrameRateLimits.DEFAULT,
                OptionsIni.readFrameRate(OptionsIni.linesOf("Resolution = 1 1\n")));
        check("a desktop rate the phone's box has no row for reads and writes as 60",
                OptionsIni.readFrameRate(OptionsIni.linesOf("FrameRateLimit = 1\n"))
                        == FrameRateLimits.DEFAULT
                        && OptionsIni.updateFrameRate(OptionsIni.linesOf("FrameRateLimit = 1\n"), 1)
                                .equals(Arrays.asList("FrameRateLimit = 4")),
                OptionsIni.readFrameRate(OptionsIni.linesOf("FrameRateLimit = 1\n")));
        check("a line no engine wrote is 60's level, not a crash",
                OptionsIni.readFrameRate(OptionsIni.linesOf("FrameRateLimit = banana\n"))
                        == FrameRateLimits.DEFAULT
                        && OptionsIni.readFrameRate(OptionsIni.linesOf("FrameRateLimit =\n"))
                                == FrameRateLimits.DEFAULT
                        && OptionsIni.readFrameRate(null) == FrameRateLimits.DEFAULT, "");
        check("the key is matched whatever case a hand edit used",
                OptionsIni.readFrameRate(OptionsIni.linesOf("framerateLimit = 7\n")) == 7, "");
        check("an added cap line stands at the end",
                OptionsIni.updateFrameRate(OptionsIni.linesOf("Resolution = 1 1\n"), 2)
                        .equals(Arrays.asList("Resolution = 1 1", "FrameRateLimit = 2")),
                OptionsIni.updateFrameRate(OptionsIni.linesOf("Resolution = 1 1\n"), 2).toString());
    }

    private static int detailLines(List<String> lines) {
        int found = 0;
        for (GraphicsQuality.Detail detail : GraphicsQuality.details()) {
            for (String line : lines) {
                if (line.startsWith(detail.key + " = ")) {
                    found++;
                }
            }
        }
        return found;
    }

    private static String readWhole(File file) {
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            final StringBuilder text = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                text.append(line).append('\n');
            }
            return text.toString();
        } catch (IOException e) {
            System.out.println("  ..   cannot read " + file + ": " + e);
            return null;
        }
    }

    private static boolean everyModeRoundTrips() {
        for (DisplayResolution.Mode mode : DisplayResolution.modes()) {
            if (!DisplayResolution.normalise(mode.key()).equals(mode.key())) {
                return false;
            }
            if (DisplayResolution.width(mode.key()) != mode.width
                    || DisplayResolution.height(mode.key()) != mode.height) {
                return false;
            }
            if (DisplayResolution.modeWithId(mode.id) != mode) {
                return false;
            }
        }
        return true;
    }

    // --- The directory probe --------------------------------------------------------------

    private static void storagePreflight() {
        section("StoragePreflight: create and prove the directories");

        File root = tempDirectory("zh-preflight");
        File save = new File(root, "Save");
        File existing = new File(save, "keep.sav");
        save.mkdirs();
        write(existing, "save");

        StoragePreflight.Result result = StoragePreflight.prepare(Arrays.asList(root, save));
        check("the directories are prepared", result.ok, result.failure);
        check("an existing file is left alone", existing.isFile(), "");
        String[] leftovers = save.list((dir, name) -> name.startsWith(StoragePreflight.PROBE_PREFIX));
        check("the probe is removed", leftovers != null && leftovers.length == 0,
                leftovers == null ? "unreadable" : Arrays.toString(leftovers));

        StoragePreflight.Result none = StoragePreflight.prepare(new ArrayList<File>());
        check("an empty list is a failure", !none.ok, none.failure);
    }

    // --- The BIGF index -------------------------------------------------------------------

    private static void bigArchive() {
        section("BigArchive: the engine's first content check");

        File base = tempDirectory("zh-big");
        File archive = new File(base, "INIZH.big");
        writeBig(archive, "Data/INI/Default/GameData.ini", "Data/INI/Default/Weapon.ini");
        check("a valid BIGF archive has no problem", BigArchive.problem(archive) == null,
                BigArchive.problem(archive));
        check("an entry is found with its own spelling",
                BigArchive.contains(archive, "Data\\INI\\Default\\GameData.ini"), "");
        check("an entry is found without regard to case",
                BigArchive.contains(archive, "data/ini/default/gamedata.INI"), "");
        check("a missing entry is not found",
                !BigArchive.contains(archive, "Data/INI/Default/Missing.ini"), "");

        File text = new File(base, "Textures.big");
        write(text, "not a BIGF archive");
        check("a text file is not a BIGF archive",
                BigArchive.problem(text) != null && !BigArchive.contains(text, "Art/Textures/TWWater01.dds"), "");

        File empty = new File(base, "Terrain.big");
        write(empty, "");
        check("an empty file is not a BIGF archive", BigArchive.problem(empty) != null, "");
    }

    private static void gameDataRequirements() {
        section("GameDataRequirements: the exact first files");

        File base = tempDirectory("zh-requirements");
        File zh = new File(base, "Zero Hour");
        make(zh, "INIZH.big", "Textures.big", "Terrain.big");
        check("Zero Hour core is OK", GameDataRequirements.zeroHour(zh).ok(), "");
        check("the base game is OK", GameDataRequirements.baseGame(zh).ok(), "");

        File noTerrain = new File(base, "no-terrain");
        make(noTerrain, "INIZH.big", "Textures.big");
        new File(noTerrain, "Terrain.big").delete();
        check("the base game needs Terrain.big", !GameDataRequirements.baseGame(noTerrain).ok(),
                GameDataRequirements.baseGame(noTerrain).detail);

        File directoryNamedBig = new File(base, "directory-big");
        directoryNamedBig.mkdirs();
        new File(directoryNamedBig, "INIZH.big").mkdirs();
        check("a directory named INIZH.big is not an installation",
                !GameDataRequirements.zeroHour(directoryNamedBig).ok(), "");

        File noInizh = new File(base, "no-inizh");
        make(noInizh, "Textures.big", "Terrain.big");
        check("Zero Hour without INIZH.big is missing, not merely invalid",
                GameDataRequirements.zeroHour(noInizh).state == GameDataRequirements.State.MISSING,
                GameDataRequirements.zeroHour(noInizh).state);

        File unparseable = new File(base, "unparseable");
        make(unparseable, "Textures.big", "Terrain.big");
        write(new File(unparseable, "INIZH.big"), "not a BIGF archive");
        check("an unparseable INIZH.big is accepted by the core check",
                GameDataRequirements.zeroHour(unparseable).ok(),
                GameDataRequirements.zeroHour(unparseable).detail);
        check("the base game check is independent of INIZH.big",
                GameDataRequirements.baseGame(unparseable).ok(),
                GameDataRequirements.baseGame(unparseable).detail);

        File unparseableTextures = new File(base, "unparseable-textures");
        make(unparseableTextures, "INIZH.big", "Terrain.big");
        write(new File(unparseableTextures, "Textures.big"), "not a BIGF archive");
        check("an unparseable Textures.big is accepted by presence",
                GameDataRequirements.baseGame(unparseableTextures).ok(),
                GameDataRequirements.baseGame(unparseableTextures).detail);

        File unusualTextures = new File(base, "unusual-textures");
        make(unusualTextures, "INIZH.big", "Terrain.big");
        writeBigHeader(new File(unusualTextures, "Textures.big"), 12L, 2264924160L);
        check("an unusual Textures.big entry count is accepted by presence",
                GameDataRequirements.baseGame(unusualTextures).ok(),
                GameDataRequirements.baseGame(unusualTextures).detail);
    }

    // --- User-data migration ---------------------------------------------------------------

    private static void userDataMigration() {
        section("UserDataMigration: both old folders keep the player's files");

        // 1. The lower-case folder this port wrote until now: renamed into place, whole.
        File shared = tempDirectory("zh-userdata");
        File legacy = new File(shared, "zerohourreforged");
        File canonical = AppStorage.userDataRoot(shared);
        make(legacy, "Options.ini", "Save/one.sav", "Replays/two.rep");
        write(new File(legacy, "Options.ini"), "UseShadowVolumes = yes\n");

        UserDataMigration.Result moved = UserDataMigration.migrate(shared);
        check("the old folder is migrated", moved.ok && moved.changed(), moved.failure);
        check("it was renamed, not copied file by file", moved.moved, moved.status);
        check("the new directory is the one AppStorage names", canonical.isDirectory(), canonical);
        check("Options.ini survived", new File(canonical, "Options.ini").isFile(), "");
        check("a nested save survived", new File(canonical, "Save/one.sav").isFile(), "");
        check("the status names what moved", moved.status.contains("moved"), moved.status);

        // 2. The camel-case spelling, and a destination that already holds newer data: merged, and
        //    the new files are never replaced by the old ones.
        File second = tempDirectory("zh-userdata-merge");
        File old = new File(second, "zerohourReforged");
        File now = AppStorage.userDataRoot(second);
        make(old, "Options.ini", "Save/legacy.sav");
        make(now, "Options.ini", "Save/new.sav");
        write(new File(old, "Options.ini"), "old\n");
        write(new File(now, "Options.ini"), "new\n");
        UserDataMigration.Result merged = UserDataMigration.migrate(second);
        check("a merge does not overwrite the new Options.ini", merged.ok
                && "new\n".equals(read(new File(now, "Options.ini"))), merged.failure);
        check("a merge copies the file only the old folder had",
                new File(now, "Save/legacy.sav").isFile(), "");
        check("the old folder is preserved after a merge", old.isDirectory(), "");
        check("the status names the merge", merged.status.contains("merged"), merged.status);
        check("no partial copy is left behind",
                !new File(now, "Options.ini" + UserDataMigration.PARTIAL_SUFFIX).exists(), "");

        // 3. Idempotence: a second run finds nothing left to do and copies nothing.
        UserDataMigration.Result again = UserDataMigration.migrate(second);
        check("a second migration copies nothing", again.ok && again.copied == 0, again.status);

        // 4. Nothing to migrate at all is a success, not an error.
        UserDataMigration.Result nothing = UserDataMigration.migrate(tempDirectory("zh-userdata-empty"));
        check("a fresh install migrates nothing", nothing.ok && !nothing.changed(), nothing.status);

        // 5. Both spellings present (a case-sensitive filesystem): both are taken, and a file that
        //    exists in both keeps the destination's copy.
        File third = tempDirectory("zh-userdata-both");
        make(new File(third, "zerohourreforged"), "Options.ini", "Save/a.sav");
        make(new File(third, "zerohourReforged"), "Registry.ini", "Save/b.sav");
        File destination = AppStorage.userDataRoot(third);
        make(destination, "Options.ini");
        write(new File(destination, "Options.ini"), "current\n");
        write(new File(third, "zerohourreforged/Options.ini"), "stale\n");
        UserDataMigration.Result both = UserDataMigration.migrate(third);
        check("both old spellings are read", both.ok, both.failure);
        check("the destination's Options.ini wins over both", "current\n".equals(
                read(new File(destination, "Options.ini"))), "");
        check("a save from each old folder arrived",
                new File(destination, "Save/a.sav").isFile() && new File(destination, "Save/b.sav").isFile(),
                "");
        check("the camel-case folder's own file arrived",
                new File(destination, "Registry.ini").isFile(), "");

        // 6. An interrupted copy: the destination holds a whole file and the source still has its
        //    own, so the next run completes without the truncated file being trusted.
        File fourth = tempDirectory("zh-userdata-partial");
        File partialSource = new File(fourth, "zerohourreforged");
        make(partialSource, "Save/half.sav");
        write(new File(partialSource, "Save/half.sav"), "complete contents\n");
        File partialTarget = AppStorage.userDataRoot(fourth);
        make(partialTarget, "Save/keep.txt");
        write(new File(partialTarget, "Save/half.sav" + UserDataMigration.PARTIAL_SUFFIX), "trunca");
        UserDataMigration.migrate(fourth);
        check("a leftover partial does not count as the file",
                "complete contents\n".equals(read(new File(partialTarget, "Save/half.sav"))), "");
        check("the leftover partial is cleaned up",
                !new File(partialTarget, "Save/half.sav" + UserDataMigration.PARTIAL_SUFFIX).exists(), "");
    }

    // --- Reforged art ---------------------------------------------------------------------

    private static void reforgedArt() {
        section("ReforgedArt: optional, verified only with a manifest");

        File art = tempDirectory("zh-art");
        check("no archives is not installed", ReforgedArt.scan(art).state
                == ReforgedArt.State.NOT_INSTALLED, "");

        File usa = new File(art, "ReforgedUSA.big");
        writeBig(usa, "Art/Textures/USA.dds");
        writeBig(new File(art, "ReforgedNormals.big"), "Art/Textures/Normal.dds");
        ReforgedArt.Report unverified = ReforgedArt.scan(art);
        check("an archive without a manifest is installed but unverified",
                unverified.state == ReforgedArt.State.INSTALLED && !unverified.verified(), unverified.detail);
        check("ReforgedNormals.big is excluded", unverified.archives == 1, unverified.archives);

        String hash = ReforgedArt.sha256(usa);
        write(new File(art, "art.json"), "{\"files\":[{\"name\":\"ReforgedUSA.big\",\"sha256\":\""
                + hash + "\"}]}\n");
        check("a matching manifest verifies the archive",
                ReforgedArt.scan(art).state == ReforgedArt.State.VERIFIED, "");

        write(new File(art, "art.json"), "{\"files\":[{\"name\":\"ReforgedUSA.big\",\"sha256\":\""
                + "0".repeat(64) + "\"}]}\n");
        ReforgedArt.Report partial = ReforgedArt.scan(art);
        check("a hash mismatch is partial", partial.state == ReforgedArt.State.PARTIAL,
                partial.detail);
        check("the mismatched file is named", partial.missing.size() == 1, partial.missing);
    }

    // --- Reforged art on the launch path, and its verification cache -----------------------

    private static void reforgedArtLaunchAndCache() {
        section("ReforgedArt: a launch counts the art, the status view verifies it once");

        File art = tempDirectory("zh-art-launch");
        File usa = new File(art, "ReforgedUSA.big");
        writeBig(usa, "Art/Textures/USA.dds");
        // A manifest that cannot match: only a verifier reads it, a launch must not.
        write(new File(art, "art.json"), "{\"files\":[{\"name\":\"ReforgedUSA.big\",\"sha256\":\""
                + "0".repeat(64) + "\"}]}\n");

        ReforgedArt.Report launch = ReforgedArt.presence(art);
        check("presence counts the archives without reading them",
                launch.state == ReforgedArt.State.INSTALLED && launch.archives == 1, launch.detail);
        check("presence never claims a verification it did not do", !launch.verified(), "");
        check("presence names no missing file", launch.missing.isEmpty(), launch.missing);
        check("presence of an empty folder is not installed",
                ReforgedArt.presence(tempDirectory("zh-art-empty")).state
                        == ReforgedArt.State.NOT_INSTALLED, "");

        // A real scan still reports the damage, and now leaves an answer behind.
        File cache = new File(tempDirectory("zh-art-cache"), "config/reforged-art.txt");
        cache.getParentFile().mkdirs();
        ReforgedArt.Report first = ReforgedArt.scan(art, cache);
        check("the first scan verifies and reports the mismatch",
                first.state == ReforgedArt.State.PARTIAL, first.detail);
        check("the scan leaves its answer in the cache", cache.isFile(), cache);
        check("the cache names its version",
                read(cache).startsWith("#reforged-art v1"), read(cache));

        // A good manifest verifies, and the cache records it.
        String hash = ReforgedArt.sha256(usa);
        write(new File(art, "art.json"), "{\"files\":[{\"name\":\"ReforgedUSA.big\",\"sha256\":\""
                + hash + "\"}]}\n");
        check("a matching manifest verifies through the cache path",
                ReforgedArt.scan(art, cache).state == ReforgedArt.State.VERIFIED, "");

        // Change one byte of the archive and put its modification time back, so the folder still
        // looks exactly as it did when the cache was written.  The cached answer is then returned
        // without reading the file - which is the whole point - and a scan without a cache proves
        // the byte really did change.
        long modified = usa.lastModified();
        long length = usa.length();
        try (java.io.RandomAccessFile file = new java.io.RandomAccessFile(usa, "rw")) {
            file.seek(length - 1);
            file.write(0x7f);
        } catch (java.io.IOException e) {
            check("the test can flip a byte in the archive", false, e);
        }
        check("the flipped byte did not change the size", usa.length() == length, usa.length());
        check("the test can restore the modification time", usa.setLastModified(modified), modified);
        check("an unchanged folder is answered from the cache",
                ReforgedArt.scan(art, cache).state == ReforgedArt.State.VERIFIED, "");
        check("a scan without a cache reads the file and finds the change",
                ReforgedArt.scan(art).state == ReforgedArt.State.PARTIAL, "");

        // A rewritten archive changes its size and modification time, so the cache is not trusted.
        writeBig(usa, "Art/Textures/USA.dds", "Art/Textures/Extra.dds");
        check("a rewritten archive is scanned again, not answered from the cache",
                ReforgedArt.scan(art, cache).state == ReforgedArt.State.PARTIAL, "");
        writeBig(usa, "Art/Textures/USA.dds");
        check("the restored archive verifies again",
                ReforgedArt.scan(art, cache).state == ReforgedArt.State.VERIFIED, "");

        // A cache from another folder (another key) is ignored.
        File other = tempDirectory("zh-art-other");
        writeBig(new File(other, "ReforgedUSA.big"), "Art/Textures/USA.dds");
        check("another folder is not answered by this cache",
                ReforgedArt.scan(other, cache).state == ReforgedArt.State.INSTALLED, "");

        // A corrupt cache file is ignored rather than trusted.
        write(cache, "not a cache\n");
        check("a corrupt cache is ignored",
                ReforgedArt.scan(art, cache).state == ReforgedArt.State.VERIFIED, "");
    }

    // --- Diagnostic logs ------------------------------------------------------------------

    private static void logFiles() {
        section("LogFiles: six diagnostic files, never the game data");

        File internal = tempDirectory("zh-logs-internal");
        File external = tempDirectory("zh-logs-external");
        File engine = LogFiles.engineFile(external);
        engine.getParentFile().mkdirs();
        write(LogFiles.crashFile(internal), "crash\n");
        write(engine, "engine\n");
        write(LogFiles.launcherFile(external), "launcher\n");
        write(new File(external, "Options.ini"), "keep\n");

        List<LogFiles.Source> sources = LogFiles.sources(internal, external);
        check("the viewer has six sources", sources.size() == 6, sources.size());
        check("the crash log is read", "crash\n".equals(LogFiles.readForDisplay(
                LogFiles.crashFile(internal), 100)), "");
        check("a missing log reads as null", LogFiles.readForDisplay(
                LogFiles.crashPreviousFile(internal), 100) == null, "");

        File zip = new File(external, "logs.zip");
        int count = 0;
        try {
            count = LogFiles.zipAll(zip, sources);
        } catch (IOException e) {
            check("the log ZIP is written", false, e);
        }
        check("the ZIP holds the existing logs", count == 3 && zip.isFile(), count);

        // The shared archive opens with the build and the render path, which no log records by
        // itself.  It is generated at share time, so it is not one of the six files and it is not
        // counted as a log: a share with no logs stays a share with no logs.
        String summary = SystemSummary.text("1.0", 42, "bcad402", "bcad402:a7846ae",
                "vulkan,gles", "vulkan", "gles", "gles");
        File shared = new File(external, "shared.zip");
        int sharedCount = 0;
        try {
            sharedCount = LogFiles.zipAll(shared, sources, SystemSummary.FILE_NAME, summary);
        } catch (IOException e) {
            check("the shared archive is written", false, e);
        }
        check("the summary is not counted as a log", sharedCount == 3, sharedCount);
        check("the summary is the archive's first entry",
                SystemSummary.FILE_NAME.equals(firstEntry(shared)), firstEntry(shared));
        check("the summary travels intact", summary.equals(entryText(shared, SystemSummary.FILE_NAME)),
                entryText(shared, SystemSummary.FILE_NAME));
        int noLogs = -1;
        try {
            noLogs = LogFiles.zipAll(new File(external, "empty.zip"),
                    LogFiles.sources(tempDirectory("zh-logs-empty-internal"),
                            tempDirectory("zh-logs-empty-external")),
                    SystemSummary.FILE_NAME, summary);
        } catch (IOException e) {
            check("an archive with no logs is written", false, e);
        }
        check("an archive with no logs reports none", noLogs == 0, noLogs);

        LogFiles.clear(internal, external);
        check("clearing removes crash.log", !LogFiles.crashFile(internal).exists(), "");
        check("clearing removes the engine log", !engine.exists(), "");
        check("clearing removes the launcher log", !LogFiles.launcherFile(external).exists(), "");
        check("clearing leaves Options.ini alone", new File(external, "Options.ini").isFile(), "");

        check("credentials are redacted", LogFiles.redact("token=abc123 password: hunter2")
                .equals("token=<redacted> password=<redacted>"), LogFiles.redact("token=abc123 password: hunter2"));
    }


    // --- The build and render path every shared archive opens with ------------------------

    /**
     * The frame test's report is a contract with the page: a verdict word the page reads as a badge,
     * then `key: value` lines it prints verbatim. Both probes (the Vulkan one in libgpuinfo.so and
     * the OpenGL ES one in Java) write it through this class, so the shape is asserted here instead
     * of on a device where only one of the two drivers exists.
     */
    private static void graphicsFrameReport() {
        section("GraphicsFrameReport: the answer a renderer test writes");

        String pass = GraphicsFrameReport.passed("gles", "Adreno (TM) 740",
                "OpenGL ES 3.2 V@0615.0", 1280, 720, 120, 480000000L, 12000000L,
                "record, draw and finish per frame");
        check("the verdict word is the first line", pass.startsWith("PASS\n"), pass);
        check("the backend is named", pass.contains("backend: gles"), pass);
        check("the device is the driver's own name",
                pass.contains("device: Adreno (TM) 740"), pass);
        check("the frame size is recorded", pass.contains("size: 1280x720"), pass);
        check("the frame count is recorded", pass.contains("frames: 120"), pass);
        check("the average frame time is in milliseconds",
                pass.contains("frame ms: 4.00"), pass);
        check("the slowest frame is recorded", pass.contains("worst frame ms: 12.00"), pass);
        check("the frame rate follows from the average", pass.contains("fps: 250.0"), pass);
        check("what was measured is stated", pass.contains("method: record, draw"), pass);
        check("every line after the verdict is a key: value pair", reportLinesArePairs(pass), pass);

        String failed = GraphicsFrameReport.failed("vulkan", "create device",
                "vkCreateDevice");
        check("a failure is a verdict, not an exception", failed.startsWith("FAIL\n"), failed);
        check("a failure names its stage", failed.contains("stage: create device"), failed);
        check("a failure keeps the driver's message", failed.contains("error: vkCreateDevice"),
                failed);

        String unsupported = GraphicsFrameReport.unsupported("vulkan",
                "the Vulkan loader lists no physical device");
        check("a missing backend is its own verdict", unsupported.startsWith("UNSUPPORTED\n"),
                unsupported);

        // A driver that answers with a line break must not be able to forge a second field.
        String forged = GraphicsFrameReport.passed("gles", "GPU\nframes: 9999", null, 640, 360, 1,
                1000000L, 1000000L, "one frame");
        check("a value cannot open a new line", forged.contains("device: GPU frames: 9999"), forged);
        check("a missing value is named, never blank", forged.contains("driver: unknown"), forged);

        // A locale with a comma decimal separator would turn one frame time into two fields.
        check("numbers use a dot whatever the host locale says",
                GraphicsFrameReport.millis(4.5).equals("4.50")
                        && GraphicsFrameReport.rate(4.5).equals("222.2"),
                GraphicsFrameReport.millis(4.5) + "/" + GraphicsFrameReport.rate(4.5));
        check("a frame time of nothing is not a number",
                GraphicsFrameReport.millis(0.0).equals("n/a")
                        && GraphicsFrameReport.rate(0.0).equals("n/a"),
                GraphicsFrameReport.millis(0.0));
    }

    /** Whether every line after the verdict word is `key: value` with a non-empty value. */
    private static boolean reportLinesArePairs(String report) {
        String[] lines = report.split("\n");
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) {
                continue;
            }
            int colon = line.indexOf(':');
            if (colon <= 0 || colon + 2 > line.length() || line.charAt(colon + 1) != ' ') {
                return false;
            }
        }
        return true;
    }

    private static void systemSummary() {
        section("SystemSummary: the build number and the render path");

        String summary = SystemSummary.text("1.0", 42, "bcad4023186591140e11086d81a10dc8719376af",
                "bcad4023186591140e11086d81a10dc8719376af:a7846ae06d6bf6cf63fa7c5e056b5de493c71567",
                "vulkan,gles", "vulkan", "gles", "vulkan");
        check("the build number is recorded", summary.contains("build_number=42"), summary);
        check("the version name is recorded", summary.contains("version_name=1.0"), summary);
        check("the commit is recorded",
                summary.contains("build_commit=bcad4023186591140e11086d81a10dc8719376af"), summary);
        check("the render path is recorded", summary.contains("render_path=gles"), summary);
        check("the renderers the APK carries are recorded",
                summary.contains("apk_graphics_backends=vulkan,gles"), summary);
        check("a stale preference is recorded beside the path in use",
                summary.contains("render_path_requested=vulkan"), summary);
        check("every line is a key=value pair", everyLineIsAPair(summary), summary);

        String sparse = SystemSummary.text(null, 0, "", null, null, null, null, null);
        check("a missing value still names its line",
                sparse.contains("build_number=unknown") && sparse.contains("render_path=unknown"),
                sparse);
    }

    private static boolean everyLineIsAPair(String text) {
        for (String line : text.split("\n")) {
            if (line.startsWith("===") || line.isEmpty()) {
                continue;
            }
            if (!line.contains("=")) {
                return false;
            }
        }
        return true;
    }

    private static String firstEntry(File zip) {
        try (ZipFile file = new ZipFile(zip)) {
            return file.entries().nextElement().getName();
        } catch (IOException e) {
            return "unreadable: " + e;
        }
    }

    private static String entryText(File zip, String name) {
        try (ZipFile file = new ZipFile(zip)) {
            ZipEntry entry = file.getEntry(name);
            if (entry == null) {
                return "missing";
            }
            try (InputStream in = file.getInputStream(entry)) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            return "unreadable: " + e;
        }
    }

    // --- The cross-process game-run journal ----------------------------------------------

    private static void gameRunJournal() {
        section("GameRunJournal: the game process's last stage survives the process");

        File external = tempDirectory("zh-run-journal");
        check("no journal is null", GameRunJournal.last(external) == null, "");

        GameRunJournal.record(external, GameRunJournal.PROCESS_START, 4242,
                "process=pkg:game commit=abc");
        GameRunJournal.Run started = GameRunJournal.last(external);
        check("the process start is the first record",
                started != null && GameRunJournal.PROCESS_START.equals(started.state), started);
        check("the pid survives", started != null && started.pid == 4242, started);
        check("a process start is an incomplete startup",
                started != null && started.isIncompleteStartup(), started);

        GameRunJournal.record(external, GameRunJournal.FAILED, 4242,
                "native: The game folder cannot be opened: /games/Zero Hour");
        GameRunJournal.Run failed = GameRunJournal.last(external);
        check("a failure is the last record",
                failed != null && failed.isStartupFailure(), failed);
        check("the failure reason is kept",
                failed != null && failed.detail.contains("/games/Zero Hour"), failed);

        GameRunJournal.record(external, GameRunJournal.DESTROYED, 4242, "finishing=true");
        GameRunJournal.Run destroyed = GameRunJournal.last(external);
        check("a normal end is not a startup failure",
                destroyed != null && destroyed.isDestroyed() && !destroyed.isStartupFailure(), destroyed);

        LogFiles.launcher(external, "ordinary line without a journal record");
        check("ordinary launcher lines do not become journal records",
                GameRunJournal.last(external) != null
                        && GameRunJournal.DESTROYED.equals(GameRunJournal.last(external).state), "");

        GameRunJournal.Run parsed = GameRunJournal.parse(
                "[t] GAME_RUN state=FAILED t=123 pid=9 native: reason with spaces");
        check("a journal record parses its state",
                parsed != null && GameRunJournal.FAILED.equals(parsed.state), parsed);
        check("a journal record parses its pid", parsed != null && parsed.pid == 9, parsed);
        check("spaces after the fields stay in the detail",
                parsed != null && "native: reason with spaces".equals(parsed.detail), parsed);

        GameRunJournal.Run withRun = GameRunJournal.parse(
                "[t] GAME_RUN state=RUNNING t=5 pid=7 run=abc-1 the loop");
        check("a journal record parses its run id",
                withRun != null && "abc-1".equals(withRun.run), withRun);
        check("a record without a run id reads as empty",
                parsed != null && parsed.run.isEmpty(), parsed);

        GameRunJournal.record(external, GameRunJournal.SDL_ARGUMENTS_READY, 4242, "run-7",
                "SDL arguments built");
        GameRunJournal.Run arguments = GameRunJournal.last(external);
        check("SDL arguments are their own stage, not RUNNING",
                arguments != null && GameRunJournal.SDL_ARGUMENTS_READY.equals(arguments.state)
                        && !arguments.isRunning(), arguments);
        check("SDL arguments are still an incomplete startup",
                arguments != null && arguments.isIncompleteStartup(), arguments);
        check("the run id is written with the record",
                arguments != null && "run-7".equals(arguments.run), arguments);

        // Rotation must not lose the newest record: the append that pushes the log over the cap is
        // written to the new file, after the old one has been moved aside.
        File rotating = tempDirectory("zh-run-rotation");
        File logs = new File(rotating, AppStorage.LOGS_DIR);
        logs.mkdirs();
        StringBuilder bulk = new StringBuilder();
        while (bulk.length() < 1024 * 1024 + 4096) {
            bulk.append("filler line for the rotation test\n");
        }
        write(LogFiles.launcherFile(rotating), bulk.toString());
        GameRunJournal.record(rotating, GameRunJournal.RUNNING, 4242, "run-8", "first frame");
        check("the newest record survives a rotation",
                GameRunJournal.last(rotating) != null
                        && GameRunJournal.RUNNING.equals(GameRunJournal.last(rotating).state),
                GameRunJournal.last(rotating));
        check("the rotated log is kept", LogFiles.launcherPreviousFile(rotating).isFile(), "");
    }

    // --- A launch attempt, judged as a whole ----------------------------------------------

    private static void gameRunSession() {
        section("GameRunJournal.Session: a launch attempt, not just its last line");

        final int launcherPid = 900;
        final int gamePid = 901;
        final String run = "run-a";

        // Nothing at all.
        File empty = tempDirectory("zh-session-empty");
        check("an empty journal has no session", GameRunJournal.session(empty) == null, "");

        // A start that died before the native entry point.
        File early = tempDirectory("zh-session-early");
        GameRunJournal.record(early, GameRunJournal.LAUNCH_REQUESTED, launcherPid, run, "root=/games");
        GameRunJournal.record(early, GameRunJournal.PROCESS_START, gamePid, "process=pkg:game");
        GameRunJournal.record(early, GameRunJournal.ACTIVITY_CREATE, gamePid, run, "activity");
        GameRunJournal.record(early, GameRunJournal.SDL_ARGUMENTS_READY, gamePid, run, "args");
        GameRunJournal.Session earlySession = GameRunJournal.session(early);
        check("the session names its run", earlySession != null && run.equals(earlySession.runId),
                earlySession != null ? earlySession.runId : null);
        check("the session names the game process",
                earlySession != null && earlySession.gamePid == gamePid, earlySession);
        check("SDL arguments do not make a session running",
                earlySession != null && !earlySession.reachedRunning, "");
        check("a dead start that never entered native code ended before the engine",
                earlySession != null && earlySession.outcome(false)
                        == GameRunJournal.Outcome.ENDED_BEFORE_ENGINE, earlySession);
        check("the same start is still starting while its process lives",
                earlySession != null && earlySession.outcome(true)
                        == GameRunJournal.Outcome.STILL_STARTING, earlySession);

        // A start that entered native code and died during initialization.
        File init = tempDirectory("zh-session-init");
        GameRunJournal.record(init, GameRunJournal.LAUNCH_REQUESTED, launcherPid, run, "root=/games");
        GameRunJournal.record(init, GameRunJournal.NATIVE_MAIN_ENTERED, gamePid, run, "SDL_main");
        GameRunJournal.record(init, GameRunJournal.ENGINE_INIT, gamePid, run, "begin");
        GameRunJournal.Session initSession = GameRunJournal.session(init);
        check("a dead start inside engine initialization ended before the loop",
                initSession != null && initSession.outcome(false)
                        == GameRunJournal.Outcome.ENDED_BEFORE_LOOP, initSession);

        // A session that ran and ended normally.
        File played = tempDirectory("zh-session-played");
        GameRunJournal.record(played, GameRunJournal.LAUNCH_REQUESTED, launcherPid, run, "root=/games");
        GameRunJournal.record(played, GameRunJournal.NATIVE_MAIN_ENTERED, gamePid, run, "SDL_main");
        GameRunJournal.record(played, GameRunJournal.ENGINE_INIT, gamePid, run, "begin");
        GameRunJournal.record(played, GameRunJournal.ENGINE_READY, gamePid, run, "ready");
        GameRunJournal.record(played, GameRunJournal.FIRST_FRAME_PRESENTED, gamePid, run, "presented");
        GameRunJournal.record(played, GameRunJournal.RUNNING, gamePid, run, "loop");
        GameRunJournal.record(played, GameRunJournal.EXITED, gamePid, run, "normal");
        GameRunJournal.Session playedSession = GameRunJournal.session(played);
        check("a normal end is a success",
                playedSession != null && playedSession.outcome(false)
                        == GameRunJournal.Outcome.SUCCEEDED, playedSession);
        check("the engine is known to have run",
                playedSession != null && playedSession.reachedRunning
                        && playedSession.reachedFirstFrame, playedSession);

        // The same session, force-stopped: the terminal record never arrives.
        File killed = tempDirectory("zh-session-killed");
        GameRunJournal.record(killed, GameRunJournal.LAUNCH_REQUESTED, launcherPid, run, "root=/games");
        GameRunJournal.record(killed, GameRunJournal.ENGINE_READY, gamePid, run, "ready");
        GameRunJournal.record(killed, GameRunJournal.RUNNING, gamePid, run, "loop");
        GameRunJournal.Session killedSession = GameRunJournal.session(killed);
        check("a killed session that ran is not a failed start",
                killedSession != null && !killedSession.outcome(false).isStartupFailure(),
                killedSession);
        check("a killed session that ran is unknown, not a success it cannot prove",
                killedSession != null && killedSession.outcome(false)
                        == GameRunJournal.Outcome.UNKNOWN, killedSession);
        check("a session still alive and running is running",
                killedSession != null && killedSession.outcome(true)
                        == GameRunJournal.Outcome.RUNNING, killedSession);

        // A loop that iterates without presenting a frame is not a frame: the journal must not
        // claim one, because the launcher would then report a picture nobody saw.
        File loopOnly = tempDirectory("zh-session-loop-only");
        GameRunJournal.record(loopOnly, GameRunJournal.LAUNCH_REQUESTED, launcherPid, run, "root=/games");
        GameRunJournal.record(loopOnly, GameRunJournal.NATIVE_MAIN_ENTERED, gamePid, run, "SDL_main");
        GameRunJournal.record(loopOnly, GameRunJournal.ENGINE_READY, gamePid, run, "ready");
        GameRunJournal.record(loopOnly, GameRunJournal.RUNNING, gamePid, run,
                "the engine's main loop is iterating; 0 frame(s) presented");
        GameRunJournal.Session loopSession = GameRunJournal.session(loopOnly);
        check("a loop that presented nothing has not reached a first frame",
                loopSession != null && loopSession.reachedRunning && !loopSession.reachedFirstFrame,
                loopSession);
        check("a loop that presented nothing is still not a failed start",
                loopSession != null && !loopSession.outcome(false).isStartupFailure(), loopSession);

        // A genuine failure keeps its reason, even with DESTROYED written after it.
        File failed = tempDirectory("zh-session-failed");
        GameRunJournal.record(failed, GameRunJournal.LAUNCH_REQUESTED, launcherPid, run, "root=/games");
        GameRunJournal.record(failed, GameRunJournal.NATIVE_MAIN_ENTERED, gamePid, run, "SDL_main");
        GameRunJournal.record(failed, GameRunJournal.FAILED, gamePid, run,
                "native: The game folder cannot be opened: /games/Zero Hour");
        GameRunJournal.record(failed, GameRunJournal.DESTROYED, gamePid, run, "onDestroy");
        GameRunJournal.Session failedSession = GameRunJournal.session(failed);
        check("a failure is a failure even when DESTROYED follows it",
                failedSession != null && failedSession.outcome(false)
                        == GameRunJournal.Outcome.FAILED, failedSession);
        check("the failure reason is preserved",
                failedSession != null && failedSession.failure != null
                        && failedSession.failure.detail.contains("/games/Zero Hour"), failedSession);

        // A previous session must not decide the next one: the old RUNNING and the old FAILED are
        // outside the new attempt.
        File reuse = tempDirectory("zh-session-reuse");
        GameRunJournal.record(reuse, GameRunJournal.LAUNCH_REQUESTED, launcherPid, "run-old", "root=/games");
        GameRunJournal.record(reuse, GameRunJournal.FAILED, gamePid, "run-old", "native: old failure");
        GameRunJournal.record(reuse, GameRunJournal.LAUNCH_REQUESTED, launcherPid, "run-new", "root=/games");
        GameRunJournal.record(reuse, GameRunJournal.PROCESS_START, gamePid + 1, "process=pkg:game");
        GameRunJournal.record(reuse, GameRunJournal.ACTIVITY_CREATE, gamePid + 1, "run-new", "activity");
        GameRunJournal.Session reuseSession = GameRunJournal.session(reuse);
        check("a new attempt ignores the previous attempt's records",
                reuseSession != null && "run-new".equals(reuseSession.runId), reuseSession);
        check("a previous failure is not this attempt's failure",
                reuseSession != null && reuseSession.failure == null
                        && reuseSession.outcome(false) == GameRunJournal.Outcome.ENDED_BEFORE_ENGINE,
                reuseSession);

        // A previous RUNNING must not make a new attempt look finished.
        GameRunJournal.record(reuse, GameRunJournal.RUNNING, gamePid, "run-old", "old loop");
        GameRunJournal.Session reuseAgain = GameRunJournal.session(reuse);
        check("an older RUNNING is not read as this attempt's",
                reuseAgain != null && !reuseAgain.reachedRunning
                        && reuseAgain.outcome(false) == GameRunJournal.Outcome.ENDED_BEFORE_ENGINE,
                reuseAgain);

        // A graphics test after a game that ran: the :probe process's PROCESS_START (no run id)
        // must not join the last attempt and turn it into "ended before the engine".
        File probe = tempDirectory("zh-session-probe");
        GameRunJournal.record(probe, GameRunJournal.LAUNCH_REQUESTED, launcherPid, "run-p", "root=/games");
        GameRunJournal.record(probe, GameRunJournal.RUNNING, gamePid, "run-p", "loop");
        GameRunJournal.record(probe, GameRunJournal.EXITED, gamePid, "run-p", "quit");
        GameRunJournal.record(probe, GameRunJournal.PROCESS_START, gamePid + 7,
                "process=com.ports.zerohourreforged:probe commit=x abi=arm64-v8a");
        GameRunJournal.Session probeSession = GameRunJournal.session(probe);
        check("a graphics test process is not a failed game start",
                probeSession != null && !probeSession.outcome(false).isStartupFailure()
                        && probeSession.gamePid == gamePid, probeSession);
        check("the :probe process is recognised",
                GameRunJournal.isProbeProcess("com.ports.zerohourreforged:probe")
                        && !GameRunJournal.isProbeProcess("com.ports.zerohourreforged:game"), "");

        // A duplicate launch: the launcher asked, the running activity ignored it.
        File duplicate = tempDirectory("zh-session-duplicate");
        GameRunJournal.record(duplicate, GameRunJournal.LAUNCH_REQUESTED, launcherPid, "run-dup", "root=/games");
        GameRunJournal.record(duplicate, GameRunJournal.DUPLICATE, gamePid, "run-first", "already running");
        GameRunJournal.Session duplicateSession = GameRunJournal.session(duplicate);
        check("a duplicate launch is never a failed start",
                duplicateSession != null
                        && !duplicateSession.outcome(false).isStartupFailure(), duplicateSession);
    }

    // --- The game files a list names -------------------------------------------------------

    /**
     * The sync after a folder is picked: a listed file whose bytes differ is replaced, the copy that
     * was there is kept in the archive, and a file that cannot be brought in leaves the installation
     * exactly as it was.  The list is read from the service as JSON and out of the APK as the
     * tab-separated manifest the overlay ships; both are driven here.
     */
    private static void gameFileSync() {
        section("GameFileSync: the listed files, the archive, and what is never written");

        check("sha256 of no bytes is the empty digest",
                GameFileSync.sha256(new byte[0]).equals(
                        "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"), "");

        final String data = "GameData.ini contents";
        final String dataHash = GameFileSync.sha256(bytes(data));

        // --- the service's list ---
        final String json = "{\"version\":\"6.0.1\",\"files\":["
                + "{\"path\":\"Data/INI/A.ini\",\"sha256\":\"" + dataHash + "\","
                + "\"url\":\"https://files.example/A.ini\"},"
                + "{\"path\":\"Data/INI/B.ini\",\"sha256\":\"" + dataHash + "\"}]}";
        List<GameFileSync.Entry> entries =
                GameFileSync.parseManifest(json, "https://files.example/v6");
        check("the service's list names both files", entries.size() == 2, entries);
        check("an entry keeps the address it names",
                entries.get(0).url.equals("https://files.example/A.ini"), entries.get(0).url);
        check("an entry without an address resolves against the list's own folder",
                entries.get(1).url.equals("https://files.example/v6/Data/INI/B.ini"),
                entries.get(1).url);
        check("a hash in capitals is read as lower case",
                GameFileSync.parseManifest("{\"files\":[{\"path\":\"A\",\"sha256\":\""
                        + dataHash.toUpperCase(java.util.Locale.ROOT) + "\"}]}", null)
                        .get(0).sha256.equals(dataHash), "");

        // --- the APK's own list ---
        final List<GameFileSync.Entry> overlay = GameFileSync.parseOverlayManifest(
                "#version 4294967295\n" + "Data/INI/A.ini\t" + data.length() + "\t" + dataHash
                        + "\nnot-a-line\n" + "Data/INI/C.ini\t0\t" + dataHash + "\n",
                "Assets/");
        check("the APK's list skips its version and its junk", overlay.size() == 2, overlay);
        check("an APK entry reads its bytes out of the APK",
                overlay.get(0).url.equals("Assets/Data/INI/A.ini"), overlay.get(0).url);

        // --- the path rules ---
        check("a path below the installation is written",
                GameFileSync.safePath("Data/INI/CommandSetReforged.ini"), "");
        for (String refused : new String[] {"/etc/passwd", "../outside.txt", "Data/../../x",
                "Data/./x", "C:/windows/x", "", "Data/IN\u00cd/x.ini"}) {
            check("a path the installation does not own is refused: " + refused,
                    !GameFileSync.safePath(refused), refused);
        }

        // --- one sync, every outcome ---
        final File folder = tempDirectory("zh-gamefiles");
        final File archive = tempDirectory("zh-gamefiles-archive");
        make(folder, "Data/INI/Same.ini", "Data/INI/Stale.ini");
        write(new File(folder, "Data/INI/Same.ini"), data);
        write(new File(folder, "Data/INI/Stale.ini"), "the copy that was there");

        final List<String> asked = new ArrayList<>();
        final GameFileSync.Source source = url -> {
            asked.add(url);
            if (url.endsWith("Missing.ini")) {
                return bytes("the copy the list names");
            }
            if (url.endsWith("Wrong.ini")) {
                return bytes("not the copy the list names");
            }
            return bytes(data);
        };
        final List<GameFileSync.Entry> wanted = new ArrayList<>();
        wanted.add(entry("Data/INI/Same.ini", dataHash, "https://x/Same.ini"));
        wanted.add(entry("Data/INI/Stale.ini", dataHash, "https://x/Stale.ini"));
        wanted.add(entry("Data/INI/Missing.ini",
                GameFileSync.sha256(bytes("the copy the list names")), "https://x/Missing.ini"));
        wanted.add(entry("Data/INI/Wrong.ini", dataHash, "https://x/Wrong.ini"));
        wanted.add(entry("../Outside.ini", dataHash, "https://x/Outside.ini"));
        final GameFileSync.Report report =
                GameFileSync.run(folder, archive, "gamefiles-1", wanted, source);

        check("a file that already matches is not read at all",
                !asked.contains("https://x/Same.ini") && report.current == 1, asked);
        check("a file whose bytes differ is replaced",
                report.replaced == 1
                        && readWhole(new File(folder, "Data/INI/Stale.ini")).trim().equals(data),
                report);
        check("the copy that was there is kept under the archive's stamp",
                new File(archive, "gamefiles-1/Data/INI/Stale.ini").isFile()
                        && readWhole(new File(archive, "gamefiles-1/Data/INI/Stale.ini")).trim()
                                .equals("the copy that was there"), report.archived);
        check("a file the installation was missing is added",
                report.added == 1 && new File(folder, "Data/INI/Missing.ini").isFile(), report);
        check("a copy that is not the one the list names is never written",
                report.failed == 1 && !new File(folder, "Data/INI/Wrong.ini").exists(), report);
        check("the failure names the file and says why",
                report.failures.size() == 1 && report.failures.get(0).startsWith("Data/INI/Wrong.ini"),
                report.failures);
        check("a path outside the installation is refused, and nothing is written",
                report.refused == 1 && !new File(folder.getParentFile(), "Outside.ini").exists(),
                report);
        check("the run counts what it did", report.checked == 4 && report.written() == 2
                && report.toString().contains("4 listed"), report);

        // --- a second run has nothing left to do ---
        final List<GameFileSync.Entry> settled = new ArrayList<>();
        settled.add(entry("Data/INI/Same.ini", dataHash, "https://x/Same.ini"));
        settled.add(entry("Data/INI/Stale.ini", dataHash, "https://x/Stale.ini"));
        settled.add(entry("Data/INI/Missing.ini",
                GameFileSync.sha256(bytes("the copy the list names")), "https://x/Missing.ini"));
        final GameFileSync.Report again = GameFileSync.run(folder, archive, "gamefiles-2", settled,
                url -> {
                    throw new java.io.IOException("a current installation is not downloaded again");
                });
        check("a synced installation is up to date and asks the server for nothing",
                again.upToDate() && again.written() == 0, again);

        // --- the source that is down ---
        final GameFileSync.Report unreachable = GameFileSync.run(folder, archive, "gamefiles-3",
                java.util.Collections.singletonList(
                        entry("Data/INI/Fresh.ini", dataHash, "https://x/Fresh.ini")),
                url -> {
                    throw new java.io.IOException("no route to host");
                });
        check("a list that cannot be fetched leaves the installation alone",
                unreachable.failed == 1 && !new File(folder, "Data/INI/Fresh.ini").exists()
                        && unreachable.failures.get(0).contains("no route to host"), unreachable);

        // --- the record: a synced installation is proven by its stat, not read again ---
        final File recorded = tempDirectory("zh-gamefiles-record");
        make(recorded, "Data/INI/Kept.ini");
        write(new File(recorded, "Data/INI/Kept.ini"), data);
        final List<GameFileSync.Entry> one = Collections.singletonList(
                entry("Data/INI/Kept.ini", dataHash, "https://x/Kept.ini"));
        final GameFileSync.Report firstRun = GameFileSync.run(recorded, archive, "gamefiles-r1", one,
                url -> {
                    throw new IOException("a file that already matches is not fetched");
                });
        check("a folder that already holds the listed file needs nothing", firstRun.upToDate(),
                firstRun);

        final String listName = GameFileSync.digestOf(one);
        final GameFileSync.Record record = new GameFileSync.Record(listName, firstRun.stamps);
        final GameFileSync.Report proven = GameFileSync.run(recorded, archive, "gamefiles-r2", one,
                url -> {
                    throw new IOException("the record makes the source unreachable");
                }, record, null);
        check("the record proves an unchanged file without reading it",
                proven.upToDate() && proven.trusted == 1 && proven.written() == 0, proven);

        // A file edited in place to the same size with its write time put back is trusted: the
        // record is the proof, which is the rule the engine's own overlay extraction follows.
        final File edited = new File(recorded, "Data/INI/Kept.ini");
        final String inPlace = data.replace('D', 'X');
        final long writtenAt = edited.lastModified();
        write(edited, inPlace);
        edited.setLastModified(writtenAt);
        final GameFileSync.Report trustedAgain = GameFileSync.run(recorded, archive,
                "gamefiles-r3", one, url -> {
                    throw new IOException("not fetched");
                }, record, null);
        check("a file the record vouches for is not hashed again",
                trustedAgain.trusted == 1 && trustedAgain.written() == 0, trustedAgain);

        // Its size is what the record cannot survive: the file is hashed, found different, and a
        // source that is down leaves it exactly as it was.
        write(edited, inPlace + " grown");
        final GameFileSync.Report grown = GameFileSync.run(recorded, archive, "gamefiles-r4", one,
                url -> {
                    throw new IOException("no route to host");
                }, record, null);
        check("a file whose stat moved is hashed again, and left alone when it cannot be repaired",
                grown.trusted == 0 && grown.failed == 1
                        && readWhole(edited).contains(inPlace + " grown"), grown);

        // A record made from another list is not evidence about this one.
        final GameFileSync.Record otherList =
                new GameFileSync.Record(GameFileSync.digestOf(wanted), firstRun.stamps);
        final GameFileSync.Report crossed = GameFileSync.run(recorded, archive, "gamefiles-r5",
                one, url -> {
                    throw new IOException("not fetched");
                }, otherList, null);
        check("a record made from another list is ignored", crossed.trusted == 0, crossed);

        check("a list's name is its paths and hashes, and a new file changes it",
                GameFileSync.digestOf(one).equals(
                        GameFileSync.digestOf(Collections.singletonList(
                                entry("Data/INI/Kept.ini", dataHash, "https://elsewhere"))))
                        && !GameFileSync.digestOf(wanted).equals(listName), listName);

        final String recordText = GameFileSync.format(record);
        final GameFileSync.Record reread = GameFileSync.read(recordText);
        check("a record survives its own format",
                reread != null && reread.list.equals(listName)
                        && reread.find("Data/INI/Kept.ini") != null
                        && reread.find("Data/INI/Kept.ini").sha256.equals(dataHash),
                recordText);
        check("a record that is not one this build wrote is dropped whole",
                GameFileSync.read("Data/INI/x\t1\t2\t3") == null
                        && GameFileSync.read("#version 1\n") == null
                        && GameFileSync.read("#version 1\n#list abc\n1\t2\t" + dataHash
                                + "\t../../x") == null, "");

        // --- the bytes already on the device are read before the source ---
        final File second = tempDirectory("zh-gamefiles-device");
        final List<String> fetched = new ArrayList<>();
        final GameFileSync.Report fromDevice = GameFileSync.run(second, archive, "gamefiles-r6",
                one, url -> {
                    fetched.add(url);
                    throw new IOException("the device had it");
                }, null, (path, sha256) -> dataHash.equals(sha256) ? bytes(data) : null);
        check("a file the device holds is copied out of the device, not fetched",
                fromDevice.added == 1 && fromDevice.reused == 1 && fetched.isEmpty()
                        && readWhole(new File(second, "Data/INI/Kept.ini")).contains(data),
                fromDevice);

        final File wrongDevice = tempDirectory("zh-gamefiles-device-wrong");
        final GameFileSync.Report wrongCopy = GameFileSync.run(wrongDevice, archive, "gamefiles-r7",
                one, url -> {
                    throw new IOException("no route to host");
                }, null, (path, sha256) -> bytes("not the listed bytes"));
        check("a device copy that is not the listed bytes is never written",
                wrongCopy.failed == 1 && wrongCopy.reused == 0
                        && !new File(wrongDevice, "Data/INI/Kept.ini").exists(), wrongCopy);
    }

    private static GameFileSync.Entry entry(String path, String sha256, String url) {
        return GameFileSync.parseManifest("{\"files\":[{\"path\":\"" + path
                + "\",\"sha256\":\"" + sha256 + "\",\"url\":\"" + url + "\"}]}", null)
                .get(0);
    }

    private static byte[] bytes(String text) {
        return text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    // --- Mods -----------------------------------------------------------------------------

    /**
     * The Home page's mod list: what the {@code Mods} folder holds, the name the player reads, and
     * the {@code -mod} pairs the engine is handed.
     *
     * <p>The engine's own rule ({@code CommandLine.cpp}'s {@code addMod}) is that the switch names a
     * path relative to the user-data directory and that a {@code .} or {@code ..} part is refused, so
     * the launcher's job is only to find the entries, keep the ticks and never build a path that
     * climbs out of the folder.
     */
    private static void mods() {
        section("Mods: the folder, the names, the -mod switches");

        final File root = tempDirectory("mods");
        check("a missing folder reads as no mods", Mods.scan(root).isEmpty(), Mods.scan(root).size());
        check("the folder is made on request",
                Mods.ensureFolder(root) && Mods.folder(root).isDirectory(), Mods.folder(root));

        final File folder = Mods.folder(root);
        // A folder with metadata, one without, and one archive; then three entries that are not mods.
        new File(folder, "ShockWave").mkdirs();
        write(new File(folder, "ShockWave/mod.json"),
                "{\n  \"id\": \"shockwave\",\n  \"name\": \"ShockWave\",\n  \"version\": \"1.201\"\n}\n");
        new File(folder, "Contra").mkdirs();
        write(new File(folder, "GeneralsX.big"), "");
        write(new File(folder, "readme.txt"), "not a mod");
        new File(folder, ".thumbnails").mkdirs();
        new File(folder, "has:colon").mkdirs();

        final List<Mods.Mod> found = Mods.scan(root);
        check("two folders and one archive, sorted by title",
                found.size() == 3
                        && found.get(0).name.equals("Contra")
                        && found.get(1).name.equals("GeneralsX.big")
                        && found.get(2).name.equals("ShockWave"), found);
        check("mod.json names the mod and its version, as the engine's version line does",
                found.get(2).title.equals("ShockWave 1.201"), found.get(2).title);
        check("a folder without mod.json is drawn by its own name",
                found.get(0).title.equals("Contra"), found.get(0).title);
        check("an archive is drawn without .big", found.get(1).title.equals("GeneralsX"),
                found.get(1).title);
        check("the engine path is the folder below the user-data directory, backslash and all",
                found.get(2).enginePath.equals("Mods\\ShockWave"), found.get(2).enginePath);
        check("a name that would climb out is refused",
                !Mods.isSafeName("..") && !Mods.isSafeName("a/b") && !Mods.isSafeName("a\\b")
                        && !Mods.isSafeName("c:\\x") && Mods.isSafeName("ShockWave 1.201"), "");

        final List<String> one = Mods.enginePaths(root, Collections.singletonList("ShockWave"));
        check("a ticked mod is its engine path", one.equals(Collections.singletonList("Mods\\ShockWave")),
                one);
        check("a tick for a mod that is gone is dropped", Mods.enginePaths(root,
                Arrays.asList("ShockWave", "Deleted")).size() == 1, "");
        check("no ticks is no paths", Mods.enginePaths(root, Collections.emptyList()).isEmpty(), "");
        check("an archive keeps its extension in the engine path",
                Mods.enginePaths(root, Collections.singletonList("GeneralsX.big"))
                        .equals(Collections.singletonList("Mods\\GeneralsX.big")), "");

        // The command line: one -mod pair per mod, each path its own argument so a folder may hold a
        // space, and a developer's own -mod keeps the question to itself.
        final String[] line = LaunchArguments.forEngine(null, "/games/zh", null, DisplayResolution.AUTO,
                CameraLimits.DEFAULT, CameraLimits.DEFAULT, false, false, "english",
                Arrays.asList("Mods\\ShockWave", "Mods\\GeneralsX.big"));
        check("each mod is a -mod pair of its own",
                Arrays.asList(line).indexOf("-mod") >= 0
                        && Arrays.asList(line).get(Arrays.asList(line).indexOf("-mod") + 1)
                                .equals("Mods\\ShockWave")
                        && Arrays.asList(line).get(Arrays.asList(line).lastIndexOf("-mod") + 1)
                                .equals("Mods\\GeneralsX.big"), Arrays.toString(line));
        check("the launcher reads its own mods back", LaunchArguments.modsOf(line)
                .equals(Arrays.asList("Mods\\ShockWave", "Mods\\GeneralsX.big")), "");
        final String[] developer = LaunchArguments.forEngine("-mod Mods\\Mine", "/games/zh", null,
                DisplayResolution.AUTO, CameraLimits.DEFAULT, CameraLimits.DEFAULT, false, false,
                null, Arrays.asList("Mods\\ShockWave"));
        check("a developer's -mod is left alone",
                LaunchArguments.modsOf(developer).equals(Collections.singletonList("Mods\\Mine")),
                Arrays.toString(developer));
        final String[] none = LaunchArguments.forEngine(null, "/games/zh", null,
                DisplayResolution.AUTO, CameraLimits.DEFAULT, CameraLimits.DEFAULT, false, false, null,
                Collections.emptyList());
        check("no mods leaves the command line unchanged",
                Arrays.asList(none).indexOf("-mod") < 0, Arrays.toString(none));
    }


    /**
     * The stack: the order the ticked mods load in, which is the order the engine merges them, and
     * the rule that an online start carries none.
     *
     * <p>{@code ArchiveFileSystem::loadMods} loads each {@code -mod} over the ones before it, so the
     * list the launcher keeps is the merge order and not a display order. The rules are
     * {@link Mods}'s; {@link ModsStore} only persists them, and its {@code android.*} preferences are
     * the one part of this that cannot run here.
     */
    private static void modStack() {
        section("Mods: the stack, its order, and the online rule");

        final File root = tempDirectory("modstack");
        Mods.ensureFolder(root);
        final File folder = Mods.folder(root);
        new File(folder, "Alpha").mkdirs();
        new File(folder, "Bravo").mkdirs();
        new File(folder, "Charlie").mkdirs();

        check("no saved stack is no names", Mods.stack(null).isEmpty() && Mods.stack("").isEmpty(), "");
        check("a saved stack is one name a line, blanks and repeats dropped",
                Mods.stack("Alpha\n\nBravo\nAlpha\n").equals(Arrays.asList("Alpha", "Bravo")),
                Mods.stack("Alpha\n\nBravo\nAlpha\n"));
        check("a name the engine would refuse never enters a stack", Mods.stack("../x").isEmpty(),
                Mods.stack("../x"));
        check("a stack is written back one name a line",
                Mods.saved(Arrays.asList("Alpha", "Bravo")).equals("Alpha\nBravo"),
                Mods.saved(Arrays.asList("Alpha", "Bravo")));
        check("ticking appends, so the new mod is the one loaded last",
                Mods.toggle(Collections.singletonList("Alpha"), "Bravo", true)
                        .equals(Arrays.asList("Alpha", "Bravo")), "");
        check("unticking takes it out wherever it was",
                Mods.toggle(Arrays.asList("Alpha", "Bravo"), "Alpha", false)
                        .equals(Collections.singletonList("Bravo")), "");
        check("a move swaps with its neighbour",
                Mods.move(Arrays.asList("Alpha", "Bravo"), "Bravo", -1)
                        .equals(Arrays.asList("Bravo", "Alpha")), "");
        check("a move past the top is the stack as it was",
                Mods.move(Arrays.asList("Alpha", "Bravo"), "Alpha", -1)
                        .equals(Arrays.asList("Alpha", "Bravo")), "");
        check("a move past the bottom is the stack as it was",
                Mods.move(Arrays.asList("Alpha", "Bravo"), "Bravo", 1)
                        .equals(Arrays.asList("Alpha", "Bravo")), "");
        check("a name that is not in the stack moves nothing",
                Mods.move(Arrays.asList("Alpha", "Bravo"), "Charlie", -1)
                        .equals(Arrays.asList("Alpha", "Bravo")), "");
        check("a mod the folder no longer holds leaves the stack",
                Mods.present(root, Arrays.asList("Alpha", "Gone", "Bravo"))
                        .equals(Arrays.asList("Alpha", "Bravo")), "");
        check("the -mod pairs are the stack order",
                Mods.enginePathsOfStack(root, Arrays.asList("Bravo", "Alpha"))
                        .equals(Arrays.asList("Mods\\Bravo", "Mods\\Alpha")),
                Mods.enginePathsOfStack(root, Arrays.asList("Bravo", "Alpha")));

        // An online start carries no mod: the service signs a session against the stock game, and the
        // engine drops what a hand-written line still names (CommandLine.cpp's dropModsForOnline).
        final String[] online = LaunchArguments.forEngine(
                "-online api.generals.online:443 -onlinelogin", "/games/zh", null,
                DisplayResolution.AUTO, CameraLimits.DEFAULT, CameraLimits.DEFAULT, false, false,
                "english", Collections.singletonList("Mods\\ShockWave"));
        check("an online start carries no mod", LaunchArguments.modsOf(online).isEmpty(),
                Arrays.toString(online));
        check("the online switches are what marks such a start",
                LaunchArguments.isOnlineStart(Arrays.asList("-online", "host:443"))
                        && LaunchArguments.isOnlineStart(Collections.singletonList("-onlinelogin"))
                        && !LaunchArguments.isOnlineStart(Collections.singletonList("-quickstart")), "");
        final String[] offline = LaunchArguments.forEngine("-quickstart", "/games/zh", null,
                DisplayResolution.AUTO, CameraLimits.DEFAULT, CameraLimits.DEFAULT, false, false,
                "english", Collections.singletonList("Mods\\ShockWave"));
        check("an offline start keeps its mods",
                LaunchArguments.modsOf(offline).equals(Collections.singletonList("Mods\\ShockWave")),
                Arrays.toString(offline));
    }

    // --- Importing a mod ----------------------------------------------------------------

    private static void modImport() {
        section("ModImport: the names, the unpacking, and what it refuses");

        check("a name keeps what a file system can hold",
                ModImport.sanitizeName("Shock Wave 1.2").equals("Shock Wave 1.2"), "");
        check("separators, colons and control characters become one name",
                ModImport.sanitizeName("a/b\\c:d").equals("a_b_c_d"),
                ModImport.sanitizeName("a/b\\c:d"));
        check("a leading dot is dropped, so the mod is not hidden from the list",
                ModImport.sanitizeName("..hidden").equals("hidden"),
                ModImport.sanitizeName("..hidden"));
        check("nothing usable is called Mod", ModImport.sanitizeName(null).equals("Mod")
                && ModImport.sanitizeName("  ").equals("Mod") && ModImport.sanitizeName("...").equals("Mod"),
                ModImport.sanitizeName("..."));
        check("a very long name is cut rather than refused",
                ModImport.sanitizeName("x".repeat(200)).length() == 64,
                ModImport.sanitizeName("x".repeat(200)).length());

        final File root = tempDirectory("mod-import");
        final File modsRoot = Mods.folder(root);
        check("the folder is made by the first import", modsRoot.mkdirs(), modsRoot);

        final File taken = new File(modsRoot, "ShockWave");
        check("a taken folder is made", taken.mkdirs(), taken);
        check("a taken name becomes (2)",
                ModImport.uniqueTarget(modsRoot, "ShockWave").getName().equals("ShockWave (2)"),
                ModImport.uniqueTarget(modsRoot, "ShockWave"));
        new File(modsRoot, "ShockWave (2)").mkdirs();
        check("and (3) after that",
                ModImport.uniqueTarget(modsRoot, "ShockWave").getName().equals("ShockWave (3)"),
                ModImport.uniqueTarget(modsRoot, "ShockWave"));
        check("an archive keeps its extension when it is renamed",
                ModImport.uniqueTarget(modsRoot, "Art.big").getName().equals("Art.big"), "");
        write(new File(modsRoot, "Art.big"), "");
        check("and a taken archive becomes Art (2).big",
                ModImport.uniqueTarget(modsRoot, "Art.big").getName().equals("Art (2).big"),
                ModImport.uniqueTarget(modsRoot, "Art.big"));

        check("a path is normalised to one separator",
                ModImport.normalize("\\a\\\\b\\").equals("a/b"), ModImport.normalize("\\a\\\\b\\"));

        // A zip that unpacks to one folder takes that folder's name.
        final byte[] folderZip = zip(new String[]{"ShockWave/mod.json", "ShockWave/Art.big"},
                new String[]{"{\"name\":\"ShockWave\"}", "big"});
        try {
            final ModImport.Result result = ModImport.importArchive(
                    new ByteArrayInputStream(folderZip), "download.zip", modsRoot);
            check("an archive that unpacks to one folder is named after that folder",
                    result.name.equals("ShockWave (3)"), result.name);
            check("and its files are where the engine reads them",
                    new File(modsRoot, "ShockWave (3)/Art.big").isFile()
                            && new File(modsRoot, "ShockWave (3)/mod.json").isFile(), "");
            check("two files were counted", result.files == 2, result.files);
        } catch (IOException e) {
            check("an archive that unpacks to one folder", false, e);
        }

        // Loose files at the top take the archive's own name.
        try {
            final ModImport.Result result = ModImport.importArchive(
                    new ByteArrayInputStream(zip(new String[]{"mod.json", "Art.big"},
                            new String[]{"{}", "big"})), "Contra 1.5.zip", modsRoot);
            check("an archive that unpacks to loose files is named after the archive",
                    result.name.equals("Contra 1.5"), result.name);
        } catch (IOException e) {
            check("an archive that unpacks to loose files", false, e);
        }

        // A .big is copied as it is, not unpacked.
        try {
            final ModImport.Result result = ModImport.importArchive(
                    new ByteArrayInputStream("BIGF".getBytes(StandardCharsets.UTF_8)),
                    "GeneralsX.big", modsRoot);
            check("a .big is installed as one archive", result.name.equals("GeneralsX.big")
                    && new File(modsRoot, "GeneralsX.big").isFile(), result.name);
        } catch (IOException e) {
            check("a .big is installed as one archive", false, e);
        }

        // The refusals: an entry that climbs out, an entry twice, an absolute entry, an empty zip.
        refused("an entry that climbs out is refused", zip(new String[]{"../evil.txt"},
                new String[]{"x"}), "evil.zip", modsRoot, ModImport.Reason.UNSAFE);
        refused("an absolute entry is refused", zip(new String[]{"/data/evil.txt"},
                new String[]{"x"}), "evil.zip", modsRoot, ModImport.Reason.UNSAFE);
        refused("an entry that appears twice is refused", zip(
                new String[]{"a/mod.json", "a/../a/mod.json"}, new String[]{"{}", "{}"}),
                "twice.zip", modsRoot, ModImport.Reason.UNSAFE);
        refused("an empty archive is refused", zip(new String[0], new String[0]),
                "empty.zip", modsRoot, ModImport.Reason.BROKEN);
        refused("a file that is not a zip or a .big is refused",
                "hello".getBytes(StandardCharsets.UTF_8), "readme.txt", modsRoot,
                ModImport.Reason.UNSUPPORTED);

        check("nothing was left in the staging folder",
                new File(modsRoot, ModImport.STAGING_DIR).listFiles() == null
                        || new File(modsRoot, ModImport.STAGING_DIR).listFiles().length == 0,
                Arrays.toString(new File(modsRoot, ModImport.STAGING_DIR).list()));

        // A folder tree, which is the other import button.
        final File source = new File(root, "Picked Mod");
        check("the picked folder is made", new File(source, "Data").mkdirs(), source);
        write(new File(source, "mod.json"), "{\"name\":\"Picked\"}");
        write(new File(source, "Data/Art.big"), "big");
        try {
            final ModImport.Result result = ModImport.importFolder(source, modsRoot);
            check("a folder is installed under its own name", result.name.equals("Picked Mod")
                    && new File(modsRoot, "Picked Mod/Data/Art.big").isFile(), result.name);
        } catch (IOException e) {
            check("a folder is installed under its own name", false, e);
        }
        try {
            ModImport.importFolder(new File(root, "nothing here"), modsRoot);
            check("a folder that is not there is refused", false, "no exception");
        } catch (ModImport.Refused e) {
            check("a folder that is not there is refused", e.reason == ModImport.Reason.BROKEN,
                    e.reason);
        } catch (IOException e) {
            check("a folder that is not there is refused", false, e);
        }
    }

    private static void refused(String what, byte[] archive, String name, File modsRoot,
                                ModImport.Reason expected) {
        try {
            ModImport.importArchive(new ByteArrayInputStream(archive), name, modsRoot);
            check(what, false, "no exception");
        } catch (ModImport.Refused e) {
            check(what, e.reason == expected, e.reason);
        } catch (IOException e) {
            check(what, false, e);
        }
    }

    /** A zip holding the given entries, built here so the test needs no fixture. */
    private static byte[] zip(String[] names, String[] contents) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (int i = 0; i < names.length; ++i) {
                zip.putNextEntry(new ZipEntry(names[i]));
                zip.write(contents[i].getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        return bytes.toByteArray();
    }

    // --- Is this APK the build the workflow made? ---------------------------------------

    private static void buildIntegrity() {
        section("BuildIntegrity: the signer, the build number and the stamp");

        final String signer = BuildIntegrity.digest("release certificate".getBytes(
                StandardCharsets.UTF_8));
        final String other = BuildIntegrity.digest("a repackager's certificate".getBytes(
                StandardCharsets.UTF_8));
        check("a digest is 64 lowercase hex characters",
                signer.length() == 64 && signer.equals(signer.toLowerCase(java.util.Locale.ROOT)),
                signer);
        check("two certificates give two digests", !signer.equals(other), "");
        check("an empty certificate gives no digest", BuildIntegrity.digest(new byte[0]).isEmpty(), "");

        check("a list is split, trimmed and folded",
                BuildIntegrity.split(" AB ; ;cd ").size() == 2
                        && BuildIntegrity.split(" AB ").contains("ab"),
                BuildIntegrity.split(" AB ; ;cd "));
        check("no list is no digests", BuildIntegrity.split(null).isEmpty(), "");

        final String stamp = "0123456789abcdef0123456789abcdef01234567:" + signer;
        check("a stamp names its commit", BuildIntegrity.stampCommit(stamp)
                .equals("0123456789abcdef0123456789abcdef01234567"), BuildIntegrity.stampCommit(stamp));
        check("a stamp names its signer", BuildIntegrity.stampSigner(stamp).equals(signer), "");
        check("a stamp without a separator names nothing",
                BuildIntegrity.stampSigner("nonsense").isEmpty()
                        && BuildIntegrity.stampCommit("nonsense").isEmpty(), "");
        check("no stamp names nothing", BuildIntegrity.stampSigner(null).isEmpty(), "");

        check("the published build is trusted",
                BuildIntegrity.verify(signer, signer, stamp, 42, 42)
                        == BuildIntegrity.Verdict.TRUSTED, "");
        check("a key rotation that keeps one expected signer is still trusted",
                BuildIntegrity.verify(signer + ";" + other, other + ";" + signer, stamp, 42, 42)
                        == BuildIntegrity.Verdict.TRUSTED, "");
        check("a package with no signer is refused",
                BuildIntegrity.verify(signer, "", stamp, 42, 42)
                        == BuildIntegrity.Verdict.UNSIGNED, "");
        check("a repackaged APK signed with another key is refused",
                BuildIntegrity.verify(signer, other, stamp, 42, 42)
                        == BuildIntegrity.Verdict.FOREIGN_SIGNER, "");
        check("a manifest whose version code was edited is refused",
                BuildIntegrity.verify(signer, signer, stamp, 42, 43)
                        == BuildIntegrity.Verdict.VERSION_MISMATCH, "");
        check("a build with no stamp is refused",
                BuildIntegrity.verify(signer, signer, "", 42, 42)
                        == BuildIntegrity.Verdict.MISSING_STAMP, "");
        check("a stamp that names another key is refused",
                BuildIntegrity.verify(signer, signer, "abc:" + other, 42, 42)
                        == BuildIntegrity.Verdict.STAMP_MISMATCH, "");
        check("only TRUSTED may run",
                BuildIntegrity.Verdict.TRUSTED.isTampered() == false
                        && BuildIntegrity.Verdict.FOREIGN_SIGNER.isTampered()
                        && BuildIntegrity.Verdict.VERSION_MISMATCH.isTampered(), "");
    }

    // --- When the launcher asks for the grant by itself ------------------------------------

    private static void storageAsk() {
        section("StorageAsk: the first launch, and a folder that went away");

        check("a launcher that can read its folder asks nothing",
                ask(true, true, true, false, false, StorageAsk.Ask.NONE) == StorageAsk.Ask.NONE, "");
        check("the first launch asks before the player has to find the button",
                ask(false, false, false, false, false, StorageAsk.Ask.NONE) == StorageAsk.Ask.FIRST_RUN,
                "");
        check("a grant made from Settings on the first launch still asks for the folder",
                ask(true, false, false, false, false, StorageAsk.Ask.NONE) == StorageAsk.Ask.FIRST_RUN,
                "");
        check("a player who refused the grant is asked once, not on every start",
                ask(false, false, false, true, false, StorageAsk.Ask.FIRST_RUN) == StorageAsk.Ask.NONE,
                "");
        check("a folder deleted after it worked is asked about again",
                ask(true, true, false, true, true, StorageAsk.Ask.FIRST_RUN) == StorageAsk.Ask.FILES_GONE,
                "");
        check("a grant withdrawn after it worked is asked about in its own words",
                ask(false, true, false, true, true, StorageAsk.Ask.FIRST_RUN) == StorageAsk.Ask.ACCESS_LOST,
                "");
        check("a grant withdrawn while the folder is still there is still the grant",
                ask(false, true, true, true, true, StorageAsk.Ask.NONE) == StorageAsk.Ask.ACCESS_LOST,
                "");
        check("a folder the player cleared on purpose is not a loss",
                ask(true, false, false, true, true, StorageAsk.Ask.NONE) == StorageAsk.Ask.NONE, "");
        check("the same reason twice in a row is the nag this rule exists to avoid",
                ask(true, true, false, true, true, StorageAsk.Ask.FILES_GONE) == StorageAsk.Ask.NONE, "");
        check("a different reason is worth asking about",
                ask(true, true, false, true, true, StorageAsk.Ask.ACCESS_LOST) == StorageAsk.Ask.FILES_GONE,
                "");
        check("nothing to read is nothing to ask", StorageAsk.decide(null) == StorageAsk.Ask.NONE, "");
    }

    private static StorageAsk.Ask ask(boolean access, boolean chosen, boolean usable,
            boolean askedBefore, boolean workedBefore, StorageAsk.Ask lastAsk) {
        StorageAsk.Facts facts = new StorageAsk.Facts();
        facts.hasAccess = access;
        facts.folderChosen = chosen;
        facts.folderUsable = usable;
        facts.askedBefore = askedBefore;
        facts.workedBefore = workedBefore;
        facts.lastAsk = lastAsk;
        return StorageAsk.decide(facts);
    }

    // --- Helpers --------------------------------------------------------------------------

    private static File tempDirectory(String name) {
        try {
            File directory = File.createTempFile(name, "");
            if (!directory.delete() || !directory.mkdirs()) {
                throw new IOException("could not make " + directory);
            }
            directory.deleteOnExit();
            return directory;
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static void make(File root, String... relativePaths) {
        for (String relativePath : relativePaths) {
            File file = new File(root, relativePath);
            File parent = file.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                throw new RuntimeException("could not make " + parent);
            }
            String name = file.getName().toLowerCase(java.util.Locale.ROOT);
            if (name.equals("inizh.big")) {
                writeBig(file, "Data/INI/Default/GameData.ini");
            } else if (name.equals("textures.big")) {
                writeBig(file, "Art/Textures/TWWater01.dds");
            } else if (name.equals("terrain.big")) {
                writeBig(file, "Art/Terrain/test.tga");
            } else {
                write(file, "");
            }
        }
    }

    /** A minimal but valid BIGF archive with the given entry names and no payload. */
    private static void writeBig(File file, String... entries) {
        try (java.io.DataOutputStream out = new java.io.DataOutputStream(
                new java.io.BufferedOutputStream(new java.io.FileOutputStream(file)))) {
            java.io.ByteArrayOutputStream index = new java.io.ByteArrayOutputStream();
            java.io.DataOutputStream indexOut = new java.io.DataOutputStream(index);
            for (String entry : entries) {
                indexOut.writeInt(0);                 // offset
                indexOut.writeInt(0);                 // size
                indexOut.write(entry.replace('/', '\\').getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
                indexOut.write(0);
            }
            indexOut.flush();
            int total = 12 + index.size();
            out.writeBytes("BIGF");
            writeLittleInt(out, total);
            writeLittleInt(out, entries.length);
            out.write(index.toByteArray());
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /** A BIGF header with the given 32-bit size and entry count, and no index. */
    private static void writeBigHeader(File file, long declared, long count) {
        try (java.io.DataOutputStream out = new java.io.DataOutputStream(
                new java.io.BufferedOutputStream(new java.io.FileOutputStream(file)))) {
            out.writeBytes("BIGF");
            writeLittleInt(out, declared);
            writeLittleInt(out, count);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static void writeLittleInt(java.io.DataOutputStream out, long value) throws IOException {
        out.write((int) (value) & 0xff);
        out.write((int) (value >>> 8) & 0xff);
        out.write((int) (value >>> 16) & 0xff);
        out.write((int) (value >>> 24) & 0xff);
    }

    private static String read(File file) {
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            StringBuilder text = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                text.append(line).append('\n');
            }
            return text.toString();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static void write(File file, String text) {
        try (FileWriter writer = new FileWriter(file)) {
            writer.write(text);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static void section(String name) {
        System.out.println();
        System.out.println("== " + name);
    }

    private static void check(String what, boolean ok, Object detail) {
        if (ok) {
            passed++;
            System.out.println("  ok   " + what);
        } else {
            failed++;
            System.out.println("  FAIL " + what + "  [" + detail + "]");
        }
    }
}
