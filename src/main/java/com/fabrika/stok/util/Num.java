package com.fabrika.stok.util;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Miktar ve para hesapları için yardımcı metotlar. */
public final class Num {
    public static final int QTY_SCALE = 3;
    public static final int MONEY_SCALE = 2;

    private Num() {
    }

    public static BigDecimal qty(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v.setScale(QTY_SCALE, RoundingMode.HALF_UP);
    }

    public static BigDecimal money(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    }

    public static BigDecimal of(String text) {
        return new BigDecimal(text.trim().replace(',', '.'));
    }

    public static BigDecimal of(double v) {
        return BigDecimal.valueOf(v);
    }

    public static boolean isPositive(BigDecimal v) {
        return v != null && v.signum() > 0;
    }

    public static boolean isZeroOrLess(BigDecimal v) {
        return v == null || v.signum() <= 0;
    }

    public static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    public static BigDecimal min(BigDecimal a, BigDecimal b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    public static BigDecimal max(BigDecimal a, BigDecimal b) {
        return a.compareTo(b) >= 0 ? a : b;
    }

    public static BigDecimal div(BigDecimal a, BigDecimal b, int scale) {
        if (b == null || b.signum() == 0) {
            return BigDecimal.ZERO;
        }
        return a.divide(b, scale, RoundingMode.HALF_UP);
    }

    /** Sondaki sıfırları atarak okunabilir metin üretir. */
    public static String fmt(BigDecimal v) {
        if (v == null) {
            return "-";
        }
        BigDecimal s = v.stripTrailingZeros();
        if (s.scale() < 0) {
            s = s.setScale(0);
        }
        return s.toPlainString();
    }

    public static String fmtMoney(BigDecimal v) {
        return money(v).toPlainString() + " TL";
    }
}
