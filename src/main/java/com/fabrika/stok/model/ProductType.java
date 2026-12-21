package com.fabrika.stok.model;

public enum ProductType {
    RAW_MATERIAL("Hammadde"),
    SEMI_FINISHED("Yarı Mamul"),
    FINISHED_GOOD("Mamul"),
    CONSUMABLE("Sarf Malzemesi"),
    SPARE_PART("Yedek Parça");

    private final String label;

    ProductType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
