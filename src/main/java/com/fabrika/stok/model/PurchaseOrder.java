package com.fabrika.stok.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class PurchaseOrder {
    private String id;
    private String supplierId;
    private PurchaseStatus status;
    private LocalDateTime createdAt;
    private LocalDate expectedDate;
    private List<PurchaseOrderLine> lines = new ArrayList<>();

    protected PurchaseOrder() {
    }

    public PurchaseOrder(String id, String supplierId, LocalDateTime createdAt, LocalDate expectedDate,
                         List<PurchaseOrderLine> lines) {
        this.id = id;
        this.supplierId = supplierId;
        this.createdAt = createdAt;
        this.expectedDate = expectedDate;
        this.lines = new ArrayList<>(lines);
        this.status = PurchaseStatus.ORDERED;
    }

    public String getId() { return id; }
    public String getSupplierId() { return supplierId; }
    public PurchaseStatus getStatus() { return status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDate getExpectedDate() { return expectedDate; }
    public List<PurchaseOrderLine> getLines() { return lines; }

    public Optional<PurchaseOrderLine> line(String sku) {
        return lines.stream().filter(l -> l.getSku().equals(sku)).findFirst();
    }

    public BigDecimal total() {
        return lines.stream().map(l -> l.getQuantity().multiply(l.getUnitPrice()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public void refreshStatus() {
        if (status == PurchaseStatus.CANCELLED) {
            return;
        }
        boolean all = lines.stream().allMatch(PurchaseOrderLine::isFullyReceived);
        boolean any = lines.stream().anyMatch(l -> l.getReceivedQuantity().signum() > 0);
        status = all ? PurchaseStatus.RECEIVED : any ? PurchaseStatus.PARTIALLY_RECEIVED : PurchaseStatus.ORDERED;
    }

    public void cancel() {
        this.status = PurchaseStatus.CANCELLED;
    }
}
