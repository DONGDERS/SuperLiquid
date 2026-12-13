package io.github.liuran001.mmliquidglass;

import android.os.ParcelFileDescriptor;

import org.json.JSONObject;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public final class RemoteConfigFile {
    public static final String NAME = "superliquid-config-v1";
    public static final String PREVIEW = "glass_preview";
    private static final int MAGIC = 0x534C0001;
    private static final int MAX_BYTES = 128 * 1024;
    private static final int HASH_BYTES = 32;

    private RemoteConfigFile() {}

    public static byte[] encode(JSONObject config) throws IOException {
        byte[] bytes = config.toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_BYTES) throw new IOException("Configuration too large");
        return bytes;
    }

    public static void write(ParcelFileDescriptor fd, byte[] bytes) throws IOException {
        try (var file = new ParcelFileDescriptor.AutoCloseOutputStream(fd)) {
            byte[] frame = ByteBuffer.allocate(8 + HASH_BYTES + bytes.length)
                    .putInt(MAGIC).putInt(bytes.length).put(hash(bytes)).put(bytes).array();
            file.write(frame);
            file.getChannel().truncate(frame.length);
        }
    }

    static String read(ParcelFileDescriptor fd) throws IOException {
        try (var stream = new DataInputStream(new ParcelFileDescriptor.AutoCloseInputStream(fd))) {
            if (stream.readInt() != MAGIC) throw new IOException("Invalid configuration version");
            int size = stream.readInt();
            if (size <= 0 || size > MAX_BYTES) throw new IOException("Invalid configuration size");
            byte[] checksum = new byte[HASH_BYTES];
            stream.readFully(checksum);
            byte[] bytes = new byte[size];
            stream.readFully(bytes);
            if (!MessageDigest.isEqual(checksum, hash(bytes))) {
                throw new IOException("Incomplete configuration write");
            }
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    private static byte[] hash(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
