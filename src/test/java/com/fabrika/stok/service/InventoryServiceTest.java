package com.fabrika.stok.service;

import com.fabrika.stok.exception.InsufficientStockException;
import com.fabrika.stok.exception.ValidationException;
import com.fabrika.stok.model.MovementType;
import com.fabrika.stok.model.Product;
import com.fabrika.stok.model.ProductType;
import com.fabrika.stok.model.Unit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InventoryServiceTest extends TestSupport {

    @BeforeEach
    void setUp() {
        setUpContext();
        product("VIDA", Unit.ADET, "10", "5");
    }

    @Test
    void fifoConsumesOldestLotFirstAndCostsCorrectly() {
        ctx.inventory.receive("VIDA", "A", d("100"), d("1.00"), "L1", null, "R1");
        clock.setOffset(Duration.ofHours(1));
        ctx.inventory.receive("VIDA", "A", d("100"), d("2.00"), "L2", null, "R2");

        List<InventoryService.Consumption> c = ctx.inventory.issue("VIDA", "A", d("150"), "SEVK");

        assertEquals(2, c.size());
        assertEquals("L1", c.get(0).lot().getLotNo());
        assertEquals(0, c.get(0).quantity().compareTo(d("100")));
        assertEquals(0, c.get(1).quantity().compareTo(d("50")));
        BigDecimal cost = c.stream().map(InventoryService.Consumption::cost).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(0, cost.compareTo(d("200")));       // 100*1 + 50*2
        assertEquals(0, ctx.inventory.getAvailable("VIDA").compareTo(d("50")));
        assertEquals(0, ctx.inventory.averageCost("VIDA").compareTo(d("2")));
    }

    @Test
    void insufficientStockLeavesEverythingUntouched() {
        ctx.inventory.receive("VIDA", "A", d("30"), d("1"), null, null, null);
        int movementsBefore = ctx.store.movements.size();

        InsufficientStockException e = assertThrows(InsufficientStockException.class,
                () -> ctx.inventory.issue("VIDA", "A", d("31"), "X"));

        assertEquals(0, e.getAvailable().compareTo(d("30")));
        assertEquals(movementsBefore, ctx.store.movements.size());
        assertEquals(0, ctx.inventory.getAvailable("VIDA").compareTo(d("30")));
    }

    @Test
    void discreteUnitsRejectFractions() {
        assertThrows(ValidationException.class, () -> ctx.inventory.receive("VIDA", "A", d("1.5"), null, null, null, null));
    }

    @Test
    void fefoUsesEarliestExpiryAndSkipsExpiredLots() {
        ctx.catalog.addProduct(new Product("SUT", "Süt", ProductType.RAW_MATERIAL, Unit.LITRE).perishable(10));
        var today = ctx.inventory.today();
        ctx.inventory.receive("SUT", "A", d("10"), d("5"), "GEC", today.plusDays(9), null);
        ctx.inventory.receive("SUT", "A", d("10"), d("5"), "ERKEN", today.plusDays(3), null);
        ctx.inventory.receive("SUT", "A", d("10"), d("5"), "BOZUK", today.minusDays(1), null);

        assertEquals(0, ctx.inventory.getOnHand("SUT").compareTo(d("30")));
        assertEquals(0, ctx.inventory.getAvailable("SUT").compareTo(d("20")));

        var c = ctx.inventory.issue("SUT", "A", d("12"), null);
        assertEquals("ERKEN", c.get(0).lot().getLotNo());
        assertEquals("GEC", c.get(1).lot().getLotNo());
        assertThrows(InsufficientStockException.class, () -> ctx.inventory.issue("SUT", "A", d("9"), null));
    }

    @Test
    void perishableWithoutExpiryGetsShelfLifeExpiry() {
        ctx.catalog.addProduct(new Product("BOYA", "Boya", ProductType.RAW_MATERIAL, Unit.KG).perishable(30));
        var lot = ctx.inventory.receive("BOYA", "A", d("5"), d("1"), null, null, null);
        assertEquals(ctx.inventory.today().plusDays(30), lot.getExpiryDate());
    }

    @Test
    void transferKeepsLotCostAndWarehouseTotals() {
        ctx.inventory.receive("VIDA", "A", d("50"), d("3"), "L1", null, null);
        ctx.inventory.transfer("VIDA", "A", "B", d("20"), "TR");

        assertEquals(0, ctx.inventory.getAvailable("VIDA", "A").compareTo(d("30")));
        assertEquals(0, ctx.inventory.getAvailable("VIDA", "B").compareTo(d("20")));
        assertEquals(0, ctx.inventory.getAvailable("VIDA").compareTo(d("50")));
        var lotB = ctx.inventory.lots("VIDA", "B").get(0);
        assertEquals("L1", lotB.getLotNo());
        assertEquals(0, lotB.getUnitCost().compareTo(d("3")));
        assertThrows(ValidationException.class, () -> ctx.inventory.transfer("VIDA", "A", "A", d("1"), null));
    }

    @Test
    void repeatedTransfersOfSameBatchMergeIntoOneLot() {
        ctx.inventory.receive("VIDA", "A", d("50"), d("3"), "L1", null, null);
        ctx.inventory.transfer("VIDA", "A", "B", d("5"), null);
        ctx.inventory.transfer("VIDA", "A", "B", d("7"), null);

        assertEquals(1, ctx.inventory.lots("VIDA", "B").size());
        assertEquals(0, ctx.inventory.getAvailable("VIDA", "B").compareTo(d("12")));
    }

    @Test
    void countAdjustmentCreatesPlusAndMinusMovements() {
        ctx.inventory.receive("VIDA", "A", d("40"), d("2"), null, null, null);

        assertEquals(0, ctx.inventory.adjustToCount("VIDA", "A", d("35"), "sayım").compareTo(d("-5")));
        assertEquals(0, ctx.inventory.adjustToCount("VIDA", "A", d("38"), "sayım").compareTo(d("3")));
        assertEquals(0, ctx.inventory.getOnHand("VIDA").compareTo(d("38")));
        assertTrue(ctx.store.movements.stream().anyMatch(m -> m.getType() == MovementType.ADJUSTMENT_MINUS));
        assertTrue(ctx.store.movements.stream().anyMatch(m -> m.getType() == MovementType.ADJUSTMENT_PLUS));
    }

    @Test
    void scrapExpiredFirstRemovesExpiredLots() {
        ctx.catalog.addProduct(new Product("SUT", "Süt", ProductType.RAW_MATERIAL, Unit.LITRE).perishable(10));
        var today = ctx.inventory.today();
        ctx.inventory.receive("SUT", "A", d("4"), d("5"), "BOZUK", today.minusDays(2), null);
        ctx.inventory.receive("SUT", "A", d("10"), d("5"), "IYI", today.plusDays(5), null);

        ctx.inventory.scrap("SUT", "A", d("4"), "SKT doldu", true);

        assertEquals(0, ctx.inventory.getOnHand("SUT").compareTo(d("10")));
        assertEquals(0, ctx.inventory.getAvailable("SUT").compareTo(d("10")));
        assertThrows(InsufficientStockException.class, () -> ctx.inventory.scrap("SUT", "A", d("11"), "x", true));
    }
}
