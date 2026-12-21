package com.fabrika.stok.model;

public enum AlertLevel {
    INFO("BİLGİ"),
    WARNING("UYARI"),
    CRITICAL("KRİTİK");

    private final String label;

    AlertLevel(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
