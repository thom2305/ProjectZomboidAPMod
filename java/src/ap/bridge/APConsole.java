package ap.bridge;

import io.github.archipelagomw.Print.APPrint;
import io.github.archipelagomw.Print.APPrintPart;
import io.github.archipelagomw.Print.APPrintType;

import java.util.ArrayList;
import java.util.List;

public final class APConsole {
    private APConsole() {}

    public record Part(String text, int color) {}

    public static final int WHITE = 0xFFFFFF, RED = 0xEE0000, GREEN = 0x00FF7F, YELLOW = 0xFAFAD2, BLUE = 0x6495ED,
            MAGENTA = 0xEE00EE, CYAN = 0x00EEEE, SLATEBLUE = 0x6D8BE8, PLUM = 0xAF99EF, SALMON = 0xFA8072,
            ORANGE = 0xFF7700, GREY = 0xA0A0A0;

    private static final int MAX_LINES = 8000;

    private static final List<List<Part>> lines = new ArrayList<>();
    private static long added = 0;

    public static synchronized void add(List<Part> line) {
        lines.add(List.copyOf(line));
        added++;
        if (lines.size() > MAX_LINES) lines.subList(0, MAX_LINES / 8).clear();
    }

    public static void add(String text, int color) {
        for (String l : String.valueOf(text).split("\n")) add(List.of(new Part(l, color)));
    }

    public static void add(String text) { add(text, WHITE); }

    public static synchronized long version() { return added; }

    public static synchronized List<List<Part>> lines() { return new ArrayList<>(lines); }

    static synchronized String richText(int max) {
        StringBuilder out = new StringBuilder();
        for (List<Part> line : lines.subList(Math.max(0, lines.size() - max), lines.size())) {
            if (out.length() > 0) out.append(" <LINE> ");
            for (Part p : line) {
                out.append(String.format(java.util.Locale.ROOT, " <RGB:%.2f,%.2f,%.2f> ", (p.color >> 16 & 255) / 255f,
                        (p.color >> 8 & 255) / 255f, (p.color & 255) / 255f));
                out.append(p.text.replace("<", "&lt;").replace(">", "&gt;"));
            }
        }
        return out.toString();
    }

    static void print(APPrint print, int mySlot, String myAlias) {
        if (print == null || print.parts == null) return;
        List<Part> line = new ArrayList<>();
        List<List<Part>> out = new ArrayList<>();
        for (APPrintPart p : print.parts) {
            if (p == null || p.text == null) continue;
            int color = colorOf(p, myAlias);
            String[] pieces = p.text.split("\n", -1);
            for (int i = 0; i < pieces.length; i++) {
                if (i > 0) { out.add(line); line = new ArrayList<>(); }
                if (!pieces[i].isEmpty()) line.add(new Part(pieces[i], color));
            }
        }
        out.add(line);
        for (List<Part> l : out) if (!l.isEmpty()) add(l);
    }

    private static int colorOf(APPrintPart p, String myAlias) {
        if (p.type == APPrintType.playerID)     return p.text.equals(myAlias) ? MAGENTA : YELLOW;
        if (p.type == APPrintType.playerName)   return YELLOW;
        if (p.type == APPrintType.itemID || p.type == APPrintType.itemName) return itemColor(p.flags);
        if (p.type == APPrintType.locationID || p.type == APPrintType.locationName) return GREEN;
        if (p.type == APPrintType.entranceName) return BLUE;
        if (p.color == null) return WHITE;
        return switch (p.color) {
            case red, red_bg         -> RED;
            case green, green_bg     -> GREEN;
            case yellow, yellow_bg, gold -> YELLOW;
            case blue, blue_bg       -> BLUE;
            case magenta, magenta_bg, purple_bg -> MAGENTA;
            case cyan, cyan_bg       -> CYAN;
            case black, black_bg     -> GREY;
            default                  -> WHITE;
        };
    }

    static int itemColor(int flags) {
        if ((flags & 1) != 0) return PLUM;
        if ((flags & 2) != 0) return SLATEBLUE;
        if ((flags & 4) != 0) return SALMON;
        return CYAN;
    }

    private static final List<String> history = new ArrayList<>();

    public static synchronized List<String> history() { return new ArrayList<>(history); }

    private static synchronized void remember(String line) {
        if (history.isEmpty() || !history.get(history.size() - 1).equals(line)) history.add(line);
        if (history.size() > 100) history.remove(0);
    }

    public static void submit(String input) {
        String line = input == null ? "" : input.strip();
        if (line.isEmpty()) return;
        remember(line);
        try {
            if (line.startsWith("/")) command(line);
            else {
                APClient c = APBridge.getClient();
                if (c == null || c.isOffline() || !c.isConnected()) add("Not connected: nothing was sent.", RED);
                else c.sendChat(line);
            }
        } catch (Throwable t) {
            add("That did not work: " + t, RED);
            APLog.log("[AP Console] '" + line + "' failed: " + t);
        }
    }

    private static final String[][] HELP = {
        {"/help",               "This list. The server's own commands start with ! (try !help)."},
        {"/connect [host:port]", "Connect, with the slot and password of the window."},
        {"/reconnect",          "Try the server again (offline mode)."},
        {"/disconnect",         "Disconnect from the server, or leave offline mode."},
        {"/status",             "How far you are: goal, checks, items, skills, recipes, water and electricity."},
        {"/received",           "Every item you received."},
        {"/missing [text]",     "Checks you have not done yet, only those containing the text if there is one."},
        {"/items",              "Every item name of this game."},
        {"/locations",          "Every location name of this game."},
        {"/ready",              "Tell the server you are ready, or not ready anymore."},
    };

    static final String DEFAULT_HOST = "archipelago.gg:38281";
    private static volatile String host = DEFAULT_HOST, slot = "", password = "";
    private static volatile int loginVersion = 0;

    static void loadLogin(String newHost, String newSlot, String newPassword) {
        setLogin(newHost, newSlot, newPassword);
        loginVersion++;
    }

    static int loginVersion() { return loginVersion; }
    static String slot()      { return slot; }
    static String password()  { return password; }

    public static void setLogin(String newHost, String newSlot, String newPassword) {
        host = newHost.strip();
        slot = newSlot.strip();
        password = newPassword;
    }

    public static String host() { return host; }

    public static void connect() { connect(false); }

    static void connect(boolean automatic) {
        if (host.isEmpty()) { add("Host:Port is required.", RED); return; }
        if (slot.isEmpty()) { add("Slot name is required.", RED); return; }
        if (state() == State.CONNECTED) { add("Already connected."); return; }
        APClient c = APBridge.getClient();
        if (c != null && c.isOffline()) {
            if (c.isConnecting()) { add("Already connecting."); return; }
            if (!slot.equals(c.getMyName())) { add("/disconnect first to use another slot.", RED); return; }
            add("Reconnecting to " + host + " as " + slot + "...");
            c.tryAgain(host, APLogin.attempt(host, slot, password, automatic));
            return;
        }
        add("Connecting to " + host + " as " + slot + "...");
        APBridge.start(host, slot, password, APLogin.attempt(host, slot, password, automatic));
    }

    public static void reconnect() {
        APClient c = APBridge.getClient();
        if (c != null && c.isOffline()) connect();
        else add(state() == State.CONNECTED ? "Already connected." : "Not in offline mode: use /connect.");
    }

    public static void disconnect() {
        APClient c = APBridge.getClient();
        if (c != null && c.isOffline() && c.isConnecting()) { c.cancelAttempt(); return; }
        boolean had = c != null;
        APBridge.shutdown();
        if (!had) add("Not connected.");
    }

    public enum State { NOT_CONNECTED, CONNECTING, CONNECTED, OFFLINE }

    public static State state() {
        APClient c = APBridge.getClient();
        if (c == null) return State.NOT_CONNECTED;
        if (c.isConnecting()) return State.CONNECTING;
        if (c.isOffline()) return State.OFFLINE;
        if (c.attemptHasFailed() || !c.isConnected()) return State.NOT_CONNECTED;
        return c.isSaveLoaded() ? State.CONNECTED : State.CONNECTING;
    }

    static int waitingChecks() {
        APClient c = APBridge.getClient();
        return c == null ? 0 : c.waitingChecks();
    }

    private static boolean ready = false;

    private static void command(String line) {
        String[] p = line.substring(1).split("\\s+", 2);
        String arg = p.length > 1 ? p[1].strip() : "";
        switch (p[0].toLowerCase(java.util.Locale.ROOT)) {
            case "help" -> {
                for (String[] h : HELP) add(List.of(new Part(h[0] + "  ", YELLOW), new Part(h[1], WHITE)));
            }
            case "connect" -> {
                if (!arg.isEmpty()) host = arg;
                connect();
            }
            case "reconnect"  -> reconnect();
            case "disconnect" -> disconnect();
            case "status"     -> status();
            case "received"   -> { APClient c = client(); if (c != null) c.printReceived(); }
            case "missing"    -> { APClient c = client(); if (c != null) c.printMissing(arg); }
            case "items"      -> { APClient c = client(); if (c != null) c.printNames(true); }
            case "locations"  -> { APClient c = client(); if (c != null) c.printNames(false); }
            case "ready" -> {
                APClient c = client();
                if (c == null) return;
                ready = !ready;
                c.setReady(ready);
                add(ready ? "Readied up." : "Unreadied.");
            }
            default -> add("Unknown command: /" + p[0] + " (see /help)", RED);
        }
    }

    private static APClient client() {
        APClient c = APBridge.getClient();
        if (c != null && state() == State.CONNECTED) return c;
        add(c != null && c.isOffline() ? "Offline: only /status and /reconnect work." : "Not connected.", RED);
        return null;
    }

    private static void status() {
        APClient c = APBridge.getClient();
        if (c == null || !c.isOffline()) c = client();
        if (c == null) return;
        c.printStatus();
        APActions.queueLua(() -> {
            if (zombie.characters.IsoPlayer.players[0] != null) add(APUtilities.shortStatus());
        });
    }
}
