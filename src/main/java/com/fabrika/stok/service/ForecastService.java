package com.fabrika.stok.service;

import com.fabrika.stok.model.Product;
import com.fabrika.stok.model.StockMovement;
import com.fabrika.stok.util.Num;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Tüketim geçmişine dayalı talep tahmini ve yeniden sipariş önerileri.
 * <ul>
 *   <li>Ortalama günlük tüketim: son N gündeki çıkış + üretim sarfı / N</li>
 *   <li>Dinamik sipariş noktası (ROP) = günlük tüketim × tedarik süresi + emniyet stoğu</li>
 *   <li>Ekonomik sipariş miktarı (EOQ) = √(2·D·S / H)</li>
 *   <li>Stok pozisyonu = kullanılabilir + yoldaki sipariş − planlı üretim rezervasyonu</li>
 * </ul>
 */
public class ForecastService {
    private final CatalogService catalog;
    private final InventoryService inventory;
    private final PurchaseService purchases;
    private final ProductionService production;
    private final Clock clock;

    private int historyDays = 90;
    private BigDecimal orderCost = new BigDecimal("250");        // sipariş başına sabit maliyet (S)
    private BigDecimal holdingRate = new BigDecimal("0.25");     // yıllık stok tutma oranı (H = oran × birim maliyet)

    public record ReorderSuggestion(Product product, BigDecimal available, BigDecimal onOrder, BigDecimal reserved,
                                    BigDecimal position, BigDecimal avgDailyUsage, BigDecimal reorderPoint,
                                    BigDecimal daysOfCover, BigDecimal eoq, BigDecimal suggestedQty, String reason) {
    }

    public ForecastService(CatalogService catalog, InventoryService inventory, PurchaseService purchases,
                           ProductionService production, Clock clock) {
        this.catalog = catalog;
        this.inventory = inventory;
        this.purchases = purchases;
        this.production = production;
        this.clock = clock;
    }

    public void configure(int historyDays, BigDecimal orderCost, BigDecimal holdingRate) {
        this.historyDays = Math.max(1, historyDays);
        this.orderCost = orderCost;
        this.holdingRate = holdingRate;
    }

    public int getHistoryDays() { return historyDays; }
    public BigDecimal getOrderCost() { return orderCost; }
    public BigDecimal getHoldingRate() { return holdingRate; }

    public BigDecimal averageDailyUsage(String sku) {
        LocalDateTime since = LocalDateTime.now(clock).minusDays(historyDays);
        BigDecimal total = inventory.movementsSince(since).stream()
                .filter(m -> m.getSku().equals(sku) && m.getType().isConsumption())
                .map(StockMovement::getQuantity)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return total.divide(BigDecimal.valueOf(historyDays), 4, RoundingMode.HALF_UP);
    }

    public BigDecimal reorderPoint(Product p, BigDecimal avgDaily) {
        BigDecimal dynamic = avgDaily.multiply(BigDecimal.valueOf(p.getLeadTimeDays())).add(p.getSafetyStock());
        return Num.qty(Num.max(p.getMinStock(), dynamic));
    }

    public BigDecimal eoq(Product p, BigDecimal avgDaily) {
        BigDecimal annualDemand = avgDaily.multiply(BigDecimal.valueOf(365));
        BigDecimal holding = p.getUnitCost().multiply(holdingRate);
        if (annualDemand.signum() == 0 || holding.signum() == 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal inside = BigDecimal.valueOf(2).multiply(annualDemand).multiply(orderCost)
                .divide(holding, 6, RoundingMode.HALF_UP);
        return inside.sqrt(MathContext.DECIMAL64).setScale(Num.QTY_SCALE, RoundingMode.HALF_UP);
    }

    public ReorderSuggestion analyze(Product p, Map<String, BigDecimal> reservations) {
        BigDecimal avail = inventory.getAvailable(p.getSku());
        BigDecimal onOrder = Num.qty(purchases.onOrder(p.getSku()));
        BigDecimal reserved = Num.qty(reservations.getOrDefault(p.getSku(), BigDecimal.ZERO));
        BigDecimal position = Num.qty(avail.add(onOrder).subtract(reserved));
        BigDecimal daily = averageDailyUsage(p.getSku());
        BigDecimal rop = reorderPoint(p, daily);
        BigDecimal eoq = eoq(p, daily);
        BigDecimal cover = daily.signum() == 0 ? null : avail.divide(daily, 1, RoundingMode.HALF_UP);

        BigDecimal qty = BigDecimal.ZERO;
        String reason = "Yeterli";
        if (position.compareTo(rop) <= 0) {
            BigDecimal leadDemand = daily.multiply(BigDecimal.valueOf(p.getLeadTimeDays()));
            BigDecimal toTarget = rop.add(leadDemand).subtract(position);
            if (toTarget.compareTo(rop.subtract(position)) <= 0 || toTarget.signum() <= 0) {
                toTarget = rop.subtract(position).add(BigDecimal.ONE);
            }
            qty = Num.max(eoq, toTarget);
            if (p.getMaxStock().signum() > 0) {
                BigDecimal room = p.getMaxStock().subtract(position);
                qty = Num.max(Num.min(qty, room), rop.subtract(position));
            }
            if (p.getUnit().isDiscrete()) {
                qty = qty.setScale(0, RoundingMode.CEILING);
            }
            qty = Num.qty(qty);
            reason = avail.signum() <= 0 ? "Stok tükendi"
                    : avail.compareTo(p.getSafetyStock()) <= 0 ? "Emniyet stoğu altında"
                    : "Sipariş noktası altında";
            if (reserved.signum() > 0) {
                reason += " (planlı üretim rezervasyonu dahil)";
            }
        }
        return new ReorderSuggestion(p, avail, onOrder, reserved, position, daily, rop, cover, eoq, qty, reason);
    }

    /** Sipariş verilmesi gereken (veya üretilmesi gereken) ürünlerin listesi; en acil olan başta. */
    public List<ReorderSuggestion> suggestions() {
        Map<String, BigDecimal> reservations = production.plannedComponentDemand();
        List<ReorderSuggestion> list = new ArrayList<>();
        for (Product p : catalog.activeProducts()) {
            ReorderSuggestion s = analyze(p, reservations);
            if (Num.isPositive(s.suggestedQty())) {
                list.add(s);
            }
        }
        list.sort(Comparator.comparing((ReorderSuggestion s) -> s.available().signum() > 0)
                .thenComparing(s -> Num.div(s.position(), Num.max(s.reorderPoint(), BigDecimal.ONE), 4)));
        return list;
    }

    /** Tedarikçiden alınabilen (reçetesi olmayan) ürünler için öneriler. */
    public List<ReorderSuggestion> purchaseSuggestions() {
        return suggestions().stream().filter(s -> production.bom(s.product().getSku()).isEmpty()).toList();
    }

    /** Üretilmesi gereken (reçetesi olan) ürünler için öneriler. */
    public List<ReorderSuggestion> productionSuggestions() {
        return suggestions().stream().filter(s -> production.bom(s.product().getSku()).isPresent()).toList();
    }
}
