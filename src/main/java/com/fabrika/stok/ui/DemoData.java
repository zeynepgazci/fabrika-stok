package com.fabrika.stok.ui;

import com.fabrika.stok.model.BillOfMaterials;
import com.fabrika.stok.model.BomLine;
import com.fabrika.stok.model.Product;
import com.fabrika.stok.model.ProductType;
import com.fabrika.stok.model.Supplier;
import com.fabrika.stok.model.Unit;
import com.fabrika.stok.model.Warehouse;
import com.fabrika.stok.service.FactoryContext;
import com.fabrika.stok.util.AdjustableClock;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Random;

/**
 * Örnek bir metal mobilya fabrikası verisi yükler ve son 60 günlük tüketimi simüle eder,
 * böylece tahmin, ABC analizi ve uyarılar ilk açılışta anlamlı sonuç verir.
 */
public final class DemoData {
    private DemoData() {
    }

    private static BigDecimal d(String s) {
        return new BigDecimal(s);
    }

    public static void load(FactoryContext ctx, AdjustableClock clock) {
        var c = ctx.catalog;
        c.addWarehouse(new Warehouse("HAM", "Hammadde Deposu", "A Blok"));
        c.addWarehouse(new Warehouse("URT", "Üretim Hattı Ara Deposu", "B Blok"));
        c.addWarehouse(new Warehouse("MAM", "Mamul Deposu", "C Blok"));

        c.addSupplier(new Supplier("TED01", "Anadolu Çelik A.Ş.", "0212 000 00 01", "satis@anadolucelik.example"));
        c.addSupplier(new Supplier("TED02", "Marmara Bağlantı Elemanları", "0216 000 00 02", "info@marmarabaglanti.example"));
        c.addSupplier(new Supplier("TED03", "Ege Boya Kimya", "0232 000 00 03", "siparis@egeboya.example"));
        c.addSupplier(new Supplier("TED04", "Karadeniz Orman Ürünleri", "0462 000 00 04", "satis@karadenizorman.example"));

        c.addProduct(new Product("HM-SAC-2MM", "DKP Çelik Sac 2mm", ProductType.RAW_MATERIAL, Unit.KG)
                .unitCost(d("38.50")).minStock(d("400")).safetyStock(d("150")).maxStock(d("3000"))
                .leadTimeDays(10).supplierId("TED01"));
        c.addProduct(new Product("HM-PROFIL-40", "Kare Profil 40x40", ProductType.RAW_MATERIAL, Unit.METRE)
                .unitCost(d("62.00")).minStock(d("150")).safetyStock(d("60")).maxStock(d("1200"))
                .leadTimeDays(7).supplierId("TED01"));
        c.addProduct(new Product("HM-VIDA-M6", "Vida M6x20 Galvaniz", ProductType.RAW_MATERIAL, Unit.ADET)
                .unitCost(d("1.20")).minStock(d("1500")).safetyStock(d("500")).maxStock(d("20000"))
                .leadTimeDays(5).supplierId("TED02"));
        c.addProduct(new Product("HM-BOYA-SYH", "Elektrostatik Toz Boya Siyah", ProductType.RAW_MATERIAL, Unit.KG)
                .unitCost(d("145.00")).minStock(d("40")).safetyStock(d("15")).maxStock(d("300"))
                .leadTimeDays(6).supplierId("TED03").perishable(180));
        c.addProduct(new Product("HM-PANEL-MDF", "MDF Masa Tablası 120x60", ProductType.RAW_MATERIAL, Unit.ADET)
                .unitCost(d("410.00")).minStock(d("30")).safetyStock(d("10")).maxStock(d("200"))
                .leadTimeDays(12).supplierId("TED04"));
        c.addProduct(new Product("SM-AYAK", "Kaynaklı Masa Ayağı (boyalı)", ProductType.SEMI_FINISHED, Unit.ADET)
                .unitCost(d("120.00")).minStock(d("40")).safetyStock(d("16")).maxStock(d("400")).leadTimeDays(2));
        c.addProduct(new Product("MM-MASA-120", "Çalışma Masası 120 cm", ProductType.FINISHED_GOOD, Unit.ADET)
                .unitCost(d("950.00")).minStock(d("15")).safetyStock(d("5")).maxStock(d("150")).leadTimeDays(3));
        c.addProduct(new Product("SF-ELDIVEN", "İş Eldiveni", ProductType.CONSUMABLE, Unit.PAKET)
                .unitCost(d("85.00")).minStock(d("20")).safetyStock(d("8")).leadTimeDays(4).supplierId("TED02"));

        // Masa ayağı: 1.2 m profil (%3 fire) + 0.9 kg sac + 0.15 kg boya (%5 fire)
        ctx.production.defineBom(new BillOfMaterials("SM-AYAK", BigDecimal.ONE, List.of(
                new BomLine("HM-PROFIL-40", d("1.2"), d("3")),
                new BomLine("HM-SAC-2MM", d("0.9"), BigDecimal.ZERO),
                new BomLine("HM-BOYA-SYH", d("0.15"), d("5")))));
        // Masa: 4 ayak + 1 tabla + 16 vida
        ctx.production.defineBom(new BillOfMaterials("MM-MASA-120", BigDecimal.ONE, List.of(
                new BomLine("SM-AYAK", d("4"), BigDecimal.ZERO),
                new BomLine("HM-PANEL-MDF", d("1"), BigDecimal.ZERO),
                new BomLine("HM-VIDA-M6", d("16"), d("2")))));

        // ---- 60 gün öncesinden başlayarak geçmiş simülasyonu
        var inv = ctx.inventory;
        Random rnd = new Random(42);
        clock.setOffset(Duration.ofDays(-60));
        LocalDate today = inv.today();
        inv.receive("HM-SAC-2MM", "HAM", d("1500"), d("36.90"), "AC-24-118", null, "İLK-STOK");
        inv.receive("HM-PROFIL-40", "HAM", d("700"), d("60.00"), "AC-P-551", null, "İLK-STOK");
        inv.receive("HM-VIDA-M6", "HAM", d("8000"), d("1.10"), "MB-7781", null, "İLK-STOK");
        inv.receive("HM-BOYA-SYH", "HAM", d("90"), d("140.00"), "EB-0921", today.plusDays(75), "İLK-STOK");
        inv.receive("HM-PANEL-MDF", "HAM", d("70"), d("395.00"), "KO-3310", null, "İLK-STOK");
        inv.receive("SF-ELDIVEN", "HAM", d("40"), d("80.00"), null, null, "İLK-STOK");
        inv.receive("MM-MASA-120", "MAM", d("25"), d("930.00"), "ESKI-STOK", null, "İLK-STOK");

        for (int day = 59; day >= 1; day--) {
            clock.setOffset(Duration.ofDays(-day));
            safely(() -> inv.transfer("HM-PROFIL-40", "HAM", "URT", d(String.valueOf(8 + rnd.nextInt(8))), "GÜNLÜK-İKMAL"));
            safely(() -> inv.transfer("HM-SAC-2MM", "HAM", "URT", d(String.valueOf(6 + rnd.nextInt(6))), "GÜNLÜK-İKMAL"));
            safely(() -> inv.transfer("HM-BOYA-SYH", "HAM", "URT", d("1"), "GÜNLÜK-İKMAL"));
            if (day % 3 == 0) {
                safely(() -> {
                    var o = ctx.production.createOrder("SM-AYAK", d(String.valueOf(12 + rnd.nextInt(8))), "URT");
                    ctx.production.complete(o.getId());
                });
            }
            safely(() -> inv.issue("HM-VIDA-M6", "HAM", d(String.valueOf(60 + rnd.nextInt(80))), "MONTAJ"));
            safely(() -> inv.issue("HM-PANEL-MDF", "HAM", d(String.valueOf(rnd.nextInt(2) + 0)).max(BigDecimal.ONE), "MONTAJ"));
            if (day % 2 == 0) {
                safely(() -> inv.issue("MM-MASA-120", "MAM", d(String.valueOf(1 + rnd.nextInt(2))), "SEVK-" + rnd.nextInt(900)));
            }
            if (day % 7 == 0) {
                safely(() -> inv.issue("SF-ELDIVEN", "HAM", d("4"), "PERSONEL"));
            }
            if (day == 20) {
                // ikinci boya partisi ve sac takviyesi
                inv.receive("HM-BOYA-SYH", "HAM", d("40"), d("148.00"), "EB-1044", inv.today().plusDays(170), "SA-MANUEL");
            }
        }
        clock.reset();
        // Tabla tükenmek üzere, ayak stoğu azaldı -> uyarılar ve öneriler üretilir
        safely(() -> inv.adjustToCount("HM-PANEL-MDF", "HAM", d("8"), "Yıl sonu sayımı"));
        inv.runExpiryScan();
        inv.reevaluateAll();
    }

    private static void safely(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException ignored) {
            // simülasyonda stok yetmezse o günkü işlem atlanır
        }
    }
}
