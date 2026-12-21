package com.fabrika.stok.model;

public enum Unit {
    ADET("adet", true),
    PAKET("paket", true),
    KG("kg", false),
    TON("ton", false),
    LITRE("lt", false),
    METRE("m", false),
    METREKARE("m²", false);

    private final String symbol;
    private final boolean discrete;

    Unit(String symbol, boolean discrete) {
        this.symbol = symbol;
        this.discrete = discrete;
    }

    public String symbol() {
        return symbol;
    }

    /** Bölünemez birim mi (adet/paket gibi)? Sipariş önerileri tam sayıya yuvarlanır. */
    public boolean isDiscrete() {
        return discrete;
    }
}
