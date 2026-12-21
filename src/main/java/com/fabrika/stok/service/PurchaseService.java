package com.fabrika.stok.service;

import com.fabrika.stok.exception.NotFoundException;
import com.fabrika.stok.exception.ValidationException;
import com.fabrika.stok.model.Product;
import com.fabrika.stok.model.PurchaseOrder;
import com.fabrika.stok.model.PurchaseOrderLine;
import com.fabrika.stok.model.PurchaseStatus;
import com.fabrika.stok.model.StockLot;
import com.fabrika.stok.persistence.DataStore;
import com.fabrika.stok.util.IdGenerator;
import com.fabrika.stok.util.Num;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Tedarikçi siparişleri: oluşturma, otomatik öneriden sipariş, kısmi / tam teslim alma. */
public class PurchaseService {
    private final DataStore store;
    private final CatalogService catalog;
    private final InventoryService inventory;
    private final IdGenerator ids;
    private final Clock clock;

    public PurchaseService(DataStore store, CatalogService catalog, InventoryService inventory, IdGenerator ids,
                           Clock clock) {
        this.store = store;
        this.catalog = catalog;
        this.inventory = inventory;
        this.ids = ids;
        this.clock = clock;
    }

    public PurchaseOrder createOrder(String supplierId, List<PurchaseOrderLine> lines) {
        return inventory.inTransaction(() -> doCreateOrder(supplierId, lines));
    }

    private PurchaseOrder doCreateOrder(String supplierId, List<PurchaseOrderLine> lines) {
        String sup = catalog.supplier(supplierId).getId();
        if (lines.isEmpty()) {
            throw new ValidationException("Siparişte en az bir satır olmalı");
        }
        int maxLead = 0;
        for (PurchaseOrderLine l : lines) {
            Product p = catalog.product(l.getSku());
            if (!Num.isPositive(l.getQuantity())) {
                throw new ValidationException("Sipariş miktarı sıfırdan büyük olmalı: " + l.getSku());
            }
            maxLead = Math.max(maxLead, p.getLeadTimeDays());
        }
        PurchaseOrder po = new PurchaseOrder(ids.next("SA"), sup, LocalDateTime.now(clock),
                LocalDate.now(clock).plusDays(maxLead), lines);
        store.purchaseOrders.put(po.getId(), po);
        return po;
    }

    /** Öneri listesinden tedarikçi bazında gruplanmış siparişler oluşturur. Tedarikçisi olmayan ürünler atlanır. */
    public List<PurchaseOrder> createFromSuggestions(List<ForecastService.ReorderSuggestion> suggestions) {
        return inventory.inTransaction(() -> doCreateFromSuggestions(suggestions));
    }

    private List<PurchaseOrder> doCreateFromSuggestions(List<ForecastService.ReorderSuggestion> suggestions) {
        Map<String, List<PurchaseOrderLine>> bySupplier = new LinkedHashMap<>();
        for (ForecastService.ReorderSuggestion s : suggestions) {
            Product p = s.product();
            if (p.getSupplierId() == null || !Num.isPositive(s.suggestedQty())) {
                continue;
            }
            bySupplier.computeIfAbsent(p.getSupplierId(), k -> new ArrayList<>())
                    .add(new PurchaseOrderLine(p.getSku(), s.suggestedQty(), p.getUnitCost()));
        }
        List<PurchaseOrder> created = new ArrayList<>();
        bySupplier.forEach((sup, lines) -> created.add(createOrder(sup, lines)));
        return created;
    }

    /** Siparişteki bir kalemi (kısmen veya tamamen) depoya teslim alır. */
    public StockLot receive(String orderId, String sku, BigDecimal qty, String warehouse, String lotNo, LocalDate expiry) {
        return inventory.inTransaction(() -> {
            PurchaseOrder po;
            PurchaseOrderLine line;
            {
                po = order(orderId);
                if (!po.getStatus().isOpen()) {
                    throw new ValidationException("Sipariş açık değil (durum: " + po.getStatus().label() + ")");
                }
                String s = CatalogService.normalize(sku);
                line = po.line(s).orElseThrow(() -> new NotFoundException("Sipariş kalemi", s));
                if (qty.compareTo(line.getOpenQuantity()) > 0) {
                    throw new ValidationException("Teslim miktarı açık miktarı aşıyor (açık: "
                            + Num.fmt(line.getOpenQuantity()) + ")");
                }
            }
            StockLot lot = inventory.receive(line.getSku(), warehouse, qty, line.getUnitPrice(), lotNo, expiry, po.getId());
            {
                line.addReceived(qty);
                po.refreshStatus();
            }
            return lot;
        });
    }

    /** Tüm açık kalemleri tek seferde teslim alır. */
    public List<StockLot> receiveAll(String orderId, String warehouse) {
        return inventory.inTransaction(() -> {
            PurchaseOrder po = order(orderId);
            List<StockLot> lots = new ArrayList<>();
            for (PurchaseOrderLine l : List.copyOf(po.getLines())) {
                if (l.getOpenQuantity().signum() > 0) {
                    lots.add(receive(orderId, l.getSku(), l.getOpenQuantity(), warehouse, null, null));
                }
            }
            return lots;
        });
    }

    public void cancel(String orderId) {
        inventory.inTransaction(() -> doCancel(orderId));
    }

    private void doCancel(String orderId) {
        PurchaseOrder po = order(orderId);
        if (po.getStatus() != PurchaseStatus.ORDERED) {
            throw new ValidationException("Sadece hiç teslim alınmamış siparişler iptal edilebilir");
        }
        po.cancel();
    }

    public PurchaseOrder order(String id) {
        PurchaseOrder po = store.purchaseOrders.get(CatalogService.normalize(id));
        if (po == null) {
            throw new NotFoundException("Satın alma siparişi", id);
        }
        return po;
    }

    public List<PurchaseOrder> orders() {
        return store.purchaseOrders.values().stream()
                .sorted(Comparator.comparing(PurchaseOrder::getCreatedAt).reversed())
                .toList();
    }

    /** Geciken (beklenen tarihi geçmiş, hâlâ açık) siparişler. */
    public List<PurchaseOrder> overdueOrders() {
        LocalDate today = LocalDate.now(clock);
        return orders().stream()
                .filter(po -> po.getStatus().isOpen() && po.getExpectedDate().isBefore(today))
                .toList();
    }

    /** Ürün için açık siparişlerdeki henüz gelmemiş miktar. */
    public BigDecimal onOrder(String sku) {
        return store.purchaseOrders.values().stream()
                .filter(po -> po.getStatus().isOpen())
                .flatMap(po -> po.getLines().stream())
                .filter(l -> l.getSku().equals(sku))
                .map(PurchaseOrderLine::getOpenQuantity)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
