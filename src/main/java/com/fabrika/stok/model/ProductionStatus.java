package com.fabrika.stok.model;

public enum ProductionStatus {
    PLANNED("Planlandı"),
    COMPLETED("Tamamlandı"),
    CANCELLED("İptal");

    private final String label;

    ProductionStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
