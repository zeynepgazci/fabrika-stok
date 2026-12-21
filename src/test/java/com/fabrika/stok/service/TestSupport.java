package com.fabrika.stok.service;

import com.fabrika.stok.model.Alert;
import com.fabrika.stok.model.AlertType;
import com.fabrika.stok.model.Product;
import com.fabrika.stok.model.ProductType;
import com.fabrika.stok.model.Supplier;
import com.fabrika.stok.model.Unit;
import com.fabrika.stok.model.Warehouse;
import com.fabrika.stok.persistence.DataStore;
import com.fabrika.stok.util.AdjustableClock;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

abstract class TestSupport {
    protected AdjustableClock clock;
    protected FactoryContext ctx;
    protected final List<Alert> raised = new ArrayList<>();
    protected final List<Alert> resolved = new ArrayList<>();

    void setUpContext() {
        clock = new AdjustableClock(Clock.fixed(Instant.parse("2026-06-01T09:00:00Z"), ZoneId.of("Europe/Istanbul")));
        ctx = new FactoryContext(null, new DataStore(), clock);
        ctx.alerts.addListener(new com.fabrika.stok.alert.AlertListener() {
            @Override
            public void onAlertRaised(Alert alert) {
                raised.add(alert);
            }

            @Override
            public void onAlertResolved(Alert alert) {
                resolved.add(alert);
            }
        });
        ctx.catalog.addWarehouse(new Warehouse("A", "Depo A", null));
        ctx.catalog.addWarehouse(new Warehouse("B", "Depo B", null));
        ctx.catalog.addSupplier(new Supplier("T1", "Tedarikçi 1", null, null));
    }

    static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    Product product(String sku, Unit unit, String min, String safety) {
        return ctx.catalog.addProduct(new Product(sku, sku + " adı", ProductType.RAW_MATERIAL, unit)
                .unitCost(d("10")).minStock(d(min)).safetyStock(d(safety)).supplierId("T1").leadTimeDays(5));
    }


    long activeCount(AlertType type) {
        return ctx.alerts.activeAlerts().stream().filter(a -> a.getType() == type).count();
    }
}
