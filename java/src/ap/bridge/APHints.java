package ap.bridge;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import io.github.archipelagomw.Client;
import io.github.archipelagomw.network.APPacket;
import io.github.archipelagomw.network.APPacketType;
import io.github.archipelagomw.network.server.ConnectedPacket;
import io.github.archipelagomw.network.server.RoomUpdatePacket;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.List;

final class APHints {
    private APHints() {}

    static final int UNSPECIFIED = 0, NO_PRIORITY = 10, AVOID = 20, PRIORITY = 30, FOUND = 40;

    record Hint(int receiver, String receiverName, int finder, String finderName, String item, int itemColor,
                long locationId, String location, boolean found, int status) {}

    private static volatile List<Hint> hints = null;
    private static volatile int version = 0;

    static List<Hint> hints() { return hints; }

    static int version() { return version; }

    static synchronized void set(List<Hint> list) {
        hints = List.copyOf(list);
        version++;
    }

    static synchronized void clear() {
        hints = null;
        points = percent = -1;
        version++;
    }

    static String statusName(int status) {
        return switch (status) {
            case FOUND       -> "Found";
            case PRIORITY    -> "Priority";
            case AVOID       -> "Avoid";
            case NO_PRIORITY -> "No priority";
            default          -> "Unspecified";
        };
    }

    static int statusColor(int status) {
        return switch (status) {
            case FOUND       -> APConsole.GREEN;
            case PRIORITY    -> APConsole.PLUM;
            case AVOID       -> APConsole.SALMON;
            case NO_PRIORITY -> APConsole.SLATEBLUE;
            default          -> APConsole.WHITE;
        };
    }

    private static volatile int points = -1, percent = -1;

    static int points() { return points; }

    static int cost(int locations) {
        int p = percent;
        return p < 0 ? -1 : p == 0 ? 0 : Math.max(1, (int) (p * 0.01 * locations));
    }

    static void setPercent(int hintCost) { percent = hintCost; }

    // The library loses the hint points, so they are read from its packets
    static void watch(Client client) {
        points = -1;
        try {
            Field socketField = Client.class.getDeclaredField("webSocket");
            socketField.setAccessible(true);
            Object socket = socketField.get(client);
            Field gsonField = socket.getClass().getDeclaredField("gson");
            gsonField.setAccessible(true);
            Gson gson = (Gson) gsonField.get(socket);
            gsonField.set(socket, gson.newBuilder().registerTypeAdapterFactory(new PointReader()).create());
        } catch (ReflectiveOperationException | RuntimeException e) {
            APLog.log("[AP Hints] hint points are not shown: " + e);
        }
    }

    private static final class PointReader implements TypeAdapterFactory {
        @Override public <T> TypeAdapter<T> create(Gson gson, TypeToken<T> type) {
            if (type.getRawType() != RoomUpdatePacket.class && type.getRawType() != ConnectedPacket.class) return null;
            TypeAdapter<T> original = gson.getDelegateAdapter(this, type);
            return new TypeAdapter<>() {
                @Override public T read(JsonReader in) throws IOException {
                    JsonElement json = JsonParser.parseReader(in);
                    if (json.isJsonObject()) note(json.getAsJsonObject());
                    return original.fromJsonTree(json);
                }
                @Override public void write(JsonWriter out, T value) throws IOException { original.write(out, value); }
            };
        }
    }

    private static void note(JsonObject packet) {
        try {
            if (packet.has("hint_points")) points  = packet.get("hint_points").getAsInt();
            if (packet.has("hint_cost"))   percent = packet.get("hint_cost").getAsInt();
        } catch (RuntimeException e) {
            APLog.log("[AP Hints] hint points: " + e);
        }
    }

    @SuppressWarnings("unused")
    // UpdateHintPacket of the library cannot be filled
    static final class StatusUpdate extends APPacket {
        private final int player;
        private final long location;
        private final int status;

        StatusUpdate(Hint hint, int status) {
            super(APPacketType.UpdateHint);
            this.player   = hint.finder();
            this.location = hint.locationId();
            this.status   = status;
        }
    }
}
