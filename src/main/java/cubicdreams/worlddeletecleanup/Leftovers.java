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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import net.minecraft.FileUtil;
import net.minecraft.client.Minecraft;
import net.neoforged.fml.loading.FMLPaths;

/**
 * Finds files other mods keep per world outside saves/, and deletes the chosen ones.
 * Every path is checked to lie inside its mod's own folder before anything is deleted.
 */
public record Leftovers(@Nullable WorldInfo deleted, List<Item> forDeleted, List<Item> orphans) {

    /** One thing that can be removed. {@code key} is the translation key of its label, {@code arg} the name shown. */
    public record Item(String key, String arg, List<Path> paths, Path root, long bytes, long newestMillis,
                       boolean defaultOn, @Nullable String sharedWith) {}

    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}_\\d{2}-\\d{2}-\\d{2}");
    private static final Pattern VANILLA_BACKUP = Pattern.compile("^(" + DATE + ")_(.+?)( \\(\\d+\\))?\\.zip$");
    private static final Pattern SB_OUTPUT = Pattern.compile("(?m)^\\s*outputPath\\s*=\\s*\"([^\"]*)\"");
    private static final Pattern SB_SUBDIRS = Pattern.compile("(?m)^\\s*createSubDirs\\s*=\\s*(true|false)");
    private static final String ESM_SERVERS = "ServerWorld"; // ESM's shared name for every multiplayer server

    // ---------- folders ----------

    private record Dirs(Path game, Path saves, Path backups, Path esm, Path ftb, Path jeiLocal, Path jeiServer,
                        Path jmSp, Path jmMp, @Nullable Path sb, boolean sbSubDirs) {}

    private static Dirs dirs() {
        Minecraft mc = Minecraft.getInstance();
        Path game = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize();
        Path config = FMLPaths.CONFIGDIR.get().toAbsolutePath().normalize();
        Path saves = mc.getLevelSource().getBaseDir().toAbsolutePath().normalize();
        Path backups = mc.getLevelSource().getBackupPath().toAbsolutePath().normalize();
        Path jei = config.resolve("jei").resolve("world");
        Path jm = game.resolve("journeymap").resolve("data");

        // Simple Backups: read its output folder; refuse anything that could be the game folder or a parent of it.
        Path sb = null;
        boolean subDirs = true;
        Path sbConfig = config.resolve("simplebackups-common.toml");
        String out = "simplebackups";
        try {
            if (Files.isRegularFile(sbConfig)) {
                String toml = Files.readString(sbConfig, StandardCharsets.UTF_8);
                Matcher m = SB_OUTPUT.matcher(toml);
                if (m.find()) out = m.group(1);
                Matcher s = SB_SUBDIRS.matcher(toml);
                if (s.find()) subDirs = Boolean.parseBoolean(s.group(1));
            }
            if (!out.isBlank()) {
                Path p = Path.of(out);
                p = (p.isAbsolute() ? p : game.resolve(p)).toAbsolutePath().normalize();
                if (!game.startsWith(p) && !p.equals(saves) && !p.equals(config) && !saves.startsWith(p)) sb = p;
            }
        } catch (Exception e) {
            WorldDeleteCleanup.LOG.warn("Could not read Simple Backups config; skipping its backups", e);
        }
        return new Dirs(game, saves, backups, game.resolve("ESM"), game.resolve("local").resolve("ftbchunks").resolve("data"),
                jei.resolve("local"), jei.resolve("server"), jm.resolve("sp"), jm.resolve("mp"), sb, subDirs);
    }

    // ---------- scanning ----------

    /** @param deleted the world just deleted, or null to list only older leftovers. */
    public static Leftovers scan(@Nullable WorldInfo deleted) {
        Dirs d = dirs();
        List<WorldInfo> worlds = existingWorlds(d.saves);
        Set<String> ids = new HashSet<>();
        Map<String, String> esmNames = new HashMap<>(); // ESM folder name -> world folder that uses it
        Map<String, String> ftbIds = new HashMap<>();   // FTB id -> world folder that uses it
        for (WorldInfo w : worlds) {
            ids.add(w.levelId());
            String esm = esmName(w.displayName());
            if (esm != null) esmNames.putIfAbsent(esm, w.levelId());
            if (w.ftbId() != null) ftbIds.putIfAbsent(w.ftbId(), w.levelId());
        }

        List<Item> mine = new ArrayList<>();
        Set<Path> taken = new HashSet<>();
        if (deleted != null && safeName(deleted.levelId())) {
            String id = deleted.levelId();
            String esm = esmName(deleted.displayName());
            if (esm != null && !esm.equals(ESM_SERVERS))
                dir(mine, "esm", deleted.displayName(), d.esm, d.esm.resolve(esm), true, esmNames.get(esm));
            if (deleted.ftbId() != null)
                dir(mine, "ftbchunks", id, d.ftb, d.ftb.resolve(deleted.ftbId()), true, ftbIds.get(deleted.ftbId()));
            dir(mine, "jei", id, d.jeiLocal, d.jeiLocal.resolve(id), true, null);
            if (d.sb != null) sbItem(mine, d, id, true);
            vanillaBackups(mine, d.backups, id, true);
            mine.forEach(i -> taken.addAll(i.paths()));
        }

        List<Item> orphans = new ArrayList<>();
        for (Path p : children(d.esm, true)) {
            String n = p.getFileName().toString();
            if (taken.contains(p) || esmNames.containsKey(n)) continue;
            dir(orphans, n.equals(ESM_SERVERS) ? "esm.servers" : "esm.old", n, d.esm, p, false, null);
        }
        for (Path p : children(d.ftb, true)) {
            if (taken.contains(p) || ftbIds.containsKey(p.getFileName().toString().toLowerCase())) continue;
            dir(orphans, "ftbchunks.old", shortId(p.getFileName().toString()), d.ftb, p, false, null);
        }
        for (Path p : children(d.jeiLocal, true)) {
            if (taken.contains(p) || ids.contains(p.getFileName().toString())) continue;
            dir(orphans, "jei.old", p.getFileName().toString(), d.jeiLocal, p, false, null);
        }
        for (Path p : children(d.jeiServer, true)) dir(orphans, "jei.server", p.getFileName().toString(), d.jeiServer, p, false, null);
        for (Path p : children(d.jmSp, true)) {
            if (jmBelongsToWorld(p.getFileName().toString(), ids)) continue;
            dir(orphans, "journeymap.old", p.getFileName().toString(), d.jmSp, p, false, null);
        }
        for (Path p : children(d.jmMp, true)) dir(orphans, "journeymap.server", p.getFileName().toString(), d.jmMp, p, false, null);
        if (d.sb != null && d.sbSubDirs) {
            for (Path p : children(d.sb, true)) {
                if (taken.contains(p) || ids.contains(p.getFileName().toString())) continue;
                if (onlyZips(p)) dir(orphans, "simplebackups.old", p.getFileName().toString(), d.sb, p, false, null);
            }
        }
        Map<String, List<Path>> oldBackups = new HashMap<>();
        for (Path p : children(d.backups, false)) {
            Matcher m = VANILLA_BACKUP.matcher(p.getFileName().toString());
            if (!m.matches() || taken.contains(p)) continue;
            String world = m.group(2);
            if (worlds.stream().noneMatch(w -> FileUtil.sanitizeName(w.levelId()).equals(world)))
                oldBackups.computeIfAbsent(world, k -> new ArrayList<>()).add(p);
        }
        oldBackups.forEach((world, files) -> add(orphans, "backups.old", world, files, d.backups, false, null));
        return new Leftovers(deleted, mine, orphans);
    }

    private static List<WorldInfo> existingWorlds(Path saves) {
        List<WorldInfo> list = new ArrayList<>();
        for (Path p : children(saves, true)) if (Files.exists(p.resolve("level.dat"))) list.add(WorldInfo.read(p));
        return list;
    }

    /** The folder name Extreme Sound Muffler 3.57 uses: FileUtil.findAvailableName(Path.of(""), name.strip(), ""). */
    @Nullable
    static String esmName(@Nullable String displayName) {
        if (displayName == null || displayName.isBlank()) return null;
        try {
            return FileUtil.findAvailableName(Path.of(""), displayName.strip(), "");
        } catch (IOException e) {
            return null;
        }
    }

    /** JourneyMap names its folder after the world folder; newer versions may add a suffix after "_". */
    private static boolean jmBelongsToWorld(String jmName, Set<String> ids) {
        for (String id : ids) {
            String alt = id.replaceAll("\\W+", "~");
            if (jmName.equals(id) || jmName.equals(alt) || jmName.startsWith(id + "_") || jmName.startsWith(alt + "_")) return true;
        }
        return false;
    }

    private static void sbItem(List<Item> out, Dirs d, String id, boolean on) {
        if (d.sbSubDirs) {
            Path p = d.sb.resolve(id);
            if (onlyZips(p)) dir(out, "simplebackups", id, d.sb, p, on, null);
        } else {
            Pattern flat = Pattern.compile("^" + Pattern.quote(id) + "_" + DATE + ".*\\.zip$");
            List<Path> files = children(d.sb, false).stream().filter(p -> flat.matcher(p.getFileName().toString()).matches()).toList();
            add(out, "simplebackups", id, files, d.sb, on, null);
        }
    }

    private static void vanillaBackups(List<Item> out, Path backups, String id, boolean on) {
        String name = FileUtil.sanitizeName(id);
        List<Path> files = new ArrayList<>();
        for (Path p : children(backups, false)) {
            Matcher m = VANILLA_BACKUP.matcher(p.getFileName().toString());
            if (m.matches() && m.group(2).equals(name)) files.add(p);
        }
        add(out, "backups", id, files, backups, on, null);
    }

    private static void dir(List<Item> out, String key, String arg, Path root, Path p, boolean on, @Nullable String sharedWith) {
        if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(p)) add(out, key, arg, List.of(p), root, on, sharedWith);
    }

    private static void add(List<Item> out, String key, String arg, List<Path> paths, Path root, boolean on, @Nullable String sharedWith) {
        List<Path> ok = paths.stream().map(p -> p.toAbsolutePath().normalize()).filter(p -> inside(root, p)).toList();
        if (ok.isEmpty()) return;
        long[] stats = stats(ok);
        // Something another existing world also uses is never ticked by default.
        out.add(new Item(key, arg, ok, root, stats[0], stats[1], on && sharedWith == null, sharedWith));
    }

    // ---------- deleting ----------

    /** Deletes the items; returns the number of files and folders that could not be removed. */
    public static int delete(List<Item> items) {
        int failed = 0;
        for (Item item : items) {
            for (Path p : item.paths()) {
                if (!inside(item.root(), p)) { // checked again right before deleting
                    WorldDeleteCleanup.LOG.error("Refusing to delete {}: outside {}", p, item.root());
                    failed++;
                    continue;
                }
                failed += deleteTree(p);
                WorldDeleteCleanup.LOG.info("Removed {} ({})", p, human(item.bytes()));
            }
        }
        return failed;
    }

    private static int deleteTree(Path start) {
        int[] failed = {0};
        try {
            if (Files.isSymbolicLink(start) || !Files.isDirectory(start, LinkOption.NOFOLLOW_LINKS)) {
                Files.deleteIfExists(start); // a link is removed, never followed
                return 0;
            }
            Files.walkFileTree(start, new SimpleFileVisitor<>() { // does not follow links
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
        } catch (IOException e) {
            failed[0]++;
            WorldDeleteCleanup.LOG.warn("Could not delete {}", start, e);
        }
        return failed[0];
    }

    // ---------- helpers ----------

    static boolean inside(Path root, Path p) {
        Path r = root.toAbsolutePath().normalize(), n = p.toAbsolutePath().normalize();
        return n.startsWith(r) && !n.equals(r) && n.getParent() != null;
    }

    private static boolean safeName(String id) {
        return !id.isEmpty() && !id.equals(".") && !id.equals("..") && !id.contains("/") && !id.contains("\\");
    }

    private static List<Path> children(Path dir, boolean dirs) {
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> dirs ? Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS) : Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                    .map(p -> p.toAbsolutePath().normalize()).sorted().toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    /** A Simple Backups folder is only offered if everything in it is a backup zip (guards against a bad outputPath). */
    private static boolean onlyZips(Path dir) {
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) return false;
        try (Stream<Path> s = Files.walk(dir)) {
            return s.filter(p -> !Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)).allMatch(p -> p.getFileName().toString().endsWith(".zip"));
        } catch (IOException e) {
            return false;
        }
    }

    /** {total bytes, newest modification time} */
    private static long[] stats(List<Path> paths) {
        long[] r = {0, 0};
        for (Path start : paths) {
            try {
                Files.walkFileTree(start, new SimpleFileVisitor<>() {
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

    private static String shortId(String uuid) {
        return uuid.length() > 8 ? uuid.substring(0, 8) : uuid;
    }

    public static String human(long bytes) {
        if (bytes < 1024) return bytes + " B";
        String[] u = {"KB", "MB", "GB", "TB"};
        double v = bytes;
        int i = -1;
        do { v /= 1024; i++; } while (v >= 1024 && i < u.length - 1);
        return String.format(java.util.Locale.ROOT, v < 10 ? "%.1f %s" : "%.0f %s", v, u[i]);
    }
}
