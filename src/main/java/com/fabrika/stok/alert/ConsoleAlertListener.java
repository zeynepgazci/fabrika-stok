package com.fabrika.stok.alert;

import com.fabrika.stok.model.Alert;
import com.fabrika.stok.model.AlertLevel;

import java.io.PrintStream;

/** Uyarıları renkli olarak konsola basar. */
public class ConsoleAlertListener implements AlertListener {
    private static final String RESET = "\u001B[0m";
    private static final String RED = "\u001B[1;31m";
    private static final String YELLOW = "\u001B[1;33m";
    private static final String CYAN = "\u001B[36m";
    private static final String GREEN = "\u001B[32m";

    private final PrintStream out;
    private final boolean colors;

    public ConsoleAlertListener(PrintStream out, boolean colors) {
        this.out = out;
        this.colors = colors;
    }

    @Override
    public void onAlertRaised(Alert a) {
        String color = a.getLevel() == AlertLevel.CRITICAL ? RED : a.getLevel() == AlertLevel.WARNING ? YELLOW : CYAN;
        String bell = a.getLevel() == AlertLevel.CRITICAL ? "\u0007" : "";
        out.println(paint(color, bell + "  >>> [" + a.getLevel().label() + "] " + a.getType().label()
                + " | " + a.getMessage()));
    }

    @Override
    public void onAlertResolved(Alert a) {
        out.println(paint(GREEN, "  <<< [ÇÖZÜLDÜ] " + a.getType().label() + " | " + a.getSku()));
    }

    private String paint(String color, String text) {
        return colors ? color + text + RESET : text;
    }
}
