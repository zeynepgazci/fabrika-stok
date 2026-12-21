package com.fabrika.stok.model;

public enum AlertType {
    OUT_OF_STOCK("Stok Tükendi"),
    CRITICAL_STOCK("Kritik Stok (emniyet stoğu altı)"),
    LOW_STOCK("Düşük Stok (sipariş noktası altı)"),
    OVERSTOCK("Fazla Stok"),
    EXPIRING_SOON("Son Kullanma Tarihi Yaklaşıyor"),
    EXPIRED("Son Kullanma Tarihi Geçti");

    private final String label;

    AlertType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public boolean isStockLevel() {
        return this == OUT_OF_STOCK || this == CRITICAL_STOCK || this == LOW_STOCK || this == OVERSTOCK;
    }
}
