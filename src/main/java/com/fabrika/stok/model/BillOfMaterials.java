package com.fabrika.stok.model;

import com.fabrika.stok.util.Num;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Ürün ağacı / üretim reçetesi. outputQuantity kadar ürün için lines'taki bileşenler gerekir. */
public class BillOfMaterials {
    private String productSku;
    private BigDecimal outputQuantity;
    private List<BomLine> lines = new ArrayList<>();

    protected BillOfMaterials() {
    }

    public BillOfMaterials(String productSku, BigDecimal outputQuantity, List<BomLine> lines) {
        this.productSku = productSku.trim().toUpperCase();
        this.outputQuantity = Num.qty(outputQuantity);
        this.lines = new ArrayList<>(lines);
    }

    public String getProductSku() { return productSku; }
    public BigDecimal getOutputQuantity() { return outputQuantity; }
    public List<BomLine> getLines() { return Collections.unmodifiableList(lines); }

    /** Verilen üretim miktarı için bir satırın fire dahil gereksinimi. */
    public BigDecimal requirementFor(BomLine line, BigDecimal productionQty) {
        BigDecimal ratio = productionQty.divide(outputQuantity, 10, RoundingMode.HALF_UP);
        BigDecimal scrapFactor = BigDecimal.ONE.add(line.getScrapRatePercent().movePointLeft(2));
        return line.getQuantity().multiply(ratio).multiply(scrapFactor).setScale(Num.QTY_SCALE, RoundingMode.UP);
    }
}
