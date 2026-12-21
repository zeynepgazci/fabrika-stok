package com.fabrika.stok.model;

public enum MovementType {
    RECEIPT("Giriş", 1),
    ISSUE("Çıkış", -1),
    TRANSFER_OUT("Transfer Çıkış", -1),
    TRANSFER_IN("Transfer Giriş", 1),
    ADJUSTMENT_PLUS("Sayım Fazlası", 1),
    ADJUSTMENT_MINUS("Sayım Eksiği", -1),
    PRODUCTION_CONSUME("Üretim Sarfı", -1),
    PRODUCTION_OUTPUT("Üretimden Giriş", 1),
    SCRAP("Fire / Hurda", -1);

    private final String label;
    private final int sign;

    MovementType(String label, int sign) {
        this.label = label;
        this.sign = sign;
    }

    public String label() {
        return label;
    }

    public int sign() {
        return sign;
    }

    /** Talep (tüketim) olarak sayılan hareketler; tahminlemede kullanılır. */
    public boolean isConsumption() {
        return this == ISSUE || this == PRODUCTION_CONSUME;
    }
}
