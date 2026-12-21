package com.fabrika.stok.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public class ProductionOrder {
    private String id;
    private String productSku;
    private BigDecimal quantity;
    private String warehouseCode;
    private ProductionStatus status;
    private LocalDateTime createdAt;
    private LocalDateTime completedAt;
    private BigDecimal unitCost;

    protected ProductionOrder() {
    }

    public ProductionOrder(String id, String productSku, BigDecimal quantity, String warehouseCode, LocalDateTime createdAt) {
        this.id = id;
        this.productSku = productSku;
        this.quantity = quantity;
        this.warehouseCode = warehouseCode;
        this.createdAt = createdAt;
        this.status = ProductionStatus.PLANNED;
    }

    public String getId() { return id; }
    public String getProductSku() { return productSku; }
    public BigDecimal getQuantity() { return quantity; }
    public String getWarehouseCode() { return warehouseCode; }
    public ProductionStatus getStatus() { return status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getCompletedAt() { return completedAt; }
    public BigDecimal getUnitCost() { return unitCost; }

    public void complete(LocalDateTime at, BigDecimal unitCost) {
        this.status = ProductionStatus.COMPLETED;
        this.completedAt = at;
        this.unitCost = unitCost;
    }

    public void cancel() {
        this.status = ProductionStatus.CANCELLED;
    }
}
