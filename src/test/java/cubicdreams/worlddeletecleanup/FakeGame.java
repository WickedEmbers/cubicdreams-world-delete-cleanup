package cubicdreams.worlddeletecleanup;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.FileUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;

/**
 * A game folder in a temporary place. It writes files the way Minecraft and the other mods do and remembers which world each file
 * belongs to. That bookkeeping doesn't use any of the mod's own code, so the tests can compare the two.
 */
final class FakeGame {
    final Path dir;
    final Map<Path, Set<String>> owners = new TreeMap<>();
    boolean flatBackups;

    FakeGame(Path dir) throws IOException {
        this.dir = dir;
        for (String s : List.of("saves", "config", "mods", "backups")) Files.createDirectories(dir.resolve(s));
        Files.writeString(dir.resolve("options.txt"), "fov:0.0");
        Files.writeString(dir.resolve("mods/some.jar"), "jar");
    }

    Path p(String rel) { return dir.resolve(rel); }

    void flat() throws IOException {
        flatBackups = true;
        Files.writeString(p("config/simplebackups-common.toml"), "outputPath = \"simplebackups\"\ncreateSubDirs = false\n");
    }

    void write(Path file, String owner) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, "data " + owner);
            owners.computeIfAbsent(file, k -> new HashSet<>()).add(owner);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void levelDat(Path file, String name) throws IOException {
        CompoundTag data = new CompoundTag(), root = new CompoundTag();
        data.putString("LevelName", name);
        root.put("Data", data);
        NbtIo.writeCompressed(root, file);
    }

    Path world(String folder, String name, String ftb) throws IOException {
        Path w = Files.createDirectories(p("saves").resolve(folder));
        levelDat(w.resolve("level.dat"), name);
        if (ftb != null) {
            Files.createDirectories(w.resolve("ftbteams"));
            Files.writeString(w.resolve("ftbteams/ftbteams.snbt"), "{\n\tid: \"" + ftb + "\"\n\textra: { }\n}\n");
        }
        return w;
    }

    /** What Minecraft and the mods write outside saves/ while someone plays this world. */
    void play(String folder, String name, String ftb, String... dates) throws IOException {
        write(p("ESM").resolve(FileUtil.findAvailableName(Path.of(""), name.strip(), "")).resolve("anchors.dat"), folder);
        if (ftb != null) write(p("local/ftbchunks/data").resolve(ftb).resolve("minecraft_overworld/0,0.png"), folder);
        write(p("config/jei/world/local").resolve(FileUtil.sanitizeName(folder).trim()).resolve("bookmarks.ini"), folder);
        for (String date : dates) {
            Path sb = flatBackups ? p("simplebackups") : p("simplebackups").resolve(folder);
            Files.createDirectories(sb);
            write(sb.resolve(FileUtil.findAvailableName(sb, folder + "_" + date, ".zip")), folder);
            write(p("backups").resolve(FileUtil.findAvailableName(p("backups"), date + "_" + folder, ".zip")), folder);
        }
    }

    WorldInfo delete(String folder) throws IOException {
        Path w = p("saves").resolve(folder);
        WorldInfo info = WorldInfo.read(w);
        remove(w);
        return info;
    }

    static void remove(Path start) throws IOException {
        if (Files.isSymbolicLink(start)) { Files.delete(start); return; }
        try (Stream<Path> s = Files.walk(start)) {
            for (Path f : s.sorted(Comparator.reverseOrder()).toList()) Files.delete(f);
        }
    }

    Leftovers.Dirs dirs() { return Leftovers.Dirs.of(dir, p("config"), p("saves"), p("backups")); }
    Leftovers scan(WorldInfo deleted) { return Leftovers.scan(dirs(), deleted); }

    static List<Leftovers.Item> ticked(Leftovers l) {
        return Stream.concat(l.forDeleted().stream(), l.orphans().stream()).filter(Leftovers.Item::defaultOn).toList();
    }

    /** What happens when the player just presses "Remove ticked". */
    Leftovers.Result pressRemove(WorldInfo deleted) { return Leftovers.clean(dirs(), deleted, ticked(scan(deleted))); }

    /** A path the way it is written between quotes in a TOML file. */
    static String toml(Object path) { return path.toString().replace("\\", "\\\\"); }

    /** Every file and link under a folder with its content. */
    static Map<String, String> snapshot(Path root) throws IOException {
        Map<String, String> m = new TreeMap<>();
        try (Stream<Path> s = Files.walk(root)) {
            for (Path f : s.toList()) {
                String rel = root.relativize(f).toString().replace('\\', '/');
                if (Files.isSymbolicLink(f)) m.put(rel, "-> " + Files.readSymbolicLink(f));
                else if (Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS)) m.put(rel, new String(Files.readAllBytes(f), java.nio.charset.StandardCharsets.ISO_8859_1));
            }
        }
        return m;
    }

    static String uuid(long n) { return new UUID(0x1234_0000_4000_0000L + n, 0x8000_0000_0000_0000L + n * 7919).toString(); }
}
