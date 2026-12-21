package com.fabrika.stok.service;

import com.fabrika.stok.model.Product;
import com.fabrika.stok.model.StockLot;
import com.fabrika.stok.model.StockMovement;
import com.fabrika.stok.util.Num;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Yönetim raporları: stok durumu, değerleme, ABC analizi, SKT raporu, CSV dışa aktarım. */
public class ReportService {
    private final CatalogService catalog;
    private final InventoryService inventory;
    private final PurchaseService purchases;
    private final Clock clock;

    public enum StockStatus {
        TUKENDI("TÜKENDİ"), KRITIK("KRİTİK"), DUSUK("DÜŞÜK"), NORMAL("Normal"), FAZLA("FAZLA"), PASIF("Pasif");

        private final String label;

        StockStatus(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public record StockRow(Product product, BigDecimal onHand, BigDecimal available, BigDecimal onOrder,
                           BigDecimal value, StockStatus status) {
    }

    public record AbcRow(Product product, BigDecimal consumptionValue, BigDecimal sharePercent,
                         BigDecimal cumulativePercent, char abcClass) {
    }

    public record ExpiryRow(StockLot lot, Product product, long daysLeft) {
    }

    public record WarehouseValue(String warehouse, BigDecimal value, int lotCount) {
    }

    public ReportService(CatalogService catalog, InventoryService inventory, PurchaseService purchases, Clock clock) {
        this.catalog = catalog;
        this.inventory = inventory;
        this.purchases = purchases;
        this.clock = clock;
    }

    public List<StockRow> stockStatus() {
        List<StockRow> rows = new ArrayList<>();
        for (Product p : catalog.products()) {
            BigDecimal onHand = inventory.getOnHand(p.getSku());
            BigDecimal avail = inventory.getAvailable(p.getSku());
            rows.add(new StockRow(p, onHand, avail, Num.qty(purchases.onOrder(p.getSku())),
                    Num.money(inventory.stockValue(p.getSku())), statusOf(p, avail)));
        }
        rows.sort(Comparator.comparing(StockRow::status).thenComparing(r -> r.product().getSku()));
        return rows;
    }

    public static StockStatus statusOf(Product p, BigDecimal avail) {
        if (!p.isActive()) return StockStatus.PASIF;
        if (avail.signum() <= 0) return StockStatus.TUKENDI;
        if (p.getSafetyStock().signum() > 0 && avail.compareTo(p.getSafetyStock()) <= 0) return StockStatus.KRITIK;
        if (p.getMinStock().signum() > 0 && avail.compareTo(p.getMinStock()) <= 0) return StockStatus.DUSUK;
        if (p.getMaxStock().signum() > 0 && avail.compareTo(p.getMaxStock()) > 0) return StockStatus.FAZLA;
        return StockStatus.NORMAL;
    }

    public BigDecimal totalInventoryValue() {
        return Num.money(inventory.allOpenLots().stream().map(StockLot::value).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    public List<WarehouseValue> valueByWarehouse() {
        Map<String, BigDecimal> values = new HashMap<>();
        Map<String, Integer> counts = new HashMap<>();
        for (StockLot l : inventory.allOpenLots()) {
            values.merge(l.getWarehouseCode(), l.value(), BigDecimal::add);
            counts.merge(l.getWarehouseCode(), 1, Integer::sum);
        }
        return values.entrySet().stream()
                .map(e -> new WarehouseValue(e.getKey(), Num.money(e.getValue()), counts.get(e.getKey())))
                .sorted(Comparator.comparing(WarehouseValue::value).reversed())
                .toList();
    }

    /** Son N gündeki tüketim değerine göre ABC sınıflandırması (A: %80, B: %15, C: %5). */
    public List<AbcRow> abcAnalysis(int days) {
        LocalDateTime since = LocalDateTime.now(clock).minusDays(days);
        Map<String, BigDecimal> value = new HashMap<>();
        for (StockMovement m : inventory.movementsSince(since)) {
            if (m.getType().isConsumption()) {
                value.merge(m.getSku(), m.value(), BigDecimal::add);
            }
        }
        BigDecimal total = value.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        List<Map.Entry<String, BigDecimal>> sorted = value.entrySet().stream()
                .sorted(Map.Entry.<String, BigDecimal>comparingByValue().reversed())
                .toList();
        List<AbcRow> rows = new ArrayList<>();
        BigDecimal cumulative = BigDecimal.ZERO;
        for (Map.Entry<String, BigDecimal> e : sorted) {
            BigDecimal share = Num.div(e.getValue().multiply(BigDecimal.valueOf(100)), total, 2);
            BigDecimal before = cumulative;
            cumulative = cumulative.add(share);
            char cls = before.compareTo(BigDecimal.valueOf(80)) < 0 ? 'A'
                    : before.compareTo(BigDecimal.valueOf(95)) < 0 ? 'B' : 'C';
            rows.add(new AbcRow(catalog.product(e.getKey()), Num.money(e.getValue()), share,
                    cumulative.setScale(2, RoundingMode.HALF_UP), cls));
        }
        return rows;
    }

    public List<ExpiryRow> expiryReport(int withinDays) {
        LocalDate today = LocalDate.now(clock);
        return inventory.allOpenLots().stream()
                .filter(l -> l.getExpiryDate() != null && !l.getExpiryDate().isAfter(today.plusDays(withinDays)))
                .map(l -> new ExpiryRow(l, catalog.product(l.getSku()), ChronoUnit.DAYS.between(today, l.getExpiryDate())))
                .sorted(Comparator.comparingLong(ExpiryRow::daysLeft))
                .toList();
    }

    /** Hareketsiz (ölü) stok: son N günde hiç tüketilmemiş ama stokta bulunan ürünler. */
    public List<StockRow> deadStock(int days) {
        LocalDateTime since = LocalDateTime.now(clock).minusDays(days);
        var consumed = inventory.movementsSince(since).stream()
                .filter(m -> m.getType().isConsumption())
                .map(StockMovement::getSku)
                .collect(java.util.stream.Collectors.toSet());
        return stockStatus().stream()
                .filter(r -> r.onHand().signum() > 0 && !consumed.contains(r.product().getSku()))
                .sorted(Comparator.comparing(StockRow::value).reversed())
                .toList();
    }

    public Path exportStockCsv(Path file) {
        StringBuilder sb = new StringBuilder("\uFEFF"); // Excel'in UTF-8'i tanıması için BOM
        sb.append("Stok Kodu;Ürün Adı;Tür;Birim;Fiziksel Stok;Kullanılabilir;Yoldaki Sipariş;Sipariş Noktası;Emniyet Stoğu;Değer (TL);Durum\n");
        for (StockRow r : stockStatus()) {
            Product p = r.product();
            sb.append(String.join(";", p.getSku(), csv(p.getName()), p.getType().label(), p.getUnit().symbol(),
                    Num.fmt(r.onHand()), Num.fmt(r.available()), Num.fmt(r.onOrder()), Num.fmt(p.getMinStock()),
                    Num.fmt(p.getSafetyStock()), r.value().toPlainString(), r.status().label())).append('\n');
        }
        return write(file, sb.toString());
    }

    public Path exportMovementsCsv(Path file, int limit) {
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("Hareket No;Tarih;Tür;Stok Kodu;Depo;Parti;Miktar;Birim Maliyet;Referans;Not\n");
        for (StockMovement m : inventory.movements(null, limit)) {
            sb.append(String.join(";", m.getId(), m.getTimestamp().toString(), m.getType().label(), m.getSku(),
                    m.getWarehouseCode(), csv(m.getLotNo()), Num.fmt(m.getQuantity().multiply(BigDecimal.valueOf(m.getType().sign()))),
                    Num.fmt(m.getUnitCost()), csv(m.getReference()), csv(m.getNote()))).append('\n');
        }
        return write(file, sb.toString());
    }

    private static String csv(String s) {
        if (s == null) return "";
        return s.contains(";") || s.contains("\"") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }

    private static Path write(Path file, String content) {
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            return Files.writeString(file, content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
