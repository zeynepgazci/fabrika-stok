package com.fabrika.stok.alert;

import com.fabrika.stok.model.Alert;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Uyarıları denetim amacıyla bir log dosyasına ekler. */
public class FileAlertListener implements AlertListener {
    private final Path file;

    public FileAlertListener(Path file) {
        this.file = file;
    }

    @Override
    public void onAlertRaised(Alert a) {
        write(String.format("%s\tRAISED\t%s\t%s\t%s\t%s%n", a.getCreatedAt(), a.getLevel(), a.getType(), a.getSku(),
                a.getMessage()));
    }

    @Override
    public void onAlertResolved(Alert a) {
        write(String.format("%s\tRESOLVED\t%s\t%s\t%s%n", a.getResolvedAt(), a.getLevel(), a.getType(), a.getSku()));
    }

    private synchronized void write(String line) {
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(file, line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            System.err.println("Uyarı log dosyasına yazılamadı: " + e.getMessage());
        }
    }
}
