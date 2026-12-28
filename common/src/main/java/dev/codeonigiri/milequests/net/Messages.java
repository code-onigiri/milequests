package dev.codeonigiri.milequests.net;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.ToNumberPolicy;
import com.google.gson.reflect.TypeToken;
import dev.codeonigiri.milequests.data.Maps;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * The one wire format of the mod: a map as gzipped JSON, cut into chunks small enough for a
 * custom payload. The first byte of a chunk says whether it is the last one.
 */
public final class Messages {
    /** Below vanilla's limit for client to server payloads. */
    private static final int CHUNK = 30_000;
    public static final int MAX_SIZE = 8 * 1024 * 1024;
    private static final Gson GSON = new GsonBuilder()
            .setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE)
            .disableHtmlEscaping()
            .create();

    public static List<byte[]> encode(Map<String, Object> message) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream zip = new GZIPOutputStream(bytes)) {
            zip.write(GSON.toJson(message).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        byte[] data = bytes.toByteArray();
        List<byte[]> chunks = new ArrayList<>();
        for (int start = 0; start < data.length; start += CHUNK) {
            int length = Math.min(CHUNK, data.length - start);
            byte[] chunk = new byte[length + 1];
            chunk[0] = (byte) (start + length == data.length ? 1 : 0);
            System.arraycopy(data, start, chunk, 1, length);
            chunks.add(chunk);
        }
        return chunks;
    }

    /** Reassembles the chunks arriving from one peer. */
    public static final class Decoder {
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();

        public void accept(byte[] chunk, Consumer<Map<String, Object>> receiver) {
            accept(chunk, MAX_SIZE, receiver);
        }

        /** Drops messages larger than {@code limit}, compressed or not. */
        public void accept(byte[] chunk, int limit, Consumer<Map<String, Object>> receiver) {
            if (chunk.length == 0 || buffer.size() + chunk.length - 1 > limit) {
                buffer.reset();
                return;
            }
            buffer.write(chunk, 1, chunk.length - 1);
            if (chunk[0] == 0) {
                return;
            }
            byte[] data = buffer.toByteArray();
            buffer.reset();
            try (InputStream zip = new GZIPInputStream(new ByteArrayInputStream(data))) {
                byte[] json = zip.readNBytes(limit + 1);
                if (json.length > limit) {
                    return;
                }
                Map<String, Object> message = GSON.fromJson(new String(json, StandardCharsets.UTF_8),
                        new TypeToken<Map<String, Object>>() {
                        }.getType());
                receiver.accept(Maps.copy(message));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    public static Map<String, Object> of(String type, Object... keysAndValues) {
        Map<String, Object> message = new java.util.LinkedHashMap<>();
        message.put("type", type);
        for (int i = 0; i < keysAndValues.length; i += 2) {
            message.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return message;
    }
}
