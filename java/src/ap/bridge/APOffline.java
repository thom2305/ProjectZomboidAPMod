package ap.bridge;

import com.google.gson.Gson;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.function.BinaryOperator;

final class APOffline {
    private APOffline() {}

    static final class State {
        String seed, slot, host;
        boolean goalReached;
        APClient.SlotData slotData;
        APSave.SaveData   save;
        Set<Long> missing = new HashSet<>(), checked = new HashSet<>();
        Set<Long> unsent = new HashSet<>(), sent = new HashSet<>();
    }

    private static final String PREFIX = "archipelago-progress-", SUFFIX = ".json";
    private static final Gson GSON = new Gson();

    static synchronized void write(Path dir, State s) throws IOException {
        Path file = dir.resolve(PREFIX + safe(s.seed) + "-" + safe(s.slot) + SUFFIX);
        Path part = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(part, GSON.toJson(s));
        Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
    }

    private static String safe(String name) {
        StringBuilder sb = new StringBuilder();
        for (char c : name.toCharArray()) {
            if (c < 128 && Character.isLetterOrDigit(c)) sb.append(c);
            else sb.append('_').append(Integer.toHexString(c)).append('_');
        }
        return sb.toString();
    }

    static State find(Path dir, String seed, String slot) {
        for (State s : all(dir)) if (s.seed.equals(seed) && s.slot.equals(slot)) return s;
        return null;
    }

    static State findByHost(Path dir, String host, String slot) {
        for (State s : all(dir)) if (s.host != null && s.host.equalsIgnoreCase(host) && s.slot.equals(slot)) return s;
        return null;
    }

    private static synchronized List<State> all(Path dir) {
        List<State> found = new ArrayList<>();
        if (dir == null || !Files.isDirectory(dir)) return found;
        Map<Path, Long> files = new HashMap<>();
        try (var list = Files.newDirectoryStream(dir, PREFIX + "*" + SUFFIX)) {
            for (Path f : list) files.put(f, Files.getLastModifiedTime(f).toMillis());
        } catch (IOException e) {
            APLog.log("[AP Offline] " + e);
        }
        List<Path> order = new ArrayList<>(files.keySet());
        order.sort(Comparator.comparing(files::get).reversed());
        for (Path f : order) {
            try {
                State s = GSON.fromJson(Files.readString(f), State.class);
                if (s == null || s.seed == null || s.slot == null || s.slotData == null || s.save == null
                        || s.missing == null || s.checked == null || s.unsent == null || s.sent == null) {
                    throw new IOException("incomplete");
                }
                s.save.makeThreadSafe();
                found.add(s);
            } catch (IOException | RuntimeException e) {
                APLog.log("[AP Offline] " + f.getFileName() + " could not be read: " + e);
            }
        }
        return found;
    }

    // Merged in place: the game may be changing it
    static void merge(APSave.SaveData ours, APSave.SaveData server) {
        server.xpByUid.forEach((uid, perks) -> {
            Map<String, Double> mine = ours.xpByUid.computeIfAbsent(uid, k -> new java.util.concurrent.ConcurrentHashMap<>());
            perks.forEach((perk, xp) -> mine.merge(perk, xp, Math::max));
        });
        ours.checkedMilestones.addAll(server.checkedMilestones);
        BinaryOperator<Integer> max = Math::max;
        server.checkedSkills.forEach((skill, level) -> ours.checkedSkills.merge(skill, level, max));
        ours.watchedVhs.addAll(server.watchedVhs);
        if (server.killBase + server.lastKills > ours.killBase + ours.lastKills) {
            ours.killBase  = server.killBase;
            ours.lastKills = server.lastKills;
        }
        if (ours.releasedBy == null) ours.releasedBy = server.releasedBy;

        if (server.lastReceivedItemIndex > ours.lastReceivedItemIndex) {
            replace(ours.progressiveSkills, server.progressiveSkills);
            replace(ours.progressiveBooks,  server.progressiveBooks);
            replace(ours.xpMultiplierTiers, server.xpMultiplierTiers);
            replace(ours.recipeTiers,       server.recipeTiers);
            replace(ours.utilities,         server.utilities);
            ours.utilityWorld = server.utilityWorld;
            ours.receivedTraits.addAll(server.receivedTraits);
            ours.receivedMagazines.addAll(server.receivedMagazines);
            ours.unlockedKinds.addAll(server.unlockedKinds);
            ours.lastReceivedItemIndex = server.lastReceivedItemIndex;
        }
    }

    private static <V> void replace(Map<String, V> ours, Map<String, V> server) {
        ours.keySet().retainAll(server.keySet());
        ours.putAll(server);
    }
}
