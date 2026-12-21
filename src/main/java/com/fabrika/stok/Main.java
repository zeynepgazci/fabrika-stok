package com.fabrika.stok;

import com.fabrika.stok.alert.ConsoleAlertListener;
import com.fabrika.stok.alert.FileAlertListener;
import com.fabrika.stok.persistence.JsonStorage;
import com.fabrika.stok.service.FactoryContext;
import com.fabrika.stok.ui.ConsoleApp;
import com.fabrika.stok.ui.ConsoleIO;
import com.fabrika.stok.ui.DemoData;
import com.fabrika.stok.util.AdjustableClock;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;

/**
 * Giriş noktası.
 * <pre>
 *   java -jar fabrika-stok.jar [--data dosya.json] [--demo] [--no-color]
 * </pre>
 */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        Path dataFile = Path.of("data", "fabrika-stok.json");
        boolean demo = false;
        boolean colors = System.console() != null;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--data" -> dataFile = Path.of(args[++i]);
                case "--demo" -> demo = true;
                case "--no-color" -> colors = false;
                case "--help", "-h" -> {
                    System.out.println("Kullanım: java -jar fabrika-stok.jar [--data dosya.json] [--demo] [--no-color]");
                    return;
                }
                default -> {
                    System.err.println("Bilinmeyen parametre: " + args[i]);
                    return;
                }
            }
        }

        PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        AdjustableClock clock = new AdjustableClock(Clock.systemDefaultZone());
        JsonStorage storage = new JsonStorage(dataFile);
        boolean freshFile = !Files.exists(dataFile);

        try (FactoryContext ctx = new FactoryContext(storage, clock)) {
            if (demo || (freshFile && ctx.store.products.isEmpty() && askDemo(out))) {
                if (!ctx.store.products.isEmpty()) {
                    out.println("Veri dosyası boş değil, demo verisi yüklenmedi: " + dataFile);
                } else {
                    out.println("Demo verisi yükleniyor (60 günlük geçmiş simüle ediliyor)...");
                    DemoData.load(ctx, clock);
                    ctx.save();
                }
            }
            ctx.alerts.addListener(new ConsoleAlertListener(out, colors));
            ctx.alerts.addListener(new FileAlertListener(Path.of("logs", "uyarilar.log")));
            ctx.inventory.runExpiryScan();
            ctx.startBackgroundMonitor(300);

            BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
            new ConsoleApp(ctx, new ConsoleIO(in, out)).run();
        }
    }

    private static boolean askDemo(PrintStream out) {
        if (System.console() == null) {
            return false;
        }
        out.print("Kayıtlı veri bulunamadı. Örnek fabrika verisi yüklensin mi? (e/h): ");
        out.flush();
        String s = System.console().readLine();
        return s != null && s.trim().toLowerCase().startsWith("e");
    }
}
