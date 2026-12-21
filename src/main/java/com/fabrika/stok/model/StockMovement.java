package com.fabrika.stok.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Değiştirilemez stok hareket kaydı (denetim izi). */
public class StockMovement {
    private String id;
    private LocalDateTime timestamp;
    private MovementType type;
    private String sku;
    private String warehouseCode;
    private String lotNo;
    private BigDecimal quantity;
    private BigDecimal unitCost;
    private String reference;
    private String note;

    protected StockMovement() {
    }

    public StockMovement(String id, LocalDateTime timestamp, MovementType type, String sku, String warehouseCode,
                         String lotNo, BigDecimal quantity, BigDecimal unitCost, String reference, String note) {
        this.id = id;
        this.timestamp = timestamp;
        this.type = type;
        this.sku = sku;
        this.warehouseCode = warehouseCode;
        this.lotNo = lotNo;
        this.quantity = quantity;
        this.unitCost = unitCost;
        this.reference = reference;
        this.note = note;
    }

    public String getId() { return id; }
    public LocalDateTime getTimestamp() { return timestamp; }
    public MovementType getType() { return type; }
    public String getSku() { return sku; }
    public String getWarehouseCode() { return warehouseCode; }
    public String getLotNo() { return lotNo; }
    public BigDecimal getQuantity() { return quantity; }
    public BigDecimal getUnitCost() { return unitCost; }
    public String getReference() { return reference; }
    public String getNote() { return note; }

    public BigDecimal value() {
        return quantity.multiply(unitCost == null ? BigDecimal.ZERO : unitCost);
    }
}
