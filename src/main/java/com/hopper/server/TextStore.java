package com.hopper.server;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

//saves and loads the text attached to each vector id (null = no text)
//layout: count, then per id: byte length (-1 = none), UTF-8 bytes
final class TextStore {
    private TextStore() {}

    //temp file + atomic rename, like HnswIndex.save
    static void save(List<String> texts, Path file) throws IOException {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try (DataOutputStream out = new DataOutputStream(
                new BufferedOutputStream(Files.newOutputStream(tmp), 1 << 16))) {
            out.writeInt(texts.size());
            for (String text : texts) {
                if (text == null) {
                    out.writeInt(-1);
                } else {
                    byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
                    out.writeInt(bytes.length);
                    out.write(bytes);
                }
            }
        }
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    //a missing file means no texts saved yet
    static List<String> load(Path file) throws IOException {
        List<String> texts = new ArrayList<>();
        if (!Files.exists(file)) {
            return texts;
        }
        try (DataInputStream in = new DataInputStream(
                new BufferedInputStream(Files.newInputStream(file), 1 << 16))) {
            int count = in.readInt();
            if (count < 0) {
                throw new IOException("bad text file: " + file);
            }
            for (int i = 0; i < count; i++) {
                int length = in.readInt();
                if (length < -1) {
                    throw new IOException("bad text file: " + file);
                }
                texts.add(length == -1 ? null : new String(in.readNBytes(length), StandardCharsets.UTF_8));
            }
        }
        return texts;
    }
}
