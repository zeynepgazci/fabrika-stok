package com.fabrika.stok.persistence;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.function.Function;

/** Veriyi JSON dosyasında saklar. Yazma işlemi geçici dosya + atomik taşıma ile yapılır. */
public class JsonStorage {
    private final Path file;
    private final Gson gson;

    public JsonStorage(Path file) {
        this.file = file;
        this.gson = new GsonBuilder()
                .setPrettyPrinting()
                .registerTypeAdapter(LocalDate.class, adapter(LocalDate::toString, LocalDate::parse).nullSafe())
                .registerTypeAdapter(LocalDateTime.class, adapter(LocalDateTime::toString, LocalDateTime::parse).nullSafe())
                .create();
    }

    public Path getFile() {
        return file;
    }

    public synchronized DataStore load() {
        if (!Files.exists(file)) {
            return new DataStore();
        }
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            DataStore ds = gson.fromJson(r, DataStore.class);
            return ds == null ? new DataStore() : ds.normalize();
        } catch (IOException e) {
            throw new UncheckedIOException("Veri dosyası okunamadı: " + file, e);
        }
    }

    public synchronized void save(DataStore store) {
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                gson.toJson(store, w);
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("Veri dosyası yazılamadı: " + file, e);
        }
    }

    private static <T> TypeAdapter<T> adapter(Function<T, String> toText, Function<String, T> fromText) {
        return new TypeAdapter<>() {
            @Override
            public void write(JsonWriter out, T value) throws IOException {
                out.value(toText.apply(value));
            }

            @Override
            public T read(JsonReader in) throws IOException {
                if (in.peek() == JsonToken.NULL) {
                    in.nextNull();
                    return null;
                }
                return fromText.apply(in.nextString());
            }
        };
    }
}
