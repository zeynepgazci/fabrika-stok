package com.fabrika.stok.model;

import com.fabrika.stok.util.Num;

import java.math.BigDecimal;

/** Reçete satırı: bir birim çıktı partisi için gereken bileşen miktarı ve fire oranı. */
public class BomLine {
    private String componentSku;
    private BigDecimal quantity;
    private BigDecimal scrapRatePercent;

    protected BomLine() {
    }

    public BomLine(String componentSku, BigDecimal quantity, BigDecimal scrapRatePercent) {
        this.componentSku = componentSku.trim().toUpperCase();
        this.quantity = Num.qty(quantity);
        this.scrapRatePercent = Num.nz(scrapRatePercent);
    }

    public String getComponentSku() { return componentSku; }
    public BigDecimal getQuantity() { return quantity; }
    public BigDecimal getScrapRatePercent() { return Num.nz(scrapRatePercent); }
}
