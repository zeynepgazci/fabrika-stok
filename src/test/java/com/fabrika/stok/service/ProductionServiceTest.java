package com.fabrika.stok.service;

import com.fabrika.stok.exception.StockException;
import com.fabrika.stok.exception.ValidationException;
import com.fabrika.stok.model.BillOfMaterials;
import com.fabrika.stok.model.BomLine;
import com.fabrika.stok.model.ProductionStatus;
import com.fabrika.stok.model.Product;
import com.fabrika.stok.model.ProductType;
import com.fabrika.stok.model.Unit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProductionServiceTest extends TestSupport {

    @BeforeEach
    void setUp() {
        setUpContext();
        product("PROFIL", Unit.METRE, "0", "0");
        product("VIDA", Unit.ADET, "0", "0");
        product("TABLA", Unit.ADET, "0", "0");
        ctx.catalog.addProduct(new Product("AYAK", "Ayak", ProductType.SEMI_FINISHED, Unit.ADET));
        ctx.catalog.addProduct(new Product("MASA", "Masa", ProductType.FINISHED_GOOD, Unit.ADET));
        ctx.production.defineBom(new BillOfMaterials("AYAK", BigDecimal.ONE,
                List.of(new BomLine("PROFIL", d("1"), d("10")))));               // 1 m + %10 fire
        ctx.production.defineBom(new BillOfMaterials("MASA", BigDecimal.ONE, List.of(
                new BomLine("AYAK", d("4"), BigDecimal.ZERO),
                new BomLine("TABLA", d("1"), BigDecimal.ZERO),
                new BomLine("VIDA", d("8"), BigDecimal.ZERO))));
    }

    @Test
    void completingOrderConsumesComponentsAndRollsUpCost() {
        ctx.inventory.receive("PROFIL", "A", d("100"), d("20"), null, null, null);
        var o = ctx.production.createOrder("AYAK", d("10"), "A");

        ctx.production.complete(o.getId());

        assertEquals(ProductionStatus.COMPLETED, o.getStatus());
        assertEquals(0, ctx.inventory.getAvailable("PROFIL").compareTo(d("89")));   // 10 * 1.1
        assertEquals(0, ctx.inventory.getAvailable("AYAK").compareTo(d("10")));
        assertEquals(0, o.getUnitCost().compareTo(d("22.00")));                     // 1.1 m * 20 TL
        assertThrows(ValidationException.class, () -> ctx.production.complete(o.getId()));
    }

    @Test
    void productionIsAtomicWhenAnyComponentIsMissing() {
        ctx.inventory.receive("AYAK", "A", d("8"), d("30"), null, null, null);
        ctx.inventory.receive("TABLA", "A", d("2"), d("100"), null, null, null);
        ctx.inventory.receive("VIDA", "A", d("10"), d("1"), null, null, null);   // 2 masa için 16 gerekir
        int movements = ctx.store.movements.size();
        var o = ctx.production.createOrder("MASA", d("2"), "A");

        StockException e = assertThrows(StockException.class, () -> ctx.production.complete(o.getId()));

        assertTrue(e.getMessage().contains("VIDA"));
        assertEquals(movements, ctx.store.movements.size());
        assertEquals(0, ctx.inventory.getAvailable("AYAK").compareTo(d("8")));
        assertEquals(ProductionStatus.PLANNED, o.getStatus());
    }

    @Test
    void multiLevelMrpExplodesShortSemiFinishedIntoRawMaterials() {
        ctx.inventory.receive("AYAK", "A", d("4"), d("30"), null, null, null);   // 1 masalık ayak var
        ctx.inventory.receive("TABLA", "A", d("5"), d("100"), null, null, null);

        Map<String, ProductionService.Requirement> r = ctx.production.materialRequirements("MASA", d("3")).stream()
                .collect(Collectors.toMap(ProductionService.Requirement::sku, x -> x));

        assertEquals(0, r.get("AYAK").required().compareTo(d("12")));
        assertEquals(0, r.get("AYAK").shortage().compareTo(d("8")));
        assertTrue(r.get("AYAK").manufactured());
        // eksik 8 ayak -> 8 * 1.1 = 8.8 m profil
        assertEquals(0, r.get("PROFIL").required().compareTo(d("8.8")));
        assertEquals(2, r.get("PROFIL").level());
        assertFalse(r.get("TABLA").isShort());
        assertEquals(0, r.get("VIDA").shortage().compareTo(d("24")));
    }

    @Test
    void cyclicBomIsRejectedAndPreviousBomKept() {
        ValidationException e = assertThrows(ValidationException.class, () -> ctx.production.defineBom(
                new BillOfMaterials("AYAK", BigDecimal.ONE, List.of(new BomLine("MASA", d("1"), BigDecimal.ZERO)))));
        assertTrue(e.getMessage().contains("döngü"));
        assertEquals("PROFIL", ctx.production.bom("AYAK").orElseThrow().getLines().get(0).getComponentSku());
    }

    @Test
    void maxProducibleAndWhereUsed() {
        ctx.inventory.receive("AYAK", "A", d("20"), d("30"), null, null, null);
        ctx.inventory.receive("TABLA", "A", d("3"), d("100"), null, null, null);
        ctx.inventory.receive("VIDA", "A", d("100"), d("1"), null, null, null);

        assertEquals(0, ctx.production.maxProducible("MASA", "A").compareTo(d("3")));
        assertEquals(List.of("MASA"), ctx.production.whereUsed("TABLA"));
    }

    @Test
    void plannedOrdersReserveComponents() {
        ctx.production.createOrder("MASA", d("2"), "A");
        assertEquals(0, ctx.production.plannedComponentDemand().get("VIDA").compareTo(d("16")));
    }
}
