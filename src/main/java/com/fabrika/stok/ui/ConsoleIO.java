package com.fabrika.stok.ui;

import com.fabrika.stok.util.Num;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/** Doğrulamalı konsol girdi yardımcıları. */
public class ConsoleIO {
    private static final DateTimeFormatter TR_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private final BufferedReader in;
    private final PrintStream out;

    /** Girdi sona erdiğinde (EOF) fırlatılır. */
    public static class EndOfInputException extends RuntimeException {
    }

    public ConsoleIO(BufferedReader in, PrintStream out) {
        this.in = in;
        this.out = out;
    }

    public PrintStream out() {
        return out;
    }

    public void println(String s) {
        out.println(s);
    }

    public String line(String prompt) {
        out.print(prompt + ": ");
        out.flush();
        try {
            String s = in.readLine();
            if (s == null) {
                throw new EndOfInputException();
            }
            return s.trim();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public String required(String prompt) {
        while (true) {
            String s = line(prompt);
            if (!s.isEmpty()) return s;
            out.println("  ! Bu alan boş bırakılamaz.");
        }
    }

    public String optional(String prompt) {
        String s = line(prompt + " (boş geçilebilir)");
        return s.isEmpty() ? null : s;
    }

    public BigDecimal decimal(String prompt) {
        while (true) {
            String s = required(prompt);
            try {
                return Num.of(s);
            } catch (NumberFormatException e) {
                out.println("  ! Geçerli bir sayı girin (ör. 12,5).");
            }
        }
    }

    public BigDecimal positive(String prompt) {
        while (true) {
            BigDecimal v = decimal(prompt);
            if (v.signum() > 0) return v;
            out.println("  ! Değer sıfırdan büyük olmalı.");
        }
    }

    public BigDecimal decimalOr(String prompt, BigDecimal def) {
        while (true) {
            String s = line(prompt + " [" + Num.fmt(def) + "]");
            if (s.isEmpty()) return def;
            try {
                BigDecimal v = Num.of(s);
                if (v.signum() >= 0) return v;
                out.println("  ! Negatif olamaz.");
            } catch (NumberFormatException e) {
                out.println("  ! Geçerli bir sayı girin.");
            }
        }
    }

    public int integer(String prompt, int def) {
        while (true) {
            String s = line(prompt + " [" + def + "]");
            if (s.isEmpty()) return def;
            try {
                return Integer.parseInt(s);
            } catch (NumberFormatException e) {
                out.println("  ! Tam sayı girin.");
            }
        }
    }

    public LocalDate date(String prompt) {
        while (true) {
            String s = line(prompt + " (gg.aa.yyyy, boş geçilebilir)");
            if (s.isEmpty()) return null;
            try {
                return LocalDate.parse(s, TR_DATE);
            } catch (DateTimeParseException e) {
                try {
                    return LocalDate.parse(s);
                } catch (DateTimeParseException e2) {
                    out.println("  ! Tarih biçimi gg.aa.yyyy olmalı.");
                }
            }
        }
    }

    public boolean confirm(String prompt) {
        String s = line(prompt + " (e/h)");
        return s.equalsIgnoreCase("e") || s.equalsIgnoreCase("evet") || s.equalsIgnoreCase("y");
    }

    public <E extends Enum<E>> E choose(String prompt, E[] values, java.util.function.Function<E, String> label) {
        for (int i = 0; i < values.length; i++) {
            out.printf("   %d) %s%n", i + 1, label.apply(values[i]));
        }
        while (true) {
            String s = required(prompt);
            try {
                int n = Integer.parseInt(s);
                if (n >= 1 && n <= values.length) return values[n - 1];
            } catch (NumberFormatException ignored) {
                // tekrar sor
            }
            out.println("  ! 1-" + values.length + " arasında bir seçim yapın.");
        }
    }

    public static String date(LocalDate d) {
        return d == null ? "-" : d.format(TR_DATE);
    }
}
