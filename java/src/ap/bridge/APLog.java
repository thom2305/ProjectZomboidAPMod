package ap.bridge;

import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public final class APLog {
    private static final Path FILE = Paths.get(System.getProperty("user.home"), "Zomboid", "ap-bridge-debug.log");

    static final Path DEBUG_FILE = Paths.get(System.getProperty("user.home"), "Zomboid", "archipelago-debug.txt");

    private static final long MAX_BYTES = 1_000_000;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss");
    private static int lines = 0;

    private static void rotate() {
        if (lines++ % 1000 != 0) return;
        try {
            if (Files.exists(FILE) && Files.size(FILE) > MAX_BYTES) {
                Files.move(FILE, FILE.resolveSibling("ap-bridge-debug.old.log"), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ignored) { }
    }

    private static boolean debug = false;
    private static long debugChecked = 0;

    public static synchronized boolean debugEnabled() {
        long now = System.currentTimeMillis();
        if (now - debugChecked > 2000) {
            debugChecked = now;
            debug = Files.exists(DEBUG_FILE);
        }
        return debug;
    }

    // Only while the debug file exists
    public static void debug(String msg) {
        if (debugEnabled()) log(msg);
    }

    public static synchronized void log(String msg) {
        rotate();
        String line = LocalDateTime.now().format(TIME) + " " + msg;
        System.out.println(line);
        try {
            Files.writeString(FILE, line + System.lineSeparator(),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) { }
    }
    private APLog() {}
}
