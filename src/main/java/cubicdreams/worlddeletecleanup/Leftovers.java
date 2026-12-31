package cubicdreams.worlddeletecleanup;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import net.minecraft.FileUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.neoforged.fml.loading.FMLPaths;

/**
 * Finds files other mods keep per world outside saves/, and deletes the chosen ones.
 * Rule for everything here: when it isn't certain that something belongs only to the deleted world, it isn't ticked.
 * Every path is checked to lie directly inside its mod's own folder before anything is deleted.
 */
public record Leftovers(@Nullable WorldInfo deleted, List<Item> forDeleted, List<Item> orphans) {

    /**
     * One thing that can be removed.
     * @param key        translation key of its label
     * @param arg        the name shown in it
     * @param sharedWith another existing world that uses it too, or null
     * @param note       translation key of another reason why it isn't ticked, or null
     */
    public record Item(String key, String arg, List<Path> paths, Path root, long bytes, long newestMillis,
                       boolean defaultOn, @Nullable String sharedWith, @Nullable String note) {
        /** The same for the same thing in a later scan. */
        String id() { return key + "|" + (key.startsWith("ftbchunks") ? paths.getFirst() : arg); }

        boolean sameWarning(Item other) {
            return Objects.equals(sharedWith, other.sharedWith) && Objects.equals(note, other.note);
        }
    }

    static final String UNSURE = "unsure", OUTSIDE = "outside", LINKED = "linked", MAP_KEPT = "map_kept";

    private static final String DATE = "\\d{4}-\\d{2}-\\d{2}_\\d{2}-\\d{2}-\\d{2}";
    private static final Pattern VANILLA_BACKUP = Pattern.compile("^(" + DATE + ")_(.+)\\.zip$");
    private static final Pattern COUNTER = Pattern.compile("^(.*) \\((\\d+)\\)$");
    private static final Pattern FLAT_SIMPLE_BACKUP = Pattern.compile("^(.+)_" + DATE + "( \\(\\d+\\))?\\.zip$");
    private static final Pattern SB_OUTPUT = Pattern.compile("(?m)^\\s*outputPath\\s*=\\s*(?:\"((?:[^\"\\\\]|\\\\.)*)\"|'([^']*)')?");
    private static final Pattern SB_SUBDIRS = Pattern.compile("(?m)^\\s*createSubDirs\\s*=\\s*(true|false)");
    private static final String ESM_SERVERS = "ServerWorld"; // ESM's shared name for every multiplayer server

    /** What Finder and Explorer put into folders by themselves. */
    private static final Set<String> SYSTEM_FILES = Set.of(".DS_Store", "desktop.ini", "Thumbs.db");

    // ---------- folders ----------

    record Dirs(Path game, Path saves, Path backups, Path esm, Path ftb, Path jeiLocal, Path jeiServer,
                Path jmSp, Path jmMp, @Nullable Path sb, boolean sbSubDirs) {

        static Dirs of(Path gameDir, Path configDir, Path savesDir, Path backupDir) {
            Path game = gameDir.toAbsolutePath().normalize();
            Path config = configDir.toAbsolutePath().normalize();
            Path saves = savesDir.toAbsolutePath().normalize();
            Path backups = backupDir.toAbsolutePath().normalize();
            Path jei = config.resolve("jei").resolve("world");
            Path jm = game.resolve("journeymap").resolve("data");

            // Simple Backups: read its output folder; refuse the game folder, anything above it, and saves/ or config/ with all they contain.
            Path sb = null;
            boolean subDirs = true;
            Path sbConfig = config.resolve("simplebackups-common.toml");
            String out = "simplebackups";
            try {
                if (Files.isRegularFile(sbConfig)) {
                    String toml = Files.readString(sbConfig, StandardCharsets.UTF_8);
                    Matcher m = SB_OUTPUT.matcher(toml);
                    if (m.find()) out = m.group(1) != null ? unescape(m.group(1)) : m.group(2) != null ? m.group(2) : ""; // "" if it is written in a way not known here
                    Matcher s = SB_SUBDIRS.matcher(toml);
                    if (s.find()) subDirs = Boolean.parseBoolean(s.group(1));
                }
                if (!out.isBlank()) {
                    Path p = Path.of(out);
                    p = (p.isAbsolute() ? p : game.resolve(p)).toAbsolutePath().normalize();
                    if (!game.startsWith(p) && !related(p, saves) && !related(p, config)) sb = p;
                }
            } catch (Exception e) {
                WorldDeleteCleanup.LOG.warn("Could not read Simple Backups config; skipping its backups", e);
            }
            return new Dirs(game, saves, backups, game.resolve("ESM"), game.resolve("local").resolve("ftbchunks").resolve("data"),
                    jei.resolve("local"), jei.resolve("server"), jm.resolve("sp"), jm.resolve("mp"), sb, subDirs);
        }

        /** One is inside the other, also through links or with other upper and lower case. */
        private static boolean related(Path a, Path b) { return a.startsWith(b) || b.startsWith(a) || within(a, b) || within(b, a); }

        /** Text between double quotes in a TOML file, where a Windows path has two backslashes for each one. */
        private static String unescape(String s) {
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c != '\\') { out.append(c); continue; }
                char e = s.charAt(++i);
                switch (e) {
                    case '\\', '"' -> out.append(e);
                    case 'u', 'U' -> {
                        int n = e == 'u' ? 4 : 8;
                        out.appendCodePoint(Integer.parseInt(s.substring(i + 1, i + 1 + n), 16));
                        i += n;
                    }
                    default -> throw new IllegalArgumentException("Can't read the path " + s);
                }
            }
            return out.toString();
        }
    }

    /** True if a is b or lies inside it, going by where both really are. False if one of them doesn't exist. */
    private static boolean within(Path a, Path b) {
        try {
            Path realB = b.toRealPath();
            for (Path p = a.toRealPath(); p != null; p = p.getParent()) if (p.equals(realB) || Files.isSameFile(p, realB)) return true;
        } catch (IOException e) {
            return false;
        }
        return false;
    }

    private static Dirs dirs() {
        LevelStorageSource source = Minecraft.getInstance().getLevelSource();
        return Dirs.of(FMLPaths.GAMEDIR.get(), FMLPaths.CONFIGDIR.get(), source.getBaseDir(), source.getBackupPath());
    }

    // ---------- the worlds that still exist ----------

    /**
     * Which names are in use. Names are compared with {@link #lower}, because some systems don't tell them apart.
     * @param complete false if saves/ couldn't be read, so nothing is known
     */
    private record Worlds(boolean complete, Map<String, String> folders, Map<String, String> jei, Map<String, String> backups,
                          Map<String, String> esm, Map<String, String> ftb, Map<String, String> maps,
                          boolean nameUnknown, boolean ftbUnknown) {

        static Worlds read(Path saves) {
            Map<String, String> folders = new HashMap<>(), jei = new HashMap<>(), backups = new HashMap<>();
            Map<String, String> esm = new HashMap<>(), ftb = new HashMap<>(), maps = new HashMap<>();
            boolean nameUnknown = false, ftbUnknown = false;
            List<Path> found = new ArrayList<>();
            try (Stream<Path> s = Files.list(saves)) {
                // Everything but normal files counts: also a folder without a readable level.dat, and a link or Windows junction to a missing drive.
                s.filter(p -> !Files.isRegularFile(p) || Files.isSymbolicLink(p)).forEach(found::add);
            } catch (IOException | RuntimeException e) {
                WorldDeleteCleanup.LOG.warn("Could not list {}, so nothing is ticked", saves, e);
                return new Worlds(false, folders, jei, backups, esm, ftb, maps, true, true);
            }
            for (Path p : found) {
                WorldInfo w = WorldInfo.read(p);
                String id = w.levelId();
                folders.putIfAbsent(lower(id), id);
                jei.putIfAbsent(lower(jeiName(id)), id);
                backups.putIfAbsent(backupName(id), id);
                for (String n : mapNames(id)) maps.putIfAbsent(lower(n), id);
                nameUnknown |= w.nameUnknown();
                ftbUnknown |= w.ftbUnknown();
                if (w.displayName() != null) {
                    String n = esmName(w.displayName());
                    if (n == null) nameUnknown = true;
                    else esm.putIfAbsent(lower(n), id);
                }
                if (w.ftbId() != null) ftb.putIfAbsent(lower(w.ftbId()), id);
            }
            return new Worlds(true, folders, jei, backups, esm, ftb, maps, nameUnknown, ftbUnknown);
        }

        /** JourneyMap may add a suffix after "_" to the folder name. */
        boolean hasMap(String folder) {
            String f = lower(folder);
            return maps.keySet().stream().anyMatch(n -> f.equals(n) || f.startsWith(n + "_"));
        }
    }

    /**
     * The same text for all names that Windows or macOS may treat as one: "Foo" and "foo", also in other alphabets, and an accented letter
     * stored as one or as two characters. Rather too many names count as the same than too few, because that keeps files.
     */
    static String lower(String s) {
        StringBuilder b = new StringBuilder();
        Normalizer.normalize(s, Normalizer.Form.NFD).toUpperCase(Locale.ROOT).codePoints().map(Character::toLowerCase).forEach(b::appendCodePoint);
        return Normalizer.normalize(b, Normalizer.Form.NFC);
    }

    /**
     * What a mod's folder really contains under this name, or an empty list. It is looked up in the folder's own list: asked directly,
     * Windows also answers to short names ("LONGWO~1") and to names with extra dots, which would lead to another world's folder.
     */
    private static List<Path> named(Path root, String name) {
        List<Path> all = entries(root, p -> Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(p));
        List<Path> exact = all.stream().filter(p -> name(p).equals(name)).toList();
        if (!exact.isEmpty()) return exact;
        return all.stream().filter(p -> lower(name(p)).equals(lower(name)) && sameFile(p, root.resolve(name))).toList();
    }

    private static boolean sameFile(Path a, Path b) {
        try {
            return Files.isSameFile(a, b);
        } catch (IOException e) {
            return false;
        }
    }

    /** The folder name Extreme Sound Muffler uses: FileUtil.findAvailableName(Path.of(""), name.strip(), ""). */
    @Nullable
    static String esmName(@Nullable String displayName) {
        if (displayName == null || displayName.isBlank()) return null;
        try {
            return FileUtil.findAvailableName(Path.of(""), displayName.strip(), "");
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** The folder name JEI uses (its PathUtil.sanitizePathName). It differs from the world's folder if that has a dot, for example. */
    static String jeiName(String levelId) {
        String n = FileUtil.sanitizeName(levelId).trim();
        if (n.isEmpty()) return "_";
        try {
            return FileUtil.isPathPortable(Path.of(n)) ? n : "_" + n + "_";
        } catch (RuntimeException e) {
            return n;
        }
    }

    /** How a backup file names a world, for comparing. Very long names are cut off by Minecraft, so they are cut off here too. */
    static String backupName(String levelId) {
        String n = FileUtil.sanitizeName(levelId);
        return lower(n.length() > 220 ? n.substring(0, 220) : n);
    }

    /** The folder names JourneyMap uses or has used for a world. */
    static Set<String> mapNames(String levelId) {
        return Set.copyOf(List.of(levelId, levelId.replaceAll("[^\\w\\s\\p{L}]+", "~"), levelId.replaceAll("\\W+", "~")));
    }

    // ---------- scanning ----------

    /** @param deleted the world just deleted, or null to list only older leftovers. */
    public static Leftovers scan(@Nullable WorldInfo deleted) { return scan(dirs(), deleted); }

    static Leftovers scan(Dirs d, @Nullable WorldInfo deleted) {
        Worlds worlds = Worlds.read(d.saves);
        List<Item> mine = new ArrayList<>();
        Set<Path> taken = new HashSet<>();
        if (deleted != null && safeName(deleted.levelId())) {
            String id = deleted.levelId();
            Lister list = new Lister(mine, d.game, true, !worlds.complete ? UNSURE : deleted.linked() ? LINKED : null);
            String esm = esmName(deleted.displayName());
            if (esm != null && !esm.equalsIgnoreCase(ESM_SERVERS))
                list.dir("esm", deleted.displayName(), d.esm, esm, worlds.esm.get(lower(esm)), worlds.nameUnknown ? UNSURE : null);
            if (deleted.ftbId() != null)
                list.dir("ftbchunks", id, d.ftb, deleted.ftbId(), worlds.ftb.get(lower(deleted.ftbId())), worlds.ftbUnknown ? UNSURE : null);
            list.dir("jei", id, d.jeiLocal, jeiName(id), worlds.jei.get(lower(jeiName(id))), null);
            if (d.sb != null && d.sbSubDirs) {
                if (named(d.sb, id).stream().allMatch(Leftovers::onlyZips)) list.dir("simplebackups", id, d.sb, id, worlds.folders.get(lower(id)), null);
            } else if (d.sb != null) {
                List<Path> files = children(d.sb, false).stream().filter(p -> {
                    Matcher m = FLAT_SIMPLE_BACKUP.matcher(name(p));
                    return m.matches() && m.group(1).equals(FileUtil.sanitizeName(id));
                }).toList();
                list.add("simplebackups", id, files, d.sb, worlds.backups.get(backupName(id)), null);
            }
            List<Path> backups = vanillaBackups(d, worlds).getOrDefault(FileUtil.sanitizeName(id), List.of());
            list.add("backups", id, backups, d.backups, worlds.backups.get(backupName(id)), null);
            // JourneyMap asks about its map itself. If it is still here, the player chose to keep it.
            for (Path p : children(d.jmSp, true)) {
                if (mapNames(id).stream().noneMatch(n -> n.equals(name(p)))) continue;
                list.dir("journeymap", name(p), d.jmSp, p, worlds.maps.get(lower(name(p))), MAP_KEPT);
            }
            mine.forEach(i -> taken.addAll(i.paths()));
        }

        List<Item> orphans = new ArrayList<>();
        if (!worlds.complete) return new Leftovers(deleted, mine, orphans); // can't tell what is old
        Lister old = new Lister(orphans, d.game, false, null);
        for (Path p : children(d.esm, true)) {
            if (taken.contains(p) || worlds.esm.containsKey(lower(name(p)))) continue;
            boolean servers = name(p).equals(ESM_SERVERS);
            old.dir(servers ? "esm.servers" : "esm.old", name(p), d.esm, p, null, worlds.nameUnknown && !servers ? UNSURE : null);
        }
        for (Path p : children(d.ftb, true)) {
            if (taken.contains(p) || worlds.ftb.containsKey(lower(name(p)))) continue;
            old.dir("ftbchunks.old", shortId(name(p)), d.ftb, p, null, worlds.ftbUnknown ? UNSURE : null);
        }
        for (Path p : children(d.jeiLocal, true)) {
            if (taken.contains(p) || worlds.jei.containsKey(lower(name(p)))) continue;
            old.dir("jei.old", name(p), d.jeiLocal, p, null, null);
        }
        for (Path p : children(d.jeiServer, true)) old.dir("jei.server", name(p), d.jeiServer, p, null, null);
        for (Path p : children(d.jmSp, true)) {
            if (taken.contains(p) || worlds.hasMap(name(p))) continue;
            old.dir("journeymap.old", name(p), d.jmSp, p, null, null);
        }
        for (Path p : children(d.jmMp, true)) old.dir("journeymap.server", name(p), d.jmMp, p, null, null);
        if (d.sb != null && d.sbSubDirs) {
            for (Path p : children(d.sb, true)) {
                if (taken.contains(p) || worlds.folders.containsKey(lower(name(p)))) continue;
                if (onlyZips(p)) old.dir("simplebackups.old", name(p), d.sb, p, null, null);
            }
        }
        vanillaBackups(d, worlds).forEach((world, files) -> {
            List<Path> left = files.stream().filter(p -> !taken.contains(p)).toList();
            if (left.isEmpty() || worlds.backups.containsKey(backupName(world))) return;
            old.add("backups.old", world, left, d.backups, null, null);
        });
        return new Leftovers(deleted, mine, orphans);
    }

    /**
     * Minecraft's own backups, grouped by the world name in the file name. "date_Foo (1).zip" is a backup of the world "Foo (1)", not of "Foo".
     * Only when two backups of "Foo" are made within one second does the second one get that name too. If such a file could belong to
     * a world that still exists, it is left out completely.
     */
    private static Map<String, List<Path>> vanillaBackups(Dirs d, Worlds worlds) {
        List<Path> files = children(d.backups, false);
        Set<String> names = new HashSet<>();
        files.forEach(p -> names.add(lower(name(p))));
        Map<String, List<Path>> byWorld = new TreeMap<>();
        for (Path p : files) {
            Matcher m = VANILLA_BACKUP.matcher(name(p));
            if (!m.matches()) continue;
            String world = m.group(2);
            if (sameSecondAsExisting(m.group(1), world, names, worlds)) continue;
            byWorld.computeIfAbsent(world, k -> new ArrayList<>()).add(p);
        }
        return byWorld;
    }

    private static boolean sameSecondAsExisting(String date, String world, Set<String> names, Worlds worlds) {
        Matcher c = COUNTER.matcher(world);
        if (!c.matches()) return false;
        String base = c.group(1), start = lower(date + "_" + base);
        boolean sibling = names.stream().anyMatch(n -> n.startsWith(start) && !n.equals(lower(date + "_" + world + ".zip"))
                && n.substring(start.length()).matches("( \\(\\d+\\))?\\.zip"));
        if (!sibling) return false;
        return worlds.backups.keySet().stream().anyMatch(w -> !w.equals(backupName(world))
                && (w.equals(backupName(base)) || w.startsWith(backupName(base)) && w.substring(backupName(base).length()).matches(" \\(\\d+\\)")));
    }

    /** Collects items and decides what is ticked: only what belongs to the deleted world for certain, and to no one else. */
    private record Lister(List<Item> out, Path game, boolean on, @Nullable String noteForAll) {
        void dir(String key, String arg, Path root, String name, @Nullable String sharedWith, @Nullable String note) {
            for (Path p : named(root, name)) dir(key, arg, root, p, sharedWith, note);
        }

        void dir(String key, String arg, Path root, Path p, @Nullable String sharedWith, @Nullable String note) {
            if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(p)) add(key, arg, List.of(p), root, sharedWith, note);
        }

        void add(String key, String arg, List<Path> paths, Path root, @Nullable String sharedWith, @Nullable String note) {
            List<Path> ok = paths.stream().map(p -> p.toAbsolutePath().normalize()).filter(p -> inside(root, p)).toList();
            if (ok.isEmpty()) return;
            String why = noteForAll != null ? noteForAll : note != null ? note : outside(root) ? OUTSIDE : null;
            long[] stats = stats(ok);
            out.add(new Item(key, arg, ok, root, stats[0], stats[1], on && sharedWith == null && why == null, sharedWith, why));
        }

        /** A folder that really lies outside this game folder may be used by another copy of the game too. */
        private boolean outside(Path root) {
            return !within(root, game);
        }
    }

    // ---------- deleting ----------

    /**
     * What a cleanup did.
     * @param now       what is there after it
     * @param remaining chosen items that are not completely gone
     */
    public record Result(Leftovers now, List<Item> remaining) {
        public boolean clean() { return remaining.isEmpty(); }
    }

    /**
     * Removes the chosen items and looks again. The list may have been open for a while, so everything is looked up again first:
     * something that another world uses by now, or that isn't a leftover any more, stays.
     */
    public static Result clean(@Nullable WorldInfo deleted, List<Item> chosen) { return clean(dirs(), deleted, chosen); }

    static Result clean(Dirs d, @Nullable WorldInfo deleted, List<Item> chosen) {
        Map<String, Item> fresh = scan(d, deleted).byId();
        List<Item> go = new ArrayList<>();
        for (Item item : chosen) {
            Item now = fresh.get(item.id());
            if (now == null) continue;
            if (!now.sameWarning(item)) {
                WorldDeleteCleanup.LOG.warn("Not removing {}: it changed since the list was opened", item.paths());
                continue;
            }
            List<Path> both = item.paths().stream().filter(now.paths()::contains).toList(); // only what the player saw
            if (!both.isEmpty())
                go.add(new Item(now.key(), now.arg(), both, now.root(), now.bytes(), now.newestMillis(), now.defaultOn(), now.sharedWith(), now.note()));
        }
        delete(go);
        Leftovers after = scan(d, deleted);
        Map<String, Item> left = after.byId();
        List<Item> remaining = chosen.stream()
                .filter(i -> left.containsKey(i.id()) || i.paths().stream().anyMatch(p -> !Files.notExists(p, LinkOption.NOFOLLOW_LINKS))).toList();
        return new Result(after, remaining);
    }

    private Map<String, Item> byId() {
        Map<String, Item> map = new HashMap<>();
        for (Item i : orphans) map.put(i.id(), i);
        for (Item i : forDeleted) map.put(i.id(), i);
        return map;
    }

    /** Deletes the items; returns the number of files and folders that could not be removed. */
    static int delete(List<Item> items) {
        int failed = 0;
        for (Item item : items) {
            for (Path p : item.paths()) {
                if (!inside(item.root(), p)) { // checked again right before deleting
                    WorldDeleteCleanup.LOG.error("Refusing to delete {}: outside {}", p, item.root());
                    failed++;
                    continue;
                }
                int f = deleteTree(p);
                failed += f;
                if (f == 0) WorldDeleteCleanup.LOG.info("Removed {} ({})", p, item.arg());
                else WorldDeleteCleanup.LOG.warn("Removed {} only partly: {} file(s) or folder(s) are still there", p, f);
            }
        }
        return failed;
    }

    static int deleteTree(Path start) {
        int[] failed = {0};
        try {
            if (Files.isSymbolicLink(start) || !Files.isDirectory(start, LinkOption.NOFOLLOW_LINKS)) {
                Files.deleteIfExists(start); // a link is removed, never followed
                return 0;
            }
            Files.walkFileTree(start, new SimpleFileVisitor<>() { // does not follow links
                @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes a) {
                    if (!a.isOther()) return FileVisitResult.CONTINUE;
                    // A Windows junction (a link that looks like a folder): remove it, never go into it.
                    try { Files.delete(dir); } catch (IOException e) { failed[0]++; WorldDeleteCleanup.LOG.warn("Could not delete {}", dir, e); }
                    return FileVisitResult.SKIP_SUBTREE;
                }
                @Override public FileVisitResult visitFile(Path f, BasicFileAttributes a) {
                    try { Files.delete(f); } catch (IOException e) { failed[0]++; WorldDeleteCleanup.LOG.warn("Could not delete {}", f, e); }
                    return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult visitFileFailed(Path f, IOException e) {
                    failed[0]++; WorldDeleteCleanup.LOG.warn("Could not read {}", f, e);
                    return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult postVisitDirectory(Path dir, IOException e) {
                    try { Files.delete(dir); } catch (IOException ex) { failed[0]++; WorldDeleteCleanup.LOG.warn("Could not delete {}", dir, ex); }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException | RuntimeException e) {
            failed[0]++;
            WorldDeleteCleanup.LOG.warn("Could not delete {}", start, e);
        }
        return failed[0];
    }

    // ---------- helpers ----------

    /** Only things directly in the mod's folder are ever deleted. */
    static boolean inside(Path root, Path p) {
        Path r = root.toAbsolutePath().normalize(), n = p.toAbsolutePath().normalize();
        return r.equals(n.getParent());
    }

    private static boolean safeName(String id) {
        return !id.isEmpty() && !id.equals(".") && !id.equals("..") && !id.contains("/") && !id.contains("\\");
    }

    private static List<Path> children(Path dir, boolean dirs) {
        return entries(dir, p -> dirs ? Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS) : Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS));
    }

    private static List<Path> entries(Path dir, Predicate<Path> which) {
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(which).map(p -> p.toAbsolutePath().normalize()).sorted().toList();
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    /** A Simple Backups folder is only offered if everything in it is a backup zip (guards against a bad outputPath). */
    private static boolean onlyZips(Path dir) {
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) return false;
        try (Stream<Path> s = Files.walk(dir)) {
            return s.filter(p -> !Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)).allMatch(p -> name(p).endsWith(".zip") || SYSTEM_FILES.contains(name(p)));
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** {total bytes, newest modification time} */
    private static long[] stats(List<Path> paths) {
        long[] r = {0, 0};
        for (Path start : paths) {
            try {
                Files.walkFileTree(start, new SimpleFileVisitor<>() {
                    @Override public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes a) {
                        return a.isOther() ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                    }
                    @Override public FileVisitResult visitFile(Path f, BasicFileAttributes a) {
                        r[0] += a.size();
                        r[1] = Math.max(r[1], a.lastModifiedTime().toMillis());
                        return FileVisitResult.CONTINUE;
                    }
                    @Override public FileVisitResult visitFileFailed(Path f, IOException e) { return FileVisitResult.CONTINUE; }
                    @Override public FileVisitResult postVisitDirectory(Path d, IOException e) {
                        try { FileTime t = Files.getLastModifiedTime(d, LinkOption.NOFOLLOW_LINKS); r[1] = Math.max(r[1], t.toMillis()); } catch (IOException ignored) {}
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException ignored) {}
        }
        return r;
    }

    private static String name(Path p) { return p.getFileName().toString(); }

    private static String shortId(String uuid) {
        return uuid.length() > 8 ? uuid.substring(0, 8) : uuid;
    }

    public static String human(long bytes) {
        if (bytes < 1024) return bytes + " B";
        String[] u = {"KB", "MB", "GB", "TB"};
        double v = bytes;
        int i = -1;
        do { v /= 1024; i++; } while (v >= 1024 && i < u.length - 1);
        return String.format(Locale.ROOT, v < 10 ? "%.1f %s" : "%.0f %s", v, u[i]);
    }
}
