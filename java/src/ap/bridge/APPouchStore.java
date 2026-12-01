package ap.bridge;

import zombie.inventory.ItemContainer;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.BufferOverflowException;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

public final class APPouchStore {
    private static final int START_SIZE = 1 << 20;
    private static final int MAX_SIZE   = 64 << 20;

    private APPouchStore() {}

    private static int worldVersion() {
        String[][] candidates = {
            {"zombie.core.Core",        "getWorldVersion", "instance"},
            {"zombie.iso.IsoWorld",     "getWorldVersion", "static"},
            {"zombie.GameWindow",       "getWorldVersion", "static"},
        };
        for (String[] c : candidates) {
            try {
                Class<?> k = Class.forName(c[0]);
                Object target = null;
                if (c[2].equals("instance")) {
                    target = k.getMethod("getInstance").invoke(null);
                }
                Object v = k.getMethod(c[1]).invoke(target);
                if (v instanceof Number) return ((Number) v).intValue();
            } catch (Throwable ignored) {  }
        }
        try {
            Class<?> k = Class.forName("zombie.GameWindow");
            return k.getField("versionNumber").getInt(null);
        } catch (Throwable t) {
            throw new IllegalStateException("could not determine the game's world version");
        }
    }

    public static String serialize(ItemContainer container) throws Exception {
        int size = START_SIZE;
        while (true) {
            try {
                ByteBuffer buf = ByteBuffer.allocate(size);
                container.save(buf);
                buf.flip();
                byte[] raw = new byte[buf.remaining()];
                buf.get(raw);
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                try (GZIPOutputStream gz = new GZIPOutputStream(bos)) { gz.write(raw); }
                return Base64.getEncoder().encodeToString(bos.toByteArray());
            } catch (BufferOverflowException e) {
                if (size >= MAX_SIZE) throw new IllegalStateException("pouch is too big to save");
                size *= 2;
            }
        }
    }

    public static int deserialize(ItemContainer container, String base64) throws Exception {
        byte[] gz = Base64.getDecoder().decode(base64);
        byte[] raw;
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(gz))) {
            raw = in.readAllBytes();
        }
        container.removeAllItems();
        ByteBuffer buf = ByteBuffer.wrap(raw);
        container.load(buf, worldVersion());
        container.setDrawDirty(true);
        return container.getItems().size();
    }
}
