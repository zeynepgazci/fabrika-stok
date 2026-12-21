package com.fabrika.stok.service;

import com.fabrika.stok.model.AlertLevel;
import com.fabrika.stok.model.AlertType;
import com.fabrika.stok.model.Product;
import com.fabrika.stok.model.ProductType;
import com.fabrika.stok.model.Unit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlertServiceTest extends TestSupport {

    @BeforeEach
    void setUp() {
        setUpContext();
        product("SAC", Unit.KG, "100", "40");
    }

    @Test
    void escalatesFromLowToCriticalToOutOfStockAndResolves() {
        ctx.inventory.receive("SAC", "A", d("200"), d("10"), null, null, null);
        assertTrue(ctx.alerts.activeAlerts().isEmpty());

        ctx.inventory.issue("SAC", "A", d("120"), null);          // 80 -> düşük
        assertEquals(1, activeCount(AlertType.LOW_STOCK));
        assertEquals(AlertLevel.WARNING, ctx.alerts.activeAlerts().get(0).getLevel());

        ctx.inventory.issue("SAC", "A", d("5"), null);            // 75 -> hâlâ düşük, yeni uyarı yok
        assertEquals(1, raised.size());

        ctx.inventory.issue("SAC", "A", d("40"), null);           // 35 -> kritik
        assertEquals(0, activeCount(AlertType.LOW_STOCK));
        assertEquals(1, activeCount(AlertType.CRITICAL_STOCK));

        ctx.inventory.issue("SAC", "A", d("35"), null);           // 0 -> tükendi
        assertEquals(1, activeCount(AlertType.OUT_OF_STOCK));
        assertEquals(AlertLevel.CRITICAL, ctx.alerts.activeAlerts().get(0).getLevel());
        assertEquals(3, raised.size());

        ctx.inventory.receive("SAC", "A", d("500"), d("10"), null, null, null);   // normale döndü
        assertTrue(ctx.alerts.activeAlerts().isEmpty());
        assertEquals(3, resolved.size());
    }

    @Test
    void overstockIsReported() {
        ctx.catalog.addProduct(new Product("BOYA", "Boya", ProductType.RAW_MATERIAL, Unit.KG)
                .minStock(d("10")).maxStock(d("50")));
        ctx.inventory.receive("BOYA", "A", d("60"), d("1"), null, null, null);
        assertEquals(1, activeCount(AlertType.OVERSTOCK));
    }

    @Test
    void newProductWithNoStockRaisesOutOfStockOnReevaluate() {
        ctx.inventory.reevaluateAll();
        assertEquals(1, activeCount(AlertType.OUT_OF_STOCK));
    }

    @Test
    void expiryScanWarnsThenEscalatesAndAcknowledges() {
        ctx.catalog.addProduct(new Product("SUT", "Süt", ProductType.RAW_MATERIAL, Unit.LITRE).perishable(60));
        ctx.alerts.setExpiryWarningDays(7);
        ctx.inventory.receive("SUT", "A", d("10"), d("1"), "P1", ctx.inventory.today().plusDays(5), null);

        ctx.inventory.runExpiryScan();
        assertEquals(1, activeCount(AlertType.EXPIRING_SOON));
        ctx.inventory.runExpiryScan();                           // tekrar uyarı üretmemeli
        assertEquals(1, activeCount(AlertType.EXPIRING_SOON));

        clock.setOffset(Duration.ofDays(6));
        ctx.inventory.runExpiryScan();
        assertEquals(0, activeCount(AlertType.EXPIRING_SOON));
        assertEquals(1, activeCount(AlertType.EXPIRED));
        // tek parti bozulunca kullanılabilir stok sıfır -> tükendi uyarısı
        assertTrue(ctx.alerts.activeAlerts().stream()
                .anyMatch(a -> a.getType() == AlertType.OUT_OF_STOCK && a.getSku().equals("SUT")));

        int acked = ctx.alerts.acknowledgeAll();
        assertTrue(acked >= 2);
        assertTrue(ctx.alerts.unacknowledgedAlerts().isEmpty());
    }
}
