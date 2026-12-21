package com.fabrika.stok.util;

import java.util.ArrayList;
import java.util.List;

/** Konsol için basit hizalı tablo çizici. */
public final class TablePrinter {
    private final String[] headers;
    private final List<String[]> rows = new ArrayList<>();

    public TablePrinter(String... headers) {
        this.headers = headers;
    }

    public TablePrinter row(Object... values) {
        String[] r = new String[headers.length];
        for (int i = 0; i < headers.length; i++) {
            Object v = i < values.length ? values[i] : "";
            r[i] = v == null ? "-" : String.valueOf(v);
        }
        rows.add(r);
        return this;
    }

    public boolean isEmpty() {
        return rows.isEmpty();
    }

    public String render() {
        int[] w = new int[headers.length];
        for (int i = 0; i < headers.length; i++) {
            w[i] = headers[i].length();
        }
        for (String[] r : rows) {
            for (int i = 0; i < r.length; i++) {
                w[i] = Math.max(w[i], r[i].length());
            }
        }
        StringBuilder sb = new StringBuilder();
        String sep = separator(w);
        sb.append(sep).append(line(headers, w)).append(sep);
        for (String[] r : rows) {
            sb.append(line(r, w));
        }
        sb.append(sep);
        if (rows.isEmpty()) {
            sb.append("  (kayıt yok)\n");
        }
        return sb.toString();
    }

    private static String separator(int[] w) {
        StringBuilder sb = new StringBuilder("+");
        for (int x : w) {
            sb.append("-".repeat(x + 2)).append('+');
        }
        return sb.append('\n').toString();
    }

    private static String line(String[] cells, int[] w) {
        StringBuilder sb = new StringBuilder("|");
        for (int i = 0; i < w.length; i++) {
            sb.append(' ').append(pad(cells[i], w[i])).append(" |");
        }
        return sb.append('\n').toString();
    }

    private static String pad(String s, int width) {
        return s + " ".repeat(Math.max(0, width - s.length()));
    }

    @Override
    public String toString() {
        return render();
    }
}
