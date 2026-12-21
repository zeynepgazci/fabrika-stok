package com.fabrika.stok.service;

import com.fabrika.stok.exception.ValidationException;
import com.fabrika.stok.model.Product;
import com.fabrika.stok.model.PurchaseOrderLine;
import com.fabrika.stok.model.PurchaseStatus;
import com.fabrika.stok.model.Unit;
import com.fabrika.stok.persistence.DataStore;
import com.fabrika.stok.persistence.JsonStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PurchaseAndForecastTest extends TestSupport {

    @BeforeEach
    void setUp() {
        setUpContext();
    }

    @Test
    void partialAndFullReceiptUpdatesStatusAndStock() {
        product("VIDA", Unit.ADET, "0", "0");
        var po = ctx.purchases.createOrder("T1", List.of(new PurchaseOrderLine("VIDA", d("100"), d("2"))));
        assertEquals(0, ctx.purchases.onOrder("VIDA").compareTo(d("100")));

        ctx.purchases.receive(po.getId(), "VIDA", d("40"), "A", "L1", null);
        assertEquals(PurchaseStatus.PARTIALLY_RECEIVED, po.getStatus());
        assertEquals(0, ctx.purchases.onOrder("VIDA").compareTo(d("60")));
        assertThrows(ValidationException.class, () -> ctx.purchases.receive(po.getId(), "VIDA", d("61"), "A", null, null));
        assertThrows(ValidationException.class, () -> ctx.purchases.cancel(po.getId()));

        ctx.purchases.receiveAll(po.getId(), "A");
        assertEquals(PurchaseStatus.RECEIVED, po.getStatus());
        assertEquals(0, ctx.inventory.getAvailable("VIDA").compareTo(d("100")));
        assertEquals(0, ctx.inventory.averageCost("VIDA").compareTo(d("2")));
    }

    @Test
    void forecastUsesConsumptionHistoryAndSuggestsOrder() {
        Product p = product("SAC", Unit.KG, "50", "20");      // tedarik süresi 5 gün, maliyet 10
        clock.setOffset(Duration.ofDays(-30));
        ctx.inventory.receive("SAC", "A", d("1000"), d("10"), null, null, null);
        for (int i = 29; i >= 0; i--) {
            clock.setOffset(Duration.ofDays(-i));
            ctx.inventory.issue("SAC", "A", d("30"), null);   // günde 30 kg, toplam 900
        }
        ctx.forecast.configure(30, d("250"), d("0.25"));

        assertEquals(0, ctx.forecast.averageDailyUsage("SAC").compareTo(d("30")));
        // ROP = 30 * 5 + 20 = 170 (> min 50)
        assertEquals(0, ctx.forecast.reorderPoint(p, d("30")).compareTo(d("170")));
        // EOQ = sqrt(2 * 10950 * 250 / 2.5) = sqrt(2_190_000) ≈ 1479.86
        assertEquals("1479.865", ctx.forecast.eoq(p, d("30")).toPlainString());

        var suggestions = ctx.forecast.purchaseSuggestions();
        assertEquals(1, suggestions.size());
        var s = suggestions.get(0);
        assertTrue(s.suggestedQty().compareTo(d("170")) > 0);

        var created = ctx.purchases.createFromSuggestions(suggestions);
        assertEquals(1, created.size());
        assertTrue(ctx.forecast.purchaseSuggestions().isEmpty(), "yoldaki sipariş öneriyi kapatmalı");
    }

    @Test
    void discreteUnitSuggestionsAreRoundedUpAndCappedByMax(@TempDir Path tmp) {
        ctx.catalog.addProduct(new Product("TABLA", "Tabla", com.fabrika.stok.model.ProductType.RAW_MATERIAL, Unit.ADET)
                .unitCost(d("100")).minStock(d("10")).safetyStock(d("3")).maxStock(d("40")).supplierId("T1"));
        var s = ctx.forecast.purchaseSuggestions().get(0);
        assertEquals(0, s.suggestedQty().stripTrailingZeros().scale() > 0 ? 1 : 0);
        assertTrue(s.suggestedQty().compareTo(d("40")) <= 0);
        assertTrue(s.suggestedQty().compareTo(d("10")) >= 0);
    }

    @Test
    void jsonStorageRoundTripPreservesState(@TempDir Path tmp) {
        product("VIDA", Unit.ADET, "10", "5");
        ctx.inventory.receive("VIDA", "A", d("3"), d("1.5"), "L1", ctx.inventory.today().plusDays(10), null);
        Path file = tmp.resolve("veri.json");
        new JsonStorage(file).save(ctx.store);

        DataStore loaded = new JsonStorage(file).load();
        FactoryContext ctx2 = new FactoryContext(null, loaded, clock);

        assertEquals(0, ctx2.inventory.getAvailable("VIDA").compareTo(d("3")));
        assertEquals(ctx.inventory.today().plusDays(10), ctx2.inventory.lots("VIDA", "A").get(0).getExpiryDate());
        assertEquals(ctx.store.alerts.size(), ctx2.store.alerts.size());
        // sayaçlar korunmalı -> yeni kimlikler çakışmamalı
        var lot = ctx2.inventory.receive("VIDA", "A", d("1"), d("1"), null, null, null);
        assertTrue(ctx.store.lots.stream().noneMatch(l -> l.getId().equals(lot.getId())));
    }
}
