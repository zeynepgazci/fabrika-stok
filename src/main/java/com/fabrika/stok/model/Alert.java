package com.fabrika.stok.model;

import java.time.LocalDateTime;

public class Alert {
    private String id;
    private AlertType type;
    private AlertLevel level;
    private String sku;
    private String lotId;
    private String message;
    private LocalDateTime createdAt;
    private boolean acknowledged;
    private LocalDateTime acknowledgedAt;
    private LocalDateTime resolvedAt;

    protected Alert() {
    }

    public Alert(String id, AlertType type, AlertLevel level, String sku, String lotId, String message,
                 LocalDateTime createdAt) {
        this.id = id;
        this.type = type;
        this.level = level;
        this.sku = sku;
        this.lotId = lotId;
        this.message = message;
        this.createdAt = createdAt;
    }

    public String getId() { return id; }
    public AlertType getType() { return type; }
    public AlertLevel getLevel() { return level; }
    public String getSku() { return sku; }
    public String getLotId() { return lotId; }
    public String getMessage() { return message; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public boolean isAcknowledged() { return acknowledged; }
    public LocalDateTime getAcknowledgedAt() { return acknowledgedAt; }
    public LocalDateTime getResolvedAt() { return resolvedAt; }

    /** Koşul hâlâ devam ediyor mu? */
    public boolean isActive() {
        return resolvedAt == null;
    }

    public void acknowledge(LocalDateTime at) {
        this.acknowledged = true;
        this.acknowledgedAt = at;
    }

    public void resolve(LocalDateTime at) {
        this.resolvedAt = at;
    }

    @Override
    public String toString() {
        return "[" + level.label() + "] " + type.label() + " - " + message;
    }
}
