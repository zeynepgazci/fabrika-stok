package com.fabrika.stok.ui;

import com.fabrika.stok.exception.StockException;
import com.fabrika.stok.model.Alert;
import com.fabrika.stok.model.BillOfMaterials;
import com.fabrika.stok.model.BomLine;
import com.fabrika.stok.model.ProductionOrder;
import com.fabrika.stok.model.Product;
import com.fabrika.stok.model.ProductType;
import com.fabrika.stok.model.PurchaseOrder;
import com.fabrika.stok.model.PurchaseOrderLine;
import com.fabrika.stok.model.StockLot;
import com.fabrika.stok.model.StockMovement;
import com.fabrika.stok.model.Supplier;
import com.fabrika.stok.model.Unit;
import com.fabrika.stok.model.Warehouse;
import com.fabrika.stok.service.FactoryContext;
import com.fabrika.stok.service.ForecastService.ReorderSuggestion;
import com.fabrika.stok.service.InventoryService;
import com.fabrika.stok.service.ProductionService.CostEstimate;
import com.fabrika.stok.service.ProductionService.Requirement;
import com.fabrika.stok.service.ReportService;
import com.fabrika.stok.util.Num;
import com.fabrika.stok.util.TablePrinter;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Menü tabanlı Türkçe konsol arayüzü. */
public class ConsoleApp {
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private final FactoryContext ctx;
    private final ConsoleIO io;

    public ConsoleApp(FactoryContext ctx, ConsoleIO io) {
        this.ctx = ctx;
        this.io = io;
    }

    @FunctionalInterface
    private interface Action {
        void run();
    }

    private record MenuItem(String key, String label, Action action) {
    }

    // ================================================================ ana döngü

    public void run() {
        banner();
        try {
            while (true) {
                showAlertBadge();
                boolean exit = menu("ANA MENÜ", List.of(
                        new MenuItem("1", "Ürün Kartları", this::productMenu),
                        new MenuItem("2", "Stok İşlemleri (giriş / çıkış / transfer / sayım)", this::stockMenu),
                        new MenuItem("3", "Üretim (reçete, MRP, üretim emirleri)", this::productionMenu),
                        new MenuItem("4", "Satın Alma ve Tedarikçiler", this::purchaseMenu),
                        new MenuItem("5", "Uyarılar ve İkazlar", this::alertMenu),
                        new MenuItem("6", "Raporlar ve Analizler", this::reportMenu),
                        new MenuItem("7", "Depolar", this::warehouseMenu),
                        new MenuItem("8", "Ayarlar", this::settingsMenu)), true);
                if (exit) break;
            }
        } catch (ConsoleIO.EndOfInputException e) {
            io.println("");
        }
        ctx.save();
        io.println("Veriler kaydedildi. Güle güle!");
    }

    /** Alt menüyü çalıştırır. Ana menüde "0" çıkış, alt menülerde geri anlamına gelir. true = çıkış istendi. */
    private boolean menu(String title, List<MenuItem> items, boolean root) {
        while (true) {
            io.println("");
            io.println("══════ " + title + " ══════");
            for (MenuItem m : items) {
                io.println("  " + m.key() + ") " + m.label());
            }
            io.println("  0) " + (root ? "Kaydet ve Çık" : "Geri"));
            String choice = io.line("Seçiminiz");
            if (choice.equals("0")) {
                return true;
            }
            MenuItem selected = items.stream().filter(m -> m.key().equals(choice)).findFirst().orElse(null);
            if (selected == null) {
                io.println("  ! Geçersiz seçim.");
                continue;
            }
            try {
                selected.action().run();
                ctx.save();
            } catch (ConsoleIO.EndOfInputException e) {
                throw e;
            } catch (StockException | IllegalArgumentException | IllegalStateException e) {
                io.println("  ✖ HATA: " + e.getMessage());
            }
            if (root) {
                return false;
            }
        }
    }

    private void banner() {
        io.println("""
                ╔══════════════════════════════════════════════════════╗
                ║        FABRİKA STOK YÖNETİM VE İKAZ SİSTEMİ          ║
                ║   Çoklu depo • Parti/SKT • Üretim (MRP) • Satın alma ║
                ╚══════════════════════════════════════════════════════╝""");
        io.println("Veri dosyası: " + (ctx.storage == null ? "(bellek)" : ctx.storage.getFile().toAbsolutePath()));
    }

    private void showAlertBadge() {
        List<Alert> open = ctx.alerts.unacknowledgedAlerts();
        if (open.isEmpty()) return;
        long critical = open.stream().filter(a -> a.getLevel() == com.fabrika.stok.model.AlertLevel.CRITICAL).count();
        io.println("");
        io.println(String.format("  ⚠  %d okunmamış uyarı var (%d kritik). Ayrıntılar için: 5) Uyarılar", open.size(), critical));
    }

    // ================================================================ ürün kartları

    private void productMenu() {
        menu("ÜRÜN KARTLARI", List.of(
                new MenuItem("1", "Ürün listesi", this::listProducts),
                new MenuItem("2", "Yeni ürün ekle", this::addProduct),
                new MenuItem("3", "Ürün ara", this::searchProducts),
                new MenuItem("4", "Ürün detayı (partiler, hareketler, analiz)", this::productDetail),
                new MenuItem("5", "Stok eşiklerini / maliyeti güncelle", this::updateThresholds),
                new MenuItem("6", "Ürünü pasifleştir / aktifleştir", this::toggleActive)), false);
    }

    private void listProducts() {
        printProducts(ctx.catalog.products());
    }

    private void printProducts(List<Product> products) {
        TablePrinter t = new TablePrinter("Kod", "Ad", "Tür", "Birim", "Stok", "Sip.Nok.", "Emniyet", "Durum");
        for (Product p : products) {
            BigDecimal avail = ctx.inventory.getAvailable(p.getSku());
            t.row(p.getSku(), p.getName(), p.getType().label(), p.getUnit().symbol(), Num.fmt(avail),
                    Num.fmt(p.getMinStock()), Num.fmt(p.getSafetyStock()), ReportService.statusOf(p, avail).label());
        }
        io.out().print(t.render());
    }

    private void addProduct() {
        String sku = io.required("Stok kodu (ör. HM-CELIK-01)");
        String name = io.required("Ürün adı");
        ProductType type = io.choose("Ürün türü", ProductType.values(), ProductType::label);
        Unit unit = io.choose("Birim", Unit.values(), Unit::symbol);
        Product p = new Product(sku, name, type, unit);
        String cat = io.optional("Kategori");
        if (cat != null) p.category(cat);
        p.unitCost(io.decimalOr("Birim maliyet (TL)", BigDecimal.ZERO));
        p.minStock(io.decimalOr("Sipariş noktası / ikaz eşiği", BigDecimal.ZERO));
        p.safetyStock(io.decimalOr("Emniyet stoğu (kritik eşik)", BigDecimal.ZERO));
        p.maxStock(io.decimalOr("Azami stok (0 = sınırsız)", BigDecimal.ZERO));
        p.leadTimeDays(io.integer("Tedarik süresi (gün)", 7));
        if (!ctx.catalog.suppliers().isEmpty()) {
            printSuppliers();
            String sup = io.optional("Tedarikçi kodu");
            if (sup != null) p.supplierId(sup.toUpperCase());
        }
        int shelf = io.integer("Raf ömrü (gün, bozulmuyorsa 0)", 0);
        p.perishable(shelf);
        ctx.catalog.addProduct(p);
        ctx.inventory.reevaluateAll();
        io.println("  ✔ Ürün eklendi: " + p);
    }

    private void searchProducts() {
        printProducts(ctx.catalog.search(io.required("Aranacak metin (kod/ad/kategori)")));
    }

    private void productDetail() {
        Product p = ctx.catalog.product(io.required("Stok kodu"));
        io.println("");
        io.println("── " + p.getSku() + " | " + p.getName() + " (" + p.getType().label() + ", " + p.getUnit().symbol() + ")");
        io.println(String.format("   Kategori: %s | Birim maliyet: %s | Ort. stok maliyeti: %s",
                p.getCategory(), Num.fmtMoney(p.getUnitCost()), Num.fmtMoney(ctx.inventory.averageCost(p.getSku()))));
        io.println(String.format("   Sipariş noktası: %s | Emniyet: %s | Azami: %s | Tedarik süresi: %d gün | Tedarikçi: %s",
                Num.fmt(p.getMinStock()), Num.fmt(p.getSafetyStock()), Num.fmt(p.getMaxStock()), p.getLeadTimeDays(),
                p.getSupplierId() == null ? "-" : p.getSupplierId()));
        if (p.isPerishable()) io.println("   Bozulabilir ürün, raf ömrü " + p.getShelfLifeDays() + " gün (FEFO uygulanır)");
        io.println(String.format("   Fiziksel stok: %s | Kullanılabilir: %s | Yoldaki: %s | Stok değeri: %s",
                Num.fmt(ctx.inventory.getOnHand(p.getSku())), Num.fmt(ctx.inventory.getAvailable(p.getSku())),
                Num.fmt(ctx.purchases.onOrder(p.getSku())), Num.fmtMoney(ctx.inventory.stockValue(p.getSku()))));

        ReorderSuggestion a = ctx.forecast.analyze(p, ctx.production.plannedComponentDemand());
        io.println(String.format("   Günlük ort. tüketim: %s | Dinamik sipariş noktası: %s | Kaç günlük stok: %s | EOQ: %s",
                Num.fmt(a.avgDailyUsage().setScale(2, java.math.RoundingMode.HALF_UP)), Num.fmt(a.reorderPoint()),
                a.daysOfCover() == null ? "∞" : Num.fmt(a.daysOfCover()), Num.fmt(a.eoq())));
        List<String> used = ctx.production.whereUsed(p.getSku());
        if (!used.isEmpty()) io.println("   Kullanıldığı reçeteler: " + String.join(", ", used));

        io.println("\n   Partiler (çıkış sırasına göre):");
        printLots(ctx.inventory.lots(p.getSku(), null));
        io.println("   Son hareketler:");
        printMovements(ctx.inventory.movements(p.getSku(), 10));
    }

    private void updateThresholds() {
        Product p = ctx.catalog.product(io.required("Stok kodu"));
        p.unitCost(io.decimalOr("Birim maliyet", p.getUnitCost()));
        p.minStock(io.decimalOr("Sipariş noktası", p.getMinStock()));
        p.safetyStock(io.decimalOr("Emniyet stoğu", p.getSafetyStock()));
        p.maxStock(io.decimalOr("Azami stok", p.getMaxStock()));
        p.leadTimeDays(io.integer("Tedarik süresi (gün)", p.getLeadTimeDays()));
        ctx.catalog.updateProduct(p);
        ctx.inventory.reevaluateAll();
        io.println("  ✔ Güncellendi.");
    }

    private void toggleActive() {
        Product p = ctx.catalog.product(io.required("Stok kodu"));
        p.active(!p.isActive());
        ctx.inventory.reevaluateAll();
        io.println("  ✔ " + p.getSku() + (p.isActive() ? " aktifleştirildi." : " pasifleştirildi."));
    }

    // ================================================================ stok işlemleri

    private void stockMenu() {
        menu("STOK İŞLEMLERİ", List.of(
                new MenuItem("1", "Stok girişi (mal kabul)", this::receive),
                new MenuItem("2", "Stok çıkışı (sevkiyat / kullanım)", this::issue),
                new MenuItem("3", "Depolar arası transfer", this::transfer),
                new MenuItem("4", "Sayım düzeltmesi", this::count),
                new MenuItem("5", "Fire / hurda kaydı", this::scrap),
                new MenuItem("6", "Depo bazında stok görüntüle", this::stockByWarehouse)), false);
    }

    private void receive() {
        Product p = ctx.catalog.product(io.required("Stok kodu"));
        String wh = askWarehouse("Depo");
        BigDecimal qty = io.positive("Miktar (" + p.getUnit().symbol() + ")");
        BigDecimal cost = io.decimalOr("Birim maliyet", p.getUnitCost());
        String lot = io.optional("Parti / lot no");
        var exp = p.isPerishable() ? io.date("Son kullanma tarihi") : null;
        String ref = io.optional("Referans (irsaliye no vb.)");
        StockLot l = ctx.inventory.receive(p.getSku(), wh, qty, cost, lot, exp, ref == null ? "GİRİŞ" : ref);
        io.println(String.format("  ✔ %s %s %s girişi yapıldı (parti %s). Yeni stok: %s", Num.fmt(qty),
                p.getUnit().symbol(), p.getSku(), l.getLotNo(), Num.fmt(ctx.inventory.getAvailable(p.getSku()))));
    }

    private void issue() {
        Product p = ctx.catalog.product(io.required("Stok kodu"));
        String wh = askWarehouse("Depo");
        io.println("  Bu depoda kullanılabilir: " + Num.fmt(ctx.inventory.getAvailable(p.getSku(), wh)) + " " + p.getUnit().symbol());
        BigDecimal qty = io.positive("Çıkış miktarı");
        String ref = io.optional("Referans (sipariş / iş emri)");
        List<InventoryService.Consumption> cs = ctx.inventory.issue(p.getSku(), wh, qty, ref == null ? "ÇIKIŞ" : ref);
        BigDecimal cost = cs.stream().map(InventoryService.Consumption::cost).reduce(BigDecimal.ZERO, BigDecimal::add);
        io.println(String.format("  ✔ Çıkış yapıldı: %d partiden düşüldü, maliyet %s. Kalan toplam stok: %s",
                cs.size(), Num.fmtMoney(cost), Num.fmt(ctx.inventory.getAvailable(p.getSku()))));
    }

    private void transfer() {
        Product p = ctx.catalog.product(io.required("Stok kodu"));
        String from = askWarehouse("Kaynak depo");
        String to = askWarehouse("Hedef depo");
        BigDecimal qty = io.positive("Miktar");
        ctx.inventory.transfer(p.getSku(), from, to, qty, "TRANSFER");
        io.println("  ✔ Transfer tamamlandı.");
    }

    private void count() {
        Product p = ctx.catalog.product(io.required("Stok kodu"));
        String wh = askWarehouse("Depo");
        io.println("  Sistemdeki miktar: " + Num.fmt(ctx.inventory.getOnHand(p.getSku(), wh)));
        BigDecimal counted = io.decimal("Sayılan miktar");
        String note = io.optional("Açıklama");
        BigDecimal diff = ctx.inventory.adjustToCount(p.getSku(), wh, counted, note);
        io.println("  ✔ Sayım işlendi. Fark: " + (diff.signum() > 0 ? "+" : "") + Num.fmt(diff));
    }

    private void scrap() {
        Product p = ctx.catalog.product(io.required("Stok kodu"));
        String wh = askWarehouse("Depo");
        BigDecimal qty = io.positive("Fire miktarı");
        String reason = io.required("Fire nedeni");
        boolean expiredFirst = p.isPerishable() && io.confirm("Önce SKT'si geçmiş partilerden düşülsün mü?");
        ctx.inventory.scrap(p.getSku(), wh, qty, reason, expiredFirst);
        io.println("  ✔ Fire kaydedildi.");
    }

    private void stockByWarehouse() {
        String wh = askWarehouse("Depo");
        TablePrinter t = new TablePrinter("Kod", "Ad", "Fiziksel", "Kullanılabilir", "Birim");
        for (Product p : ctx.catalog.products()) {
            BigDecimal oh = ctx.inventory.getOnHand(p.getSku(), wh);
            if (oh.signum() > 0) {
                t.row(p.getSku(), p.getName(), Num.fmt(oh), Num.fmt(ctx.inventory.getAvailable(p.getSku(), wh)), p.getUnit().symbol());
            }
        }
        io.out().print(t.render());
    }

    // ================================================================ üretim

    private void productionMenu() {
        menu("ÜRETİM", List.of(
                new MenuItem("1", "Reçeteleri listele", this::listBoms),
                new MenuItem("2", "Reçete tanımla / güncelle", this::defineBom),
                new MenuItem("3", "Malzeme ihtiyaç analizi (çok seviyeli MRP)", this::mrp),
                new MenuItem("4", "Maliyet tahmini", this::costEstimate),
                new MenuItem("5", "Üretim emri oluştur", this::createProductionOrder),
                new MenuItem("6", "Üretim emrini tamamla", this::completeProductionOrder),
                new MenuItem("7", "Üretim emrini iptal et", this::cancelProductionOrder),
                new MenuItem("8", "Üretim emirlerini listele", this::listProductionOrders),
                new MenuItem("9", "Üretilmesi gereken ürünler (öneri)", this::productionSuggestions)), false);
    }

    private void listBoms() {
        for (BillOfMaterials b : ctx.production.boms()) {
            Product p = ctx.catalog.product(b.getProductSku());
            io.println(String.format("%n► %s - %s (çıktı: %s %s)", p.getSku(), p.getName(), Num.fmt(b.getOutputQuantity()),
                    p.getUnit().symbol()));
            TablePrinter t = new TablePrinter("Bileşen", "Ad", "Miktar", "Birim", "Fire %");
            for (BomLine l : b.getLines()) {
                Product c = ctx.catalog.product(l.getComponentSku());
                t.row(c.getSku(), c.getName(), Num.fmt(l.getQuantity()), c.getUnit().symbol(), Num.fmt(l.getScrapRatePercent()));
            }
            io.out().print(t.render());
        }
        if (ctx.production.boms().isEmpty()) io.println("  (tanımlı reçete yok)");
    }

    private void defineBom() {
        Product p = ctx.catalog.product(io.required("Üretilecek ürünün stok kodu"));
        BigDecimal out = io.decimalOr("Reçetenin çıktı miktarı", BigDecimal.ONE);
        List<BomLine> lines = new ArrayList<>();
        io.println("  Bileşenleri girin (bitirmek için stok kodunu boş bırakın):");
        while (true) {
            String sku = io.line("  Bileşen stok kodu");
            if (sku.isEmpty()) break;
            Product c = ctx.catalog.product(sku);
            BigDecimal q = io.positive("  Miktar (" + c.getUnit().symbol() + ")");
            BigDecimal scrap = io.decimalOr("  Fire oranı %", BigDecimal.ZERO);
            lines.add(new BomLine(c.getSku(), q, scrap));
        }
        ctx.production.defineBom(new BillOfMaterials(p.getSku(), out, lines));
        io.println("  ✔ Reçete kaydedildi.");
    }

    private void mrp() {
        String sku = io.required("Ürün stok kodu");
        BigDecimal qty = io.positive("Üretilecek miktar");
        List<Requirement> reqs = ctx.production.materialRequirements(sku, qty);
        TablePrinter t = new TablePrinter("Seviye", "Bileşen", "Ad", "Brüt İhtiyaç", "Mevcut", "Eksik", "Kaynak");
        for (Requirement r : reqs) {
            Product c = ctx.catalog.product(r.sku());
            t.row(r.level(), r.sku(), c.getName(), Num.fmt(r.required()), Num.fmt(r.available()),
                    r.isShort() ? "✖ " + Num.fmt(r.shortage()) : "✔", r.manufactured() ? "Üretim" : "Satın alma");
        }
        io.out().print(t.render());
        long missing = reqs.stream().filter(r -> r.isShort() && !r.manufactured()).count();
        io.println(missing == 0 ? "  ✔ Satın alınacak eksik malzeme yok."
                : "  ⚠ " + missing + " satın alma kaleminde eksik var. 4) Satın Alma menüsünden sipariş oluşturabilirsiniz.");
    }

    private void costEstimate() {
        String sku = io.required("Ürün stok kodu");
        BigDecimal qty = io.positive("Miktar");
        CostEstimate e = ctx.production.estimateCost(sku, qty);
        TablePrinter t = new TablePrinter("Bileşen", "Maliyet");
        for (Map.Entry<String, BigDecimal> en : e.breakdown().entrySet()) {
            t.row(en.getKey(), Num.fmtMoney(en.getValue()));
        }
        io.out().print(t.render());
        io.println("  Toplam: " + Num.fmtMoney(e.totalCost()) + " | Birim: " + Num.fmtMoney(e.unitCost()));
    }

    private void createProductionOrder() {
        String sku = io.required("Ürün stok kodu");
        String wh = askWarehouse("Üretim deposu (bileşenler buradan düşülür, mamul buraya girer)");
        io.println("  Bu depodaki bileşenlerle en fazla üretilebilecek: " + Num.fmt(ctx.production.maxProducible(sku, wh)));
        BigDecimal qty = io.positive("Miktar");
        List<Requirement> check = ctx.production.checkDirectAvailability(sku, qty, wh);
        TablePrinter t = new TablePrinter("Bileşen", "Gerekli", "Depoda", "Durum");
        check.forEach(r -> t.row(r.sku(), Num.fmt(r.required()), Num.fmt(r.available()),
                r.isShort() ? "EKSİK " + Num.fmt(r.shortage()) : "Yeterli"));
        io.out().print(t.render());
        ProductionOrder o = ctx.production.createOrder(sku, qty, wh);
        io.println("  ✔ Üretim emri oluşturuldu: " + o.getId());
        if (check.stream().noneMatch(Requirement::isShort) && io.confirm("Şimdi tamamlansın mı?")) {
            completeOrder(o.getId());
        }
    }

    private void completeProductionOrder() {
        listProductionOrders();
        completeOrder(io.required("Üretim emri no").toUpperCase());
    }

    private void completeOrder(String id) {
        ProductionOrder o = ctx.production.complete(id);
        io.println(String.format("  ✔ %s tamamlandı: %s x %s stoğa alındı, gerçekleşen birim maliyet %s",
                o.getId(), Num.fmt(o.getQuantity()), o.getProductSku(), Num.fmtMoney(o.getUnitCost())));
    }

    private void cancelProductionOrder() {
        ctx.production.cancel(io.required("Üretim emri no").toUpperCase());
        io.println("  ✔ İptal edildi.");
    }

    private void listProductionOrders() {
        TablePrinter t = new TablePrinter("No", "Ürün", "Miktar", "Depo", "Durum", "Oluşturma", "Birim Maliyet");
        for (ProductionOrder o : ctx.production.orders()) {
            t.row(o.getId(), o.getProductSku(), Num.fmt(o.getQuantity()), o.getWarehouseCode(), o.getStatus().label(),
                    o.getCreatedAt().format(TS), o.getUnitCost() == null ? "-" : Num.fmtMoney(o.getUnitCost()));
        }
        io.out().print(t.render());
    }

    private void productionSuggestions() {
        printSuggestions(ctx.forecast.productionSuggestions());
    }

    // ================================================================ satın alma

    private void purchaseMenu() {
        menu("SATIN ALMA", List.of(
                new MenuItem("1", "Sipariş önerileri (otomatik ihtiyaç hesabı)", this::purchaseSuggestions),
                new MenuItem("2", "Önerilerden otomatik sipariş oluştur", this::autoOrder),
                new MenuItem("3", "Manuel sipariş oluştur", this::manualOrder),
                new MenuItem("4", "Sipariş teslim al", this::receiveOrder),
                new MenuItem("5", "Siparişleri listele", this::listOrders),
                new MenuItem("6", "Sipariş iptal et", this::cancelOrder),
                new MenuItem("7", "Geciken siparişler", this::overdueOrders),
                new MenuItem("8", "Tedarikçi ekle", this::addSupplier),
                new MenuItem("9", "Tedarikçileri listele", this::printSuppliers)), false);
    }

    private void purchaseSuggestions() {
        printSuggestions(ctx.forecast.purchaseSuggestions());
    }

    private void printSuggestions(List<ReorderSuggestion> list) {
        TablePrinter t = new TablePrinter("Kod", "Ad", "Mevcut", "Yolda", "Rezerve", "Gün.Tük.", "Sip.Nok.", "Kaç Gün", "Önerilen", "Neden");
        for (ReorderSuggestion s : list) {
            t.row(s.product().getSku(), s.product().getName(), Num.fmt(s.available()), Num.fmt(s.onOrder()),
                    Num.fmt(s.reserved()), Num.fmt(s.avgDailyUsage().setScale(2, java.math.RoundingMode.HALF_UP)),
                    Num.fmt(s.reorderPoint()), s.daysOfCover() == null ? "∞" : Num.fmt(s.daysOfCover()),
                    Num.fmt(s.suggestedQty()) + " " + s.product().getUnit().symbol(), s.reason());
        }
        io.out().print(t.render());
    }

    private void autoOrder() {
        List<ReorderSuggestion> list = ctx.forecast.purchaseSuggestions();
        printSuggestions(list);
        if (list.isEmpty() || !io.confirm("Bu öneriler için tedarikçi bazında sipariş oluşturulsun mu?")) return;
        List<PurchaseOrder> created = ctx.purchases.createFromSuggestions(list);
        created.forEach(po -> io.println(String.format("  ✔ %s → %s, %d kalem, toplam %s, beklenen teslim %s", po.getId(),
                po.getSupplierId(), po.getLines().size(), Num.fmtMoney(po.total()), ConsoleIO.date(po.getExpectedDate()))));
        long skipped = list.stream().filter(s -> s.product().getSupplierId() == null).count();
        if (skipped > 0) io.println("  ! Tedarikçisi tanımsız " + skipped + " ürün atlandı.");
    }

    private void manualOrder() {
        printSuppliers();
        String sup = io.required("Tedarikçi kodu");
        List<PurchaseOrderLine> lines = new ArrayList<>();
        io.println("  Kalemleri girin (bitirmek için stok kodunu boş bırakın):");
        while (true) {
            String sku = io.line("  Stok kodu");
            if (sku.isEmpty()) break;
            Product p = ctx.catalog.product(sku);
            BigDecimal q = io.positive("  Miktar (" + p.getUnit().symbol() + ")");
            BigDecimal price = io.decimalOr("  Birim fiyat", p.getUnitCost());
            lines.add(new PurchaseOrderLine(p.getSku(), q, price));
        }
        PurchaseOrder po = ctx.purchases.createOrder(sup, lines);
        io.println("  ✔ Sipariş oluşturuldu: " + po.getId() + " (toplam " + Num.fmtMoney(po.total()) + ")");
    }

    private void receiveOrder() {
        listOrders();
        PurchaseOrder po = ctx.purchases.order(io.required("Sipariş no"));
        String wh = askWarehouse("Teslim alınacak depo");
        if (io.confirm("Tüm açık kalemler eksiksiz teslim alınsın mı?")) {
            ctx.purchases.receiveAll(po.getId(), wh);
        } else {
            for (PurchaseOrderLine l : po.getLines()) {
                if (l.getOpenQuantity().signum() == 0) continue;
                BigDecimal q = io.decimalOr("  " + l.getSku() + " teslim miktarı (açık " + Num.fmt(l.getOpenQuantity()) + ")",
                        l.getOpenQuantity());
                if (q.signum() == 0) continue;
                Product p = ctx.catalog.product(l.getSku());
                String lot = io.optional("  Parti no");
                var exp = p.isPerishable() ? io.date("  Son kullanma tarihi") : null;
                ctx.purchases.receive(po.getId(), l.getSku(), q, wh, lot, exp);
            }
        }
        io.println("  ✔ Teslim alındı. Sipariş durumu: " + po.getStatus().label());
    }

    private void listOrders() {
        TablePrinter t = new TablePrinter("No", "Tedarikçi", "Durum", "Tarih", "Beklenen", "Kalemler", "Toplam");
        for (PurchaseOrder po : ctx.purchases.orders()) {
            StringBuilder sb = new StringBuilder();
            for (PurchaseOrderLine l : po.getLines()) {
                if (!sb.isEmpty()) sb.append(", ");
                sb.append(l.getSku()).append(' ').append(Num.fmt(l.getReceivedQuantity())).append('/').append(Num.fmt(l.getQuantity()));
            }
            t.row(po.getId(), po.getSupplierId(), po.getStatus().label(), po.getCreatedAt().format(TS),
                    ConsoleIO.date(po.getExpectedDate()), sb, Num.fmtMoney(po.total()));
        }
        io.out().print(t.render());
    }

    private void cancelOrder() {
        ctx.purchases.cancel(io.required("Sipariş no"));
        io.println("  ✔ Sipariş iptal edildi.");
    }

    private void overdueOrders() {
        List<PurchaseOrder> list = ctx.purchases.overdueOrders();
        if (list.isEmpty()) {
            io.println("  ✔ Geciken sipariş yok.");
            return;
        }
        list.forEach(po -> io.println(String.format("  ⚠ %s (%s) beklenen: %s", po.getId(), po.getSupplierId(),
                ConsoleIO.date(po.getExpectedDate()))));
    }

    private void addSupplier() {
        Supplier s = new Supplier(io.required("Tedarikçi kodu"), io.required("Firma adı"), io.optional("Telefon"),
                io.optional("E-posta"));
        ctx.catalog.addSupplier(s);
        io.println("  ✔ Tedarikçi eklendi: " + s);
    }

    private void printSuppliers() {
        TablePrinter t = new TablePrinter("Kod", "Firma", "Telefon", "E-posta");
        ctx.catalog.suppliers().forEach(s -> t.row(s.getId(), s.getName(), s.getPhone(), s.getEmail()));
        io.out().print(t.render());
    }

    // ================================================================ uyarılar

    private void alertMenu() {
        menu("UYARILAR VE İKAZLAR", List.of(
                new MenuItem("1", "Aktif uyarılar", this::activeAlerts),
                new MenuItem("2", "Uyarıyı okundu işaretle", this::ackAlert),
                new MenuItem("3", "Tüm uyarıları okundu işaretle", () ->
                        io.println("  ✔ " + ctx.alerts.acknowledgeAll() + " uyarı okundu işaretlendi.")),
                new MenuItem("4", "Son kullanma tarihi taraması yap", () ->
                        io.println("  ✔ Tarama tamamlandı, " + ctx.inventory.runExpiryScan() + " yeni SKT uyarısı.")),
                new MenuItem("5", "Uyarı geçmişi", this::alertHistory)), false);
    }

    private void activeAlerts() {
        TablePrinter t = new TablePrinter("No", "Seviye", "Tür", "Ürün", "Mesaj", "Zaman", "Okundu");
        for (Alert a : ctx.alerts.activeAlerts()) {
            t.row(a.getId(), a.getLevel().label(), a.getType().label(), a.getSku(), a.getMessage(),
                    a.getCreatedAt().format(TS), a.isAcknowledged() ? "✔" : "");
        }
        io.out().print(t.render());
    }

    private void ackAlert() {
        ctx.alerts.acknowledge(io.required("Uyarı no").toUpperCase());
        io.println("  ✔ Okundu işaretlendi.");
    }

    private void alertHistory() {
        TablePrinter t = new TablePrinter("No", "Seviye", "Tür", "Ürün", "Oluştu", "Çözüldü");
        for (Alert a : ctx.alerts.history(30)) {
            t.row(a.getId(), a.getLevel().label(), a.getType().label(), a.getSku(), a.getCreatedAt().format(TS),
                    a.getResolvedAt() == null ? "(aktif)" : a.getResolvedAt().format(TS));
        }
        io.out().print(t.render());
    }

    // ================================================================ raporlar

    private void reportMenu() {
        menu("RAPORLAR", List.of(
                new MenuItem("1", "Genel stok durumu", this::stockStatusReport),
                new MenuItem("2", "Stok değerleme (depo bazında)", this::valuationReport),
                new MenuItem("3", "ABC analizi", this::abcReport),
                new MenuItem("4", "Son kullanma tarihi raporu", this::expiryReport),
                new MenuItem("5", "Hareketsiz (ölü) stok", this::deadStockReport),
                new MenuItem("6", "Hareket geçmişi", () -> printMovements(ctx.inventory.movements(null, 30))),
                new MenuItem("7", "CSV olarak dışa aktar (Excel)", this::exportCsv)), false);
    }

    private void stockStatusReport() {
        TablePrinter t = new TablePrinter("Kod", "Ad", "Fiziksel", "Kullanılabilir", "Yolda", "Değer", "Durum");
        for (ReportService.StockRow r : ctx.reports.stockStatus()) {
            t.row(r.product().getSku(), r.product().getName(), Num.fmt(r.onHand()), Num.fmt(r.available()),
                    Num.fmt(r.onOrder()), Num.fmtMoney(r.value()), r.status().label());
        }
        io.out().print(t.render());
        io.println("  Toplam stok değeri: " + Num.fmtMoney(ctx.reports.totalInventoryValue()));
    }

    private void valuationReport() {
        TablePrinter t = new TablePrinter("Depo", "Parti Sayısı", "Değer");
        for (ReportService.WarehouseValue w : ctx.reports.valueByWarehouse()) {
            t.row(w.warehouse(), w.lotCount(), Num.fmtMoney(w.value()));
        }
        io.out().print(t.render());
        io.println("  Genel toplam (parti maliyetiyle): " + Num.fmtMoney(ctx.reports.totalInventoryValue()));
    }

    private void abcReport() {
        int days = io.integer("Kaç günlük tüketim", 90);
        TablePrinter t = new TablePrinter("Sınıf", "Kod", "Ad", "Tüketim Değeri", "Pay %", "Kümülatif %");
        for (ReportService.AbcRow r : ctx.reports.abcAnalysis(days)) {
            t.row(r.abcClass(), r.product().getSku(), r.product().getName(), Num.fmtMoney(r.consumptionValue()),
                    r.sharePercent(), r.cumulativePercent());
        }
        io.out().print(t.render());
        io.println("  A: sıkı takip / sık sayım, B: orta, C: basit kontrol önerilir.");
    }

    private void expiryReport() {
        int days = io.integer("Kaç gün içinde dolacaklar", 60);
        TablePrinter t = new TablePrinter("Kod", "Parti", "Depo", "Kalan", "SKT", "Kalan Gün");
        for (ReportService.ExpiryRow r : ctx.reports.expiryReport(days)) {
            t.row(r.product().getSku(), r.lot().getLotNo(), r.lot().getWarehouseCode(), Num.fmt(r.lot().getRemaining()),
                    ConsoleIO.date(r.lot().getExpiryDate()), r.daysLeft() < 0 ? "GEÇTİ (" + (-r.daysLeft()) + ")" : r.daysLeft());
        }
        io.out().print(t.render());
    }

    private void deadStockReport() {
        int days = io.integer("Kaç gündür hareketsiz", 60);
        TablePrinter t = new TablePrinter("Kod", "Ad", "Stok", "Bağlı Sermaye");
        ctx.reports.deadStock(days).forEach(r ->
                t.row(r.product().getSku(), r.product().getName(), Num.fmt(r.onHand()), Num.fmtMoney(r.value())));
        io.out().print(t.render());
    }

    private void exportCsv() {
        Path a = ctx.reports.exportStockCsv(Path.of("rapor", "stok-durumu.csv"));
        Path b = ctx.reports.exportMovementsCsv(Path.of("rapor", "hareketler.csv"), 10_000);
        io.println("  ✔ Oluşturuldu:\n    " + a.toAbsolutePath() + "\n    " + b.toAbsolutePath());
    }

    // ================================================================ depolar & ayarlar

    private void warehouseMenu() {
        menu("DEPOLAR", List.of(
                new MenuItem("1", "Depoları listele", this::printWarehouses),
                new MenuItem("2", "Depo ekle", () -> {
                    Warehouse w = ctx.catalog.addWarehouse(new Warehouse(io.required("Depo kodu"), io.required("Depo adı"),
                            io.optional("Konum")));
                    io.println("  ✔ Depo eklendi: " + w);
                })), false);
    }

    private void printWarehouses() {
        TablePrinter t = new TablePrinter("Kod", "Ad", "Konum");
        ctx.catalog.warehouses().forEach(w -> t.row(w.getCode(), w.getName(), w.getLocation()));
        io.out().print(t.render());
    }

    private void settingsMenu() {
        io.println(String.format("  Tahmin geçmişi: %d gün | Sipariş maliyeti: %s | Stok tutma oranı: %s | SKT uyarı süresi: %d gün",
                ctx.forecast.getHistoryDays(), Num.fmtMoney(ctx.forecast.getOrderCost()),
                Num.fmt(ctx.forecast.getHoldingRate()), ctx.alerts.getExpiryWarningDays()));
        if (!io.confirm("Değiştirmek ister misiniz?")) return;
        ctx.forecast.configure(io.integer("Tahmin geçmişi (gün)", ctx.forecast.getHistoryDays()),
                io.decimalOr("Sipariş başına sabit maliyet", ctx.forecast.getOrderCost()),
                io.decimalOr("Yıllık stok tutma oranı (ör. 0,25)", ctx.forecast.getHoldingRate()));
        ctx.alerts.setExpiryWarningDays(io.integer("SKT uyarı süresi (gün)", ctx.alerts.getExpiryWarningDays()));
        ctx.inventory.runExpiryScan();
        io.println("  ✔ Ayarlar güncellendi (oturum süresince geçerli).");
    }

    // ================================================================ ortak

    private String askWarehouse(String prompt) {
        List<Warehouse> ws = ctx.catalog.warehouses();
        if (ws.isEmpty()) {
            throw new StockException("Önce bir depo tanımlayın (7) Depolar menüsü)");
        }
        StringBuilder sb = new StringBuilder();
        ws.forEach(w -> sb.append(sb.isEmpty() ? "" : ", ").append(w.getCode()));
        String code = ws.size() == 1 ? io.line(prompt + " [" + ws.get(0).getCode() + "]") : io.required(prompt + " (" + sb + ")");
        if (code.isEmpty()) code = ws.get(0).getCode();
        return ctx.catalog.warehouse(code).getCode();
    }

    private void printLots(List<StockLot> lots) {
        TablePrinter t = new TablePrinter("Parti", "Depo", "Kalan", "Birim Maliyet", "Giriş", "SKT");
        var today = ctx.inventory.today();
        for (StockLot l : lots) {
            t.row(l.getLotNo(), l.getWarehouseCode(), Num.fmt(l.getRemaining()), Num.fmt(l.getUnitCost()),
                    l.getReceivedAt().format(TS),
                    ConsoleIO.date(l.getExpiryDate()) + (l.isExpired(today) ? " (GEÇTİ)" : ""));
        }
        io.out().print(t.render());
    }

    private void printMovements(List<StockMovement> list) {
        TablePrinter t = new TablePrinter("No", "Zaman", "Tür", "Kod", "Depo", "Parti", "Miktar", "Referans");
        for (StockMovement m : list) {
            String q = (m.getType().sign() > 0 ? "+" : "-") + Num.fmt(m.getQuantity());
            t.row(m.getId(), m.getTimestamp().format(TS), m.getType().label(), m.getSku(), m.getWarehouseCode(),
                    m.getLotNo(), q, m.getReference());
        }
        io.out().print(t.render());
    }
}
