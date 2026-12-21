package com.fabrika.stok.model;

import com.fabrika.stok.util.Num;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Belirli bir depoda, belirli bir maliyet ve son kullanma tarihiyle bulunan stok partisi. */
public class StockLot {
    private String id;
    private String sku;
    private String warehouseCode;
    private String lotNo;
    private BigDecimal initialQuantity;
    private BigDecimal remaining;
    private BigDecimal unitCost;
    private LocalDateTime receivedAt;
    private LocalDate expiryDate;

    protected StockLot() {
    }

    public StockLot(String id, String sku, String warehouseCode, String lotNo, BigDecimal quantity,
                    BigDecimal unitCost, LocalDateTime receivedAt, LocalDate expiryDate) {
        this.id = id;
        this.sku = sku;
        this.warehouseCode = warehouseCode;
        this.lotNo = lotNo;
        this.initialQuantity = Num.qty(quantity);
        this.remaining = Num.qty(quantity);
        this.unitCost = unitCost == null ? BigDecimal.ZERO : unitCost.setScale(4, java.math.RoundingMode.HALF_UP);
        this.receivedAt = receivedAt;
        this.expiryDate = expiryDate;
    }

    public String getId() { return id; }
    public String getSku() { return sku; }
    public String getWarehouseCode() { return warehouseCode; }
    public String getLotNo() { return lotNo; }
    public BigDecimal getInitialQuantity() { return initialQuantity; }
    public BigDecimal getRemaining() { return remaining; }
    public BigDecimal getUnitCost() { return unitCost; }
    public LocalDateTime getReceivedAt() { return receivedAt; }
    public LocalDate getExpiryDate() { return expiryDate; }

    public boolean isEmpty() {
        return remaining.signum() <= 0;
    }

    public boolean isExpired(LocalDate today) {
        return expiryDate != null && expiryDate.isBefore(today);
    }

    public BigDecimal value() {
        return remaining.multiply(unitCost);
    }

    /** Aynı partiye (ör. transferle gelen) ek miktar ekler. */
    public void add(BigDecimal qty) {
        remaining = Num.qty(remaining.add(qty));
        initialQuantity = Num.qty(initialQuantity.add(qty));
    }

    /** Aynı parti mi? (ürün, depo, parti no, maliyet ve SKT aynı) */
    public boolean sameBatchAs(StockLot o, String warehouse) {
        return sku.equals(o.sku) && warehouseCode.equals(warehouse) && java.util.Objects.equals(lotNo, o.lotNo)
                && unitCost.compareTo(o.unitCost) == 0 && java.util.Objects.equals(expiryDate, o.expiryDate);
    }

    public void take(BigDecimal qty) {
        if (qty.compareTo(remaining) > 0) {
            throw new IllegalStateException("Partide yeterli miktar yok: " + lotNo);
        }
        remaining = Num.qty(remaining.subtract(qty));
    }
}
