package com.fabrika.stok.service;

import com.fabrika.stok.exception.NotFoundException;
import com.fabrika.stok.exception.StockException;
import com.fabrika.stok.exception.ValidationException;
import com.fabrika.stok.model.BillOfMaterials;
import com.fabrika.stok.model.BomLine;
import com.fabrika.stok.model.MovementType;
import com.fabrika.stok.model.ProductionOrder;
import com.fabrika.stok.model.ProductionStatus;
import com.fabrika.stok.model.Product;
import com.fabrika.stok.model.StockLot;
import com.fabrika.stok.persistence.DataStore;
import com.fabrika.stok.util.IdGenerator;
import com.fabrika.stok.util.Num;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Ürün ağacı (BOM) tanımları, çok seviyeli malzeme ihtiyaç planlaması (MRP) ve üretim emirleri.
 */
public class ProductionService {
    private final DataStore store;
    private final CatalogService catalog;
    private final InventoryService inventory;
    private final IdGenerator ids;
    private final Clock clock;

    /** Bir bileşen için ihtiyaç analizi satırı. */
    public record Requirement(String sku, int level, BigDecimal required, BigDecimal available, BigDecimal shortage,
                              boolean manufactured) {
        public boolean isShort() {
            return shortage.signum() > 0;
        }
    }

    /** Üretim için maliyet tahmini. */
    public record CostEstimate(BigDecimal totalCost, BigDecimal unitCost, Map<String, BigDecimal> breakdown) {
    }

    public ProductionService(DataStore store, CatalogService catalog, InventoryService inventory, IdGenerator ids,
                             Clock clock) {
        this.store = store;
        this.catalog = catalog;
        this.inventory = inventory;
        this.ids = ids;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ reçeteler

    public BillOfMaterials defineBom(BillOfMaterials bom) {
        return inventory.inTransaction(() -> doDefineBom(bom));
    }

    private BillOfMaterials doDefineBom(BillOfMaterials bom) {
        catalog.product(bom.getProductSku());
        if (!Num.isPositive(bom.getOutputQuantity())) {
            throw new ValidationException("Reçete çıktı miktarı sıfırdan büyük olmalı");
        }
        if (bom.getLines().isEmpty()) {
            throw new ValidationException("Reçetede en az bir bileşen olmalı");
        }
        Set<String> seen = new HashSet<>();
        for (BomLine l : bom.getLines()) {
            catalog.product(l.getComponentSku());
            if (!Num.isPositive(l.getQuantity())) {
                throw new ValidationException("Bileşen miktarı sıfırdan büyük olmalı: " + l.getComponentSku());
            }
            if (l.getScrapRatePercent().signum() < 0 || l.getScrapRatePercent().compareTo(BigDecimal.valueOf(100)) >= 0) {
                throw new ValidationException("Fire oranı 0-100 arasında olmalı: " + l.getComponentSku());
            }
            if (!seen.add(l.getComponentSku())) {
                throw new ValidationException("Bileşen reçetede birden fazla kez geçiyor: " + l.getComponentSku());
            }
        }
        // döngü kontrolü: yeni reçeteyi geçici olarak ekleyip grafı tara
        BillOfMaterials previous = store.boms.put(bom.getProductSku(), bom);
        try {
            detectCycle(bom.getProductSku());
        } catch (ValidationException e) {
            if (previous == null) {
                store.boms.remove(bom.getProductSku());
            } else {
                store.boms.put(bom.getProductSku(), previous);
            }
            throw e;
        }
        return bom;
    }

    private void detectCycle(String root) {
        Deque<String> path = new ArrayDeque<>();
        visit(root, path, new HashSet<>());
    }

    private void visit(String sku, Deque<String> path, Set<String> done) {
        if (path.contains(sku)) {
            List<String> cycle = new ArrayList<>(path);
            java.util.Collections.reverse(cycle);
            cycle.add(sku);
            throw new ValidationException("Reçetede döngü tespit edildi: " + String.join(" → ", cycle));
        }
        if (done.contains(sku)) {
            return;
        }
        path.push(sku);
        BillOfMaterials b = store.boms.get(sku);
        if (b != null) {
            for (BomLine l : b.getLines()) {
                visit(l.getComponentSku(), path, done);
            }
        }
        path.pop();
        done.add(sku);
    }

    public Optional<BillOfMaterials> bom(String sku) {
        return Optional.ofNullable(store.boms.get(CatalogService.normalize(sku)));
    }

    public List<BillOfMaterials> boms() {
        return List.copyOf(store.boms.values());
    }

    public void removeBom(String sku) {
        inventory.inTransaction(() -> doRemoveBom(sku));
    }

    private void doRemoveBom(String sku) {
        if (store.boms.remove(CatalogService.normalize(sku)) == null) {
            throw new NotFoundException("Reçete", sku);
        }
    }

    /** Bu bileşeni kullanan üst ürünler (nerede kullanılıyor analizi). */
    public List<String> whereUsed(String componentSku) {
        String c = CatalogService.normalize(componentSku);
        return store.boms.values().stream()
                .filter(b -> b.getLines().stream().anyMatch(l -> l.getComponentSku().equals(c)))
                .map(BillOfMaterials::getProductSku)
                .sorted()
                .toList();
    }

    // ------------------------------------------------------------------ MRP

    /**
     * Çok seviyeli net ihtiyaç hesabı. Önce mevcut stok kullanılır; yarı mamulde eksik kalan kısım
     * kendi reçetesi üzerinden alt bileşenlere patlatılır. Ortak bileşenlerde stok bir kez tüketilir.
     */
    public List<Requirement> materialRequirements(String sku, BigDecimal qty) {
        return inventory.inTransaction(() -> doMaterialRequirements(sku, qty));
    }

    private List<Requirement> doMaterialRequirements(String sku, BigDecimal qty) {
        String root = CatalogService.normalize(sku);
        BillOfMaterials bom = store.boms.get(root);
        if (bom == null) {
            throw new NotFoundException("Reçete", root);
        }
        Map<String, BigDecimal> projected = new HashMap<>();   // planlama boyunca kalan stok
        Map<String, Requirement> merged = new LinkedHashMap<>();
        explode(bom, Num.qty(qty), 1, projected, merged);
        return new ArrayList<>(merged.values());
    }

    private void explode(BillOfMaterials bom, BigDecimal qty, int level, Map<String, BigDecimal> projected,
                         Map<String, Requirement> merged) {
        for (BomLine line : bom.getLines()) {
            String c = line.getComponentSku();
            BigDecimal gross = bom.requirementFor(line, qty);
            BigDecimal stock = projected.computeIfAbsent(c, inventory::getAvailable);
            BigDecimal used = Num.min(stock, gross);
            projected.put(c, stock.subtract(used));
            BigDecimal net = gross.subtract(used);
            BillOfMaterials sub = store.boms.get(c);

            Requirement prev = merged.get(c);
            BigDecimal req = gross.add(prev == null ? BigDecimal.ZERO : prev.required());
            BigDecimal avail = inventory.getAvailable(c);
            BigDecimal shortage = Num.qty(Num.max(BigDecimal.ZERO, req.subtract(avail)));
            merged.put(c, new Requirement(c, prev == null ? level : Math.min(prev.level(), level), Num.qty(req),
                    avail, shortage, sub != null));

            if (net.signum() > 0 && sub != null) {
                explode(sub, net, level + 1, projected, merged);
            }
        }
    }

    /** Tek seviyeli (doğrudan bileşen) kontrol: bu depoda şu an üretim yapılabilir mi? */
    public List<Requirement> checkDirectAvailability(String sku, BigDecimal qty, String warehouse) {
        BillOfMaterials bom = bom(sku).orElseThrow(() -> new NotFoundException("Reçete", sku));
        List<Requirement> list = new ArrayList<>();
        for (BomLine l : bom.getLines()) {
            BigDecimal need = bom.requirementFor(l, qty);
            BigDecimal avail = inventory.getAvailable(l.getComponentSku(), warehouse);
            list.add(new Requirement(l.getComponentSku(), 1, need, avail,
                    Num.qty(Num.max(BigDecimal.ZERO, need.subtract(avail))), store.boms.containsKey(l.getComponentSku())));
        }
        return list;
    }

    /** Mevcut stoktaki bileşenlerle bu depoda en fazla kaç birim üretilebilir? */
    public BigDecimal maxProducible(String sku, String warehouse) {
        BillOfMaterials bom = bom(sku).orElseThrow(() -> new NotFoundException("Reçete", sku));
        BigDecimal max = null;
        for (BomLine l : bom.getLines()) {
            BigDecimal perUnit = bom.requirementFor(l, BigDecimal.ONE);
            BigDecimal avail = inventory.getAvailable(l.getComponentSku(), warehouse);
            BigDecimal possible = avail.divide(perUnit, 0, RoundingMode.FLOOR);
            max = max == null ? possible : max.min(possible);
        }
        BigDecimal result = max == null ? BigDecimal.ZERO : max;
        // birime göre yuvarlama zaten FLOOR ile yapıldı; çıktı partisi katsayısını dikkate al
        return result.max(BigDecimal.ZERO);
    }

    /** Reçetedeki bileşenlerin güncel ortalama maliyetleriyle (çok seviyeli) maliyet tahmini. */
    public CostEstimate estimateCost(String sku, BigDecimal qty) {
        Map<String, BigDecimal> breakdown = new LinkedHashMap<>();
        BigDecimal total = rollupCost(CatalogService.normalize(sku), Num.qty(qty), breakdown);
        return new CostEstimate(Num.money(total), Num.money(Num.div(total, qty, 4)), breakdown);
    }

    private BigDecimal rollupCost(String sku, BigDecimal qty, Map<String, BigDecimal> breakdown) {
        BillOfMaterials bom = store.boms.get(sku);
        if (bom == null) {
            throw new NotFoundException("Reçete", sku);
        }
        BigDecimal total = BigDecimal.ZERO;
        for (BomLine l : bom.getLines()) {
            BigDecimal need = bom.requirementFor(l, qty);
            BigDecimal cost;
            BigDecimal stockCost = inventory.averageCost(l.getComponentSku());
            if (store.boms.containsKey(l.getComponentSku()) && inventory.getAvailable(l.getComponentSku()).signum() == 0) {
                cost = rollupCost(l.getComponentSku(), need, new LinkedHashMap<>());
            } else {
                cost = need.multiply(stockCost);
            }
            breakdown.merge(l.getComponentSku(), Num.money(cost), BigDecimal::add);
            total = total.add(cost);
        }
        return total;
    }

    // ------------------------------------------------------------------ üretim emirleri

    public ProductionOrder createOrder(String sku, BigDecimal qty, String warehouse) {
        return inventory.inTransaction(() -> doCreateOrder(sku, qty, warehouse));
    }

    private ProductionOrder doCreateOrder(String sku, BigDecimal qty, String warehouse) {
        Product p = catalog.product(sku);
        catalog.warehouse(warehouse);
        if (!store.boms.containsKey(p.getSku())) {
            throw new ValidationException(p.getSku() + " için reçete tanımlı değil");
        }
        if (!Num.isPositive(qty)) {
            throw new ValidationException("Üretim miktarı sıfırdan büyük olmalı");
        }
        ProductionOrder o = new ProductionOrder(ids.next("UE"), p.getSku(), Num.qty(qty),
                CatalogService.normalize(warehouse), LocalDateTime.now(clock));
        store.productionOrders.put(o.getId(), o);
        return o;
    }

    /**
     * Üretim emrini tamamlar: tüm bileşenleri atomik olarak tüketir (biri bile yetersizse hiçbir şey değişmez),
     * gerçek tüketim maliyetinden birim maliyeti hesaplar ve mamulü yeni bir parti olarak stoğa alır.
     */
    public ProductionOrder complete(String orderId) {
        return inventory.inTransaction(() -> {
            ProductionOrder o;
            BillOfMaterials bom;
            {
                o = store.productionOrders.get(orderId);
                if (o == null) {
                    throw new NotFoundException("Üretim emri", orderId);
                }
                if (o.getStatus() != ProductionStatus.PLANNED) {
                    throw new ValidationException("Sadece planlanmış emirler tamamlanabilir (durum: " + o.getStatus().label() + ")");
                }
                bom = store.boms.get(o.getProductSku());
                if (bom == null) {
                    throw new ValidationException("Reçete silinmiş: " + o.getProductSku());
                }
            }
            List<Requirement> check = checkDirectAvailability(o.getProductSku(), o.getQuantity(), o.getWarehouseCode());
            List<Requirement> missing = check.stream().filter(Requirement::isShort).toList();
            if (!missing.isEmpty()) {
                StringBuilder sb = new StringBuilder("Üretim için yetersiz bileşen:");
                for (Requirement r : missing) {
                    sb.append(String.format("%n  - %s: gerekli %s, mevcut %s, eksik %s", r.sku(), Num.fmt(r.required()),
                            Num.fmt(r.available()), Num.fmt(r.shortage())));
                }
                throw new StockException(sb.toString());
            }
            Set<String> touched = new LinkedHashSet<>();
            BigDecimal totalCost = BigDecimal.ZERO;
            for (BomLine l : bom.getLines()) {
                BigDecimal need = bom.requirementFor(l, o.getQuantity());
                for (InventoryService.Consumption c : inventory.doConsume(l.getComponentSku(), o.getWarehouseCode(), need,
                        MovementType.PRODUCTION_CONSUME, o.getId(), "Üretim: " + o.getProductSku())) {
                    totalCost = totalCost.add(c.cost());
                }
                touched.add(l.getComponentSku());
            }
            BigDecimal unitCost = totalCost.divide(o.getQuantity(), 4, RoundingMode.HALF_UP);
            StockLot out = inventory.doReceive(o.getProductSku(), o.getWarehouseCode(), o.getQuantity(), unitCost, o.getId(),
                    null, MovementType.PRODUCTION_OUTPUT, o.getId(), null);
            touched.add(out.getSku());
            o.complete(LocalDateTime.now(clock), Num.money(unitCost));
            inventory.afterChange(touched);
            return o;
        });
    }

    public void cancel(String orderId) {
        inventory.inTransaction(() -> doCancel(orderId));
    }

    private void doCancel(String orderId) {
        ProductionOrder o = store.productionOrders.get(orderId);
        if (o == null) {
            throw new NotFoundException("Üretim emri", orderId);
        }
        if (o.getStatus() != ProductionStatus.PLANNED) {
            throw new ValidationException("Sadece planlanmış emirler iptal edilebilir");
        }
        o.cancel();
    }

    public List<ProductionOrder> orders() {
        return store.productionOrders.values().stream()
                .sorted(Comparator.comparing(ProductionOrder::getCreatedAt).reversed())
                .toList();
    }

    /** Planlanmış emirlerin henüz tüketmediği bileşen miktarları (rezervasyon). */
    public Map<String, BigDecimal> plannedComponentDemand() {
        Map<String, BigDecimal> m = new HashMap<>();
        for (ProductionOrder o : store.productionOrders.values()) {
            if (o.getStatus() != ProductionStatus.PLANNED) continue;
            BillOfMaterials b = store.boms.get(o.getProductSku());
            if (b == null) continue;
            for (BomLine l : b.getLines()) {
                m.merge(l.getComponentSku(), b.requirementFor(l, o.getQuantity()), BigDecimal::add);
            }
        }
        return m;
    }
}
