package com.fabrika.stok.service;

import com.fabrika.stok.persistence.DataStore;
import com.fabrika.stok.persistence.JsonStorage;
import com.fabrika.stok.util.IdGenerator;

import java.time.Clock;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Tüm servisleri birbirine bağlayan uygulama bağlamı (basit bağımlılık enjeksiyonu). */
public class FactoryContext implements AutoCloseable {
    public final DataStore store;
    public final JsonStorage storage;
    public final Clock clock;
    public final IdGenerator ids;
    public final CatalogService catalog;
    public final AlertService alerts;
    public final InventoryService inventory;
    public final ProductionService production;
    public final PurchaseService purchases;
    public final ForecastService forecast;
    public final ReportService reports;
    private ScheduledExecutorService scheduler;

    public FactoryContext(JsonStorage storage, Clock clock) {
        this(storage, storage == null ? new DataStore() : storage.load(), clock);
    }

    public FactoryContext(JsonStorage storage, DataStore store, Clock clock) {
        this.storage = storage;
        this.store = store.normalize();
        this.clock = clock;
        this.ids = new IdGenerator(this.store.counters);
        this.catalog = new CatalogService(this.store);
        this.alerts = new AlertService(this.store, ids, clock);
        this.inventory = new InventoryService(this.store, catalog, alerts, ids, clock);
        this.production = new ProductionService(this.store, catalog, inventory, ids, clock);
        this.purchases = new PurchaseService(this.store, catalog, inventory, ids, clock);
        this.forecast = new ForecastService(catalog, inventory, purchases, production, clock);
        this.reports = new ReportService(catalog, inventory, purchases, clock);
    }

    /** Veriyi diske yazar (depo kilidi altında, tutarlı bir anlık görüntü için). */
    public void save() {
        if (storage != null) {
            inventory.inTransaction(() -> storage.save(store));
        }
    }

    /** Arka planda periyodik SKT taraması başlatır. */
    public void startBackgroundMonitor(long periodSeconds) {
        if (scheduler != null) return;
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "stok-izleyici");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleAtFixedRate(() -> {
            try {
                inventory.runExpiryScan();
            } catch (RuntimeException e) {
                System.err.println("Arka plan taraması hatası: " + e.getMessage());
            }
        }, periodSeconds, periodSeconds, TimeUnit.SECONDS);
    }

    @Override
    public void close() {
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
    }
}
