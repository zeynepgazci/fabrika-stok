package com.fabrika.stok.model;

public enum PurchaseStatus {
    ORDERED("Sipariş Verildi"),
    PARTIALLY_RECEIVED("Kısmi Teslim"),
    RECEIVED("Teslim Alındı"),
    CANCELLED("İptal");

    private final String label;

    PurchaseStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public boolean isOpen() {
        return this == ORDERED || this == PARTIALLY_RECEIVED;
    }
}
