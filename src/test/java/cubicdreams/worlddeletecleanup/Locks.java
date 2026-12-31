package cubicdreams.worlddeletecleanup;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.condition.OS;

/** Makes a file impossible to delete for a while, in the way each system does it. */
final class Locks {
    private Locks() {}

    static AutoCloseable lock(Path file) throws Exception {
        if (OS.WINDOWS.isCurrentOs()) return new RandomAccessFile(file.toFile(), "rw"); // open in another program
        String[] cmd = OS.MAC.isCurrentOs() ? new String[] {"chflags", "uchg", "nouchg"} : new String[] {"chattr", "+i", "-i"};
        boolean ok;
        try {
            ok = run(cmd[0], cmd[1], file.toString()) == 0;
        } catch (IOException e) {
            ok = false;
        }
        Assumptions.assumeTrue(ok, "this file system can't lock files");
        return () -> run(cmd[0], cmd[2], file.toString());
    }

    static int run(String... cmd) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes());
        int code = p.waitFor();
        if (code != 0) System.out.println(String.join(" ", cmd) + ": " + out);
        return code;
    }
}
