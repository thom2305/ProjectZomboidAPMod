package ap.bridge;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public final class APLogin {
    private APLogin() {}

    record Attempt(String host, String slot, String password, Path file, boolean automatic) {}

    private static final class Stored {
        String host, slot, password;
        boolean autoconnect;
    }

    private static final String NAME = "archipelago-login.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static Path    file   = null;
    private static Stored  stored = null;
    private static volatile boolean remember = false, auto = false;

    public static boolean remember()    { return remember; }
    public static boolean autoconnect() { return auto; }

    static void enterWorld(Path saveDir) {
        boolean connect;
        synchronized (APLogin.class) {
            file   = saveDir.resolve(NAME);
            stored = read(file);
            remember = stored != null;
            auto     = stored != null && stored.autoconnect;
            if (stored != null) APConsole.loadLogin(stored.host, stored.slot, stored.password);
            else APConsole.loadLogin(APConsole.DEFAULT_HOST, "", "");
            connect = auto && APBridge.getClient() == null;
        }
        if (connect) APConsole.connect(true);
    }

    static synchronized void leaveWorld() { file = null; stored = null; remember = auto = false; }

    static synchronized Path worldDir() { return file == null ? null : file.getParent(); }

    static synchronized Attempt attempt(String host, String slot, String password, boolean automatic) {
        return new Attempt(host, slot, password, file, automatic);
    }

    static synchronized void setRemember(boolean on) {
        remember = on;
        if (!on) {
            auto = false;
            stored = null;
            if (file == null) return;
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) {
                problem("The saved login could not be deleted", e);
            }
            return;
        }
        APClient c = APBridge.getClient();
        if (c != null && c.isSaveLoaded()) connected(c.login());
    }

    static synchronized void setAutoconnect(boolean on) {
        auto = on && remember;
        if (stored == null) return;
        stored.autoconnect = auto;
        write();
    }

    static synchronized void connected(Attempt a) {
        if (a == null || a.file == null || !a.file.equals(file) || !remember) return;
        Stored s = new Stored();
        s.host = a.host;
        s.slot = a.slot;
        s.password = a.password;
        s.autoconnect = auto;
        stored = s;
        write();
    }

    static synchronized void failed(Attempt a) {
        if (a != null && a.automatic && a.file != null && a.file.equals(file)) APOverlay.open();
    }

    private static Stored read(Path f) {
        if (!Files.exists(f)) return null;
        try {
            Stored s = GSON.fromJson(Files.readString(f), Stored.class);
            if (s == null) return null;
            if (s.host == null || s.host.isBlank()) s.host = APConsole.DEFAULT_HOST;
            if (s.slot == null) s.slot = "";
            if (s.password == null) s.password = "";
            return s;
        } catch (IOException | RuntimeException e) {
            problem("The saved login could not be read", e);
            return null;
        }
    }

    private static void write() {
        if (file == null) return;
        Path part = file.resolveSibling(NAME + ".tmp");
        try {
            Files.writeString(part, GSON.toJson(stored));
            Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            problem("The login could not be saved", e);
        }
    }

    // Never log the content, it holds the password
    private static void problem(String what, Exception e) {
        String why = e instanceof IOException ? e.toString() : e.getClass().getSimpleName();
        APConsole.add(what + ": " + why, APConsole.RED);
        APLog.log("[AP Login] " + what + ": " + why);
    }
}
