package com.fabrika.stok.model;

import com.fabrika.stok.util.Num;

import java.math.BigDecimal;

public class PurchaseOrderLine {
    private String sku;
    private BigDecimal quantity;
    private BigDecimal receivedQuantity = BigDecimal.ZERO;
    private BigDecimal unitPrice;

    protected PurchaseOrderLine() {
    }

    public PurchaseOrderLine(String sku, BigDecimal quantity, BigDecimal unitPrice) {
        this.sku = sku;
        this.quantity = Num.qty(quantity);
        this.unitPrice = Num.money(unitPrice);
        this.receivedQuantity = Num.qty(BigDecimal.ZERO);
    }

    public String getSku() { return sku; }
    public BigDecimal getQuantity() { return quantity; }
    public BigDecimal getReceivedQuantity() { return Num.nz(receivedQuantity); }
    public BigDecimal getUnitPrice() { return unitPrice; }

    public BigDecimal getOpenQuantity() {
        return Num.max(BigDecimal.ZERO, quantity.subtract(getReceivedQuantity()));
    }

    public boolean isFullyReceived() {
        return getOpenQuantity().signum() == 0;
    }

    public void addReceived(BigDecimal qty) {
        this.receivedQuantity = Num.qty(getReceivedQuantity().add(qty));
    }
}
