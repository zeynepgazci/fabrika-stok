package com.fabrika.stok.exception;

import com.fabrika.stok.util.Num;

import java.math.BigDecimal;

public class InsufficientStockException extends StockException {
    private final String sku;
    private final BigDecimal requested;
    private final BigDecimal available;

    public InsufficientStockException(String sku, String warehouse, BigDecimal requested, BigDecimal available) {
        super(String.format("Yetersiz stok: %s @ %s (istenen: %s, kullanılabilir: %s)",
                sku, warehouse, Num.fmt(requested), Num.fmt(available)));
        this.sku = sku;
        this.requested = requested;
        this.available = available;
    }

    public String getSku() { return sku; }
    public BigDecimal getRequested() { return requested; }
    public BigDecimal getAvailable() { return available; }
}
