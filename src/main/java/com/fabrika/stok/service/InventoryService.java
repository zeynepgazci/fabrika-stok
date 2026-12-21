package com.fabrika.stok.service;

import com.fabrika.stok.exception.InsufficientStockException;
import com.fabrika.stok.exception.ValidationException;
import com.fabrika.stok.model.MovementType;
import com.fabrika.stok.model.Product;
import com.fabrika.stok.model.StockLot;
import com.fabrika.stok.model.StockMovement;
import com.fabrika.stok.persistence.DataStore;
import com.fabrika.stok.util.IdGenerator;
import com.fabrika.stok.util.Num;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Supplier;

/**
 * Parti (lot) bazlı stok yönetimi.
 * <ul>
 *   <li>Normal ürünlerde FIFO (ilk giren ilk çıkar), bozulabilir ürünlerde FEFO (ilk bozulan ilk çıkar).</li>
 *   <li>SKT'si geçmiş partiler çıkışa kapalıdır ve kullanılabilir stoğa dahil edilmez.</li>
 *   <li>Tüm hareketler değiştirilemez kayıt olarak saklanır; maliyet parti bazında izlenir.</li>
 *   <li>Çok adımlı işlemler (üretim gibi) {@link #inTransaction} ile atomik yürütülür.</li>
 * </ul>
 */
public class InventoryService {
    private final DataStore store;
    private final CatalogService catalog;
    private final AlertService alerts;
    private final IdGenerator ids;
    private final Clock clock;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();

    /** Bir çıkışta hangi partiden ne kadar alındığını gösterir. */
    public record Consumption(StockLot lot, BigDecimal quantity) {
        public BigDecimal cost() {
            return quantity.multiply(lot.getUnitCost());
        }
    }

    public InventoryService(DataStore store, CatalogService catalog, AlertService alerts, IdGenerator ids, Clock clock) {
        this.store = store;
        this.catalog = catalog;
        this.alerts = alerts;
        this.ids = ids;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ işlem altyapısı

    /** Verilen işi yazma kilidi altında yürütür; iş sırasında değişen ürünlerin uyarıları en sonda değerlendirilir. */
    public <T> T inTransaction(Supplier<T> work) {
        lock.writeLock().lock();
        try {
            return work.get();
        } finally {
            lock.writeLock().unlock();
        }
    }

    public void inTransaction(Runnable work) {
        inTransaction(() -> {
            work.run();
            return null;
        });
    }

    private <T> T read(Supplier<T> work) {
        lock.readLock().lock();
        try {
            return work.get();
        } finally {
            lock.readLock().unlock();
        }
    }

    // ------------------------------------------------------------------ sorgular

    public LocalDate today() {
        return LocalDate.now(clock);
    }

    /** Tüm depolardaki fiziksel stok (SKT geçmişler dahil). */
    public BigDecimal getOnHand(String sku) {
        return read(() -> sum(lotsOf(sku, null, false)));
    }

    /** Tüm depolardaki kullanılabilir stok (SKT geçmişler hariç). */
    public BigDecimal getAvailable(String sku) {
        return read(() -> sum(lotsOf(sku, null, true)));
    }

    public BigDecimal getAvailable(String sku, String warehouse) {
        return read(() -> sum(lotsOf(sku, warehouse, true)));
    }

    public BigDecimal getOnHand(String sku, String warehouse) {
        return read(() -> sum(lotsOf(sku, warehouse, false)));
    }

    /** Çıkış sırasına göre dizilmiş, boş olmayan partiler. */
    public List<StockLot> lots(String sku, String warehouse) {
        return read(() -> lotsOf(sku, warehouse, false));
    }

    public List<StockLot> allOpenLots() {
        return read(() -> store.lots.stream().filter(l -> !l.isEmpty()).toList());
    }

    /** Ağırlıklı ortalama birim maliyet (stok yoksa kart maliyeti). */
    public BigDecimal averageCost(String sku) {
        return read(() -> {
            List<StockLot> ls = lotsOf(sku, null, false);
            BigDecimal qty = sum(ls);
            if (qty.signum() == 0) {
                return catalog.product(sku).getUnitCost();
            }
            BigDecimal value = ls.stream().map(StockLot::value).reduce(BigDecimal.ZERO, BigDecimal::add);
            return value.divide(qty, 4, RoundingMode.HALF_UP);
        });
    }

    public BigDecimal stockValue(String sku) {
        return read(() -> lotsOf(sku, null, false).stream().map(StockLot::value).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    public List<StockMovement> movements(String skuOrNull, int limit) {
        return read(() -> {
            List<StockMovement> filtered = store.movements.stream()
                    .filter(m -> skuOrNull == null || m.getSku().equals(skuOrNull))
                    .toList();
            return filtered.subList(Math.max(0, filtered.size() - limit), filtered.size()).reversed();
        });
    }

    public List<StockMovement> movementsSince(LocalDateTime since) {
        return read(() -> store.movements.stream().filter(m -> !m.getTimestamp().isBefore(since)).toList());
    }

    // ------------------------------------------------------------------ stok hareketleri

    /** Mal kabul / stok girişi. */
    public StockLot receive(String sku, String warehouse, BigDecimal qty, BigDecimal unitCost, String lotNo,
                            LocalDate expiry, String reference) {
        return inTransaction(() -> {
            StockLot lot = doReceive(sku, warehouse, qty, unitCost, lotNo, expiry, MovementType.RECEIPT, reference, null);
            afterChange(Set.of(lot.getSku()));
            return lot;
        });
    }

    /** Satış / sevkiyat / genel kullanım çıkışı. */
    public List<Consumption> issue(String sku, String warehouse, BigDecimal qty, String reference) {
        return inTransaction(() -> {
            List<Consumption> c = doConsume(sku, warehouse, qty, MovementType.ISSUE, reference, null);
            afterChange(Set.of(CatalogService.normalize(sku)));
            return c;
        });
    }

    /** Fire / hurda çıkışı (SKT'si geçmiş partiler dahil edilebilir). */
    public List<Consumption> scrap(String sku, String warehouse, BigDecimal qty, String reason, boolean expiredFirst) {
        return inTransaction(() -> {
            String s = CatalogService.normalize(sku);
            String w = CatalogService.normalize(warehouse);
            catalog.product(s);
            catalog.warehouse(w);
            BigDecimal remaining = Num.qty(qty);
            BigDecimal limit = expiredFirst ? sum(lotsOf(s, w, false)) : sum(lotsOf(s, w, true));
            if (!Num.isPositive(remaining)) {
                throw new ValidationException("Miktar sıfırdan büyük olmalı");
            }
            if (limit.compareTo(remaining) < 0) {
                throw new InsufficientStockException(s, w, remaining, limit);
            }
            List<Consumption> result = new ArrayList<>();
            if (expiredFirst) {
                for (StockLot lot : lotsOf(s, w, false)) {
                    if (remaining.signum() == 0) break;
                    if (lot.isExpired(today())) {
                        BigDecimal take = Num.min(remaining, lot.getRemaining());
                        result.add(take(lot, take, MovementType.SCRAP, "FIRE", reason));
                        remaining = remaining.subtract(take);
                    }
                }
            }
            if (remaining.signum() > 0) {
                result.addAll(doConsume(s, w, remaining, MovementType.SCRAP, "FIRE", reason));
            }
            afterChange(Set.of(s));
            return result;
        });
    }

    /** Depolar arası transfer: parti numarası, maliyet ve SKT korunur. */
    public void transfer(String sku, String from, String to, BigDecimal qty, String reference) {
        inTransaction(() -> {
            String s = CatalogService.normalize(sku);
            String src = CatalogService.normalize(from);
            String dst = CatalogService.normalize(to);
            catalog.warehouse(dst);
            if (src.equals(dst)) {
                throw new ValidationException("Kaynak ve hedef depo aynı olamaz");
            }
            List<Consumption> taken = doConsume(s, src, qty, MovementType.TRANSFER_OUT, reference, "→ " + dst);
            for (Consumption c : taken) {
                StockLot origin = c.lot();
                StockLot target = store.lots.stream().filter(l -> l.sameBatchAs(origin, dst)).findFirst().orElse(null);
                if (target == null) {
                    target = new StockLot(ids.next("LOT"), s, dst, origin.getLotNo(), c.quantity(),
                            origin.getUnitCost(), origin.getReceivedAt(), origin.getExpiryDate());
                    store.lots.add(target);
                } else {
                    target.add(c.quantity()); // aynı parti hedef depoda zaten varsa birleştir
                }
                record(MovementType.TRANSFER_IN, target, c.quantity(), reference, "← " + src);
            }
            afterChange(Set.of(s));
        });
    }

    /** Sayım sonucuna göre stoğu düzeltir; fark kadar artı/eksi hareket oluşturur. Farkı döner. */
    public BigDecimal adjustToCount(String sku, String warehouse, BigDecimal counted, String note) {
        return inTransaction(() -> {
            String s = CatalogService.normalize(sku);
            String w = CatalogService.normalize(warehouse);
            if (counted.signum() < 0) {
                throw new ValidationException("Sayım miktarı negatif olamaz");
            }
            BigDecimal current = sum(lotsOf(s, w, false));
            BigDecimal diff = Num.qty(counted.subtract(current));
            if (diff.signum() > 0) {
                doReceive(s, w, diff, averageCostUnlocked(s), "SAYIM-" + today(), null,
                        MovementType.ADJUSTMENT_PLUS, "SAYIM", note);
            } else if (diff.signum() < 0) {
                // sayım eksiğinde önce en eski / SKT geçmiş partiler düşülür
                BigDecimal remaining = diff.negate();
                for (StockLot lot : lotsOf(s, w, false)) {
                    if (remaining.signum() == 0) break;
                    BigDecimal t = Num.min(remaining, lot.getRemaining());
                    take(lot, t, MovementType.ADJUSTMENT_MINUS, "SAYIM", note);
                    remaining = remaining.subtract(t);
                }
            }
            afterChange(Set.of(s));
            return diff;
        });
    }

    // ------------------------------------------------------------------ paket içi (işlem içinde kullanılır)

    StockLot doReceive(String sku, String warehouse, BigDecimal qty, BigDecimal unitCost, String lotNo,
                       LocalDate expiry, MovementType type, String reference, String note) {
        Product p = catalog.product(sku);
        String w = catalog.warehouse(warehouse).getCode();
        if (!Num.isPositive(qty)) {
            throw new ValidationException("Miktar sıfırdan büyük olmalı");
        }
        if (p.getUnit().isDiscrete() && qty.stripTrailingZeros().scale() > 0) {
            throw new ValidationException(p.getUnit().symbol() + " birimli ürün için miktar tam sayı olmalı");
        }
        if (unitCost != null && unitCost.signum() < 0) {
            throw new ValidationException("Birim maliyet negatif olamaz");
        }
        LocalDate exp = expiry;
        if (exp == null && p.isPerishable()) {
            exp = today().plusDays(p.getShelfLifeDays());
        }
        String lotNumber = (lotNo == null || lotNo.isBlank()) ? ids.next("P") : lotNo.trim();
        StockLot lot = new StockLot(ids.next("LOT"), p.getSku(), w, lotNumber, qty,
                unitCost == null ? p.getUnitCost() : unitCost, LocalDateTime.now(clock), exp);
        store.lots.add(lot);
        record(type, lot, lot.getInitialQuantity(), reference, note);
        return lot;
    }

    /** Ön kontrol yapıp FIFO/FEFO sırasıyla partilerden düşer. Yetersizse hiçbir şey değişmez. */
    List<Consumption> doConsume(String sku, String warehouse, BigDecimal qty, MovementType type,
                                String reference, String note) {
        Product p = catalog.product(sku);
        String w = catalog.warehouse(warehouse).getCode();
        BigDecimal need = Num.qty(qty);
        if (!Num.isPositive(need)) {
            throw new ValidationException("Miktar sıfırdan büyük olmalı");
        }
        List<StockLot> usable = lotsOf(p.getSku(), w, true);
        BigDecimal available = sum(usable);
        if (available.compareTo(need) < 0) {
            throw new InsufficientStockException(p.getSku(), w, need, available);
        }
        List<Consumption> result = new ArrayList<>();
        for (StockLot lot : usable) {
            if (need.signum() == 0) break;
            BigDecimal t = Num.min(need, lot.getRemaining());
            result.add(take(lot, t, type, reference, note));
            need = need.subtract(t);
        }
        return result;
    }

    void afterChange(Set<String> skus) {
        for (String s : new LinkedHashSet<>(skus)) {
            Product p = catalog.product(s);
            alerts.evaluateStock(p, sum(lotsOf(s, null, true)));
        }
    }

    BigDecimal averageCostUnlocked(String sku) {
        List<StockLot> ls = lotsOf(sku, null, false);
        BigDecimal qty = sum(ls);
        if (qty.signum() == 0) {
            return catalog.product(sku).getUnitCost();
        }
        return ls.stream().map(StockLot::value).reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(qty, 4, RoundingMode.HALF_UP);
    }

    // ------------------------------------------------------------------ yardımcılar

    private Consumption take(StockLot lot, BigDecimal qty, MovementType type, String reference, String note) {
        lot.take(qty);
        record(type, lot, qty, reference, note);
        return new Consumption(lot, qty);
    }

    private void record(MovementType type, StockLot lot, BigDecimal qty, String reference, String note) {
        store.movements.add(new StockMovement(ids.next("HRK"), LocalDateTime.now(clock), type, lot.getSku(),
                lot.getWarehouseCode(), lot.getLotNo(), Num.qty(qty), lot.getUnitCost(), reference, note));
    }

    private List<StockLot> lotsOf(String sku, String warehouse, boolean usableOnly) {
        String s = CatalogService.normalize(sku);
        String w = CatalogService.normalize(warehouse);
        Product p = store.products.get(s);
        boolean fefo = p != null && p.isPerishable();
        LocalDate today = today();
        Comparator<StockLot> order = fefo
                ? Comparator.comparing(StockLot::getExpiryDate, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(StockLot::getReceivedAt)
                : Comparator.comparing(StockLot::getReceivedAt);
        return store.lots.stream()
                .filter(l -> l.getSku().equals(s))
                .filter(l -> w == null || l.getWarehouseCode().equals(w))
                .filter(l -> !l.isEmpty())
                .filter(l -> !usableOnly || !l.isExpired(today))
                .sorted(order.thenComparing(StockLot::getId))
                .toList();
    }

    private static BigDecimal sum(List<StockLot> lots) {
        return Num.qty(lots.stream().map(StockLot::getRemaining).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    /** Tüm aktif ürünlerin stok uyarılarını yeniden değerlendirir (ör. eşik değişikliğinden sonra). */
    public void reevaluateAll() {
        inTransaction(() -> afterChange(new LinkedHashSet<>(store.products.keySet())));
    }

    /** SKT taramasını çalıştırır; SKT'si yeni geçen partiler kullanılabilir stoğu da düşürdüğünden seviyeler de yenilenir. */
    public int runExpiryScan() {
        return inTransaction(() -> {
            int n = alerts.scanExpiries(store.lots);
            afterChange(new LinkedHashSet<>(store.products.keySet()));
            return n;
        });
    }
}
