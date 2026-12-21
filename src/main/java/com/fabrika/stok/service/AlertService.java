package com.fabrika.stok.service;

import com.fabrika.stok.alert.AlertListener;
import com.fabrika.stok.exception.NotFoundException;
import com.fabrika.stok.model.Alert;
import com.fabrika.stok.model.AlertLevel;
import com.fabrika.stok.model.AlertType;
import com.fabrika.stok.model.Product;
import com.fabrika.stok.model.StockLot;
import com.fabrika.stok.persistence.DataStore;
import com.fabrika.stok.util.IdGenerator;
import com.fabrika.stok.util.Num;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Stok seviyesi ve son kullanma tarihi uyarılarını üretir.
 * <ul>
 *   <li>Aynı koşul için tekrar tekrar uyarı üretilmez (tekilleştirme).</li>
 *   <li>Koşul ortadan kalktığında uyarı otomatik "çözüldü" olarak kapatılır.</li>
 *   <li>Seviye değişirse (ör. düşük → tükendi) eski uyarı kapanır, yenisi açılır.</li>
 * </ul>
 */
public class AlertService {
    private final DataStore store;
    private final IdGenerator ids;
    private final Clock clock;
    private final List<AlertListener> listeners = new CopyOnWriteArrayList<>();
    private volatile int expiryWarningDays = 30;

    public AlertService(DataStore store, IdGenerator ids, Clock clock) {
        this.store = store;
        this.ids = ids;
        this.clock = clock;
    }

    public void addListener(AlertListener l) {
        listeners.add(l);
    }

    public int getExpiryWarningDays() {
        return expiryWarningDays;
    }

    public void setExpiryWarningDays(int days) {
        this.expiryWarningDays = Math.max(1, days);
    }

    /** Ürünün kullanılabilir stok miktarına göre seviye uyarısını değerlendirir. */
    public synchronized void evaluateStock(Product p, BigDecimal available) {
        AlertType desired = classify(p, available);
        Optional<Alert> current = store.alerts.stream()
                .filter(Alert::isActive)
                .filter(a -> a.getType().isStockLevel() && p.getSku().equals(a.getSku()))
                .findFirst();

        if (current.isPresent() && current.get().getType() == desired) {
            return; // durum değişmedi, tekrar uyarma
        }
        current.ifPresent(this::resolve);
        if (desired != null) {
            raise(desired, levelOf(desired), p.getSku(), null, messageFor(desired, p, available));
        }
    }

    static AlertType classify(Product p, BigDecimal available) {
        if (!p.isActive()) {
            return null;
        }
        if (available.signum() <= 0) {
            return AlertType.OUT_OF_STOCK;
        }
        if (p.getSafetyStock().signum() > 0 && available.compareTo(p.getSafetyStock()) <= 0) {
            return AlertType.CRITICAL_STOCK;
        }
        if (p.getMinStock().signum() > 0 && available.compareTo(p.getMinStock()) <= 0) {
            return AlertType.LOW_STOCK;
        }
        if (p.getMaxStock().signum() > 0 && available.compareTo(p.getMaxStock()) > 0) {
            return AlertType.OVERSTOCK;
        }
        return null;
    }

    private static AlertLevel levelOf(AlertType t) {
        return switch (t) {
            case OUT_OF_STOCK, CRITICAL_STOCK, EXPIRED -> AlertLevel.CRITICAL;
            case LOW_STOCK, EXPIRING_SOON -> AlertLevel.WARNING;
            case OVERSTOCK -> AlertLevel.INFO;
        };
    }

    private static String messageFor(AlertType t, Product p, BigDecimal available) {
        String u = p.getUnit().symbol();
        return switch (t) {
            case OUT_OF_STOCK -> String.format("%s (%s) stokta kalmadı! Acil tedarik/üretim gerekli.",
                    p.getName(), p.getSku());
            case CRITICAL_STOCK -> String.format("%s (%s) emniyet stoğunun altında: %s %s (emniyet: %s %s)",
                    p.getName(), p.getSku(), Num.fmt(available), u, Num.fmt(p.getSafetyStock()), u);
            case LOW_STOCK -> String.format("%s (%s) sipariş noktasına düştü: %s %s (eşik: %s %s)",
                    p.getName(), p.getSku(), Num.fmt(available), u, Num.fmt(p.getMinStock()), u);
            case OVERSTOCK -> String.format("%s (%s) azami stoğu aştı: %s %s (azami: %s %s)",
                    p.getName(), p.getSku(), Num.fmt(available), u, Num.fmt(p.getMaxStock()), u);
            default -> p.getSku();
        };
    }

    /** Tüm partileri tarayıp SKT geçmiş / yaklaşan partiler için uyarı üretir. */
    public synchronized int scanExpiries(List<StockLot> lots) {
        LocalDate today = LocalDate.now(clock);
        int raised = 0;
        for (StockLot lot : lots) {
            AlertType desired = null;
            if (!lot.isEmpty() && lot.getExpiryDate() != null) {
                if (lot.isExpired(today)) {
                    desired = AlertType.EXPIRED;
                } else if (!lot.getExpiryDate().isAfter(today.plusDays(expiryWarningDays))) {
                    desired = AlertType.EXPIRING_SOON;
                }
            }
            Optional<Alert> current = store.alerts.stream()
                    .filter(Alert::isActive)
                    .filter(a -> lot.getId().equals(a.getLotId()))
                    .findFirst();
            if (current.isPresent() && current.get().getType() == desired) {
                continue;
            }
            current.ifPresent(this::resolve);
            if (desired != null) {
                long days = ChronoUnit.DAYS.between(today, lot.getExpiryDate());
                String msg = desired == AlertType.EXPIRED
                        ? String.format("%s parti %s (%s): SKT %s tarihinde doldu, %s birim kullanılamaz.",
                        lot.getSku(), lot.getLotNo(), lot.getWarehouseCode(), lot.getExpiryDate(), Num.fmt(lot.getRemaining()))
                        : String.format("%s parti %s (%s): SKT'ye %d gün kaldı (%s), kalan %s birim.",
                        lot.getSku(), lot.getLotNo(), lot.getWarehouseCode(), days, lot.getExpiryDate(), Num.fmt(lot.getRemaining()));
                raise(desired, levelOf(desired), lot.getSku(), lot.getId(), msg);
                raised++;
            }
        }
        return raised;
    }

    public synchronized List<Alert> activeAlerts() {
        return store.alerts.stream()
                .filter(Alert::isActive)
                .sorted(Comparator.comparing(Alert::getLevel).reversed().thenComparing(Alert::getCreatedAt))
                .toList();
    }

    public synchronized List<Alert> unacknowledgedAlerts() {
        return activeAlerts().stream().filter(a -> !a.isAcknowledged()).toList();
    }

    public synchronized List<Alert> history(int limit) {
        List<Alert> all = store.alerts;
        return all.subList(Math.max(0, all.size() - limit), all.size()).reversed();
    }

    public synchronized void acknowledge(String alertId) {
        Alert a = store.alerts.stream().filter(x -> x.getId().equals(alertId)).findFirst()
                .orElseThrow(() -> new NotFoundException("Uyarı", alertId));
        a.acknowledge(LocalDateTime.now(clock));
    }

    public synchronized int acknowledgeAll() {
        int n = 0;
        for (Alert a : store.alerts) {
            if (a.isActive() && !a.isAcknowledged()) {
                a.acknowledge(LocalDateTime.now(clock));
                n++;
            }
        }
        return n;
    }

    private void raise(AlertType type, AlertLevel level, String sku, String lotId, String msg) {
        Alert a = new Alert(ids.next("UYR"), type, level, sku, lotId, msg, LocalDateTime.now(clock));
        store.alerts.add(a);
        for (AlertListener l : listeners) {
            l.onAlertRaised(a);
        }
    }

    private void resolve(Alert a) {
        a.resolve(LocalDateTime.now(clock));
        for (AlertListener l : listeners) {
            l.onAlertResolved(a);
        }
    }

    boolean hasActive(String sku, AlertType type) {
        return store.alerts.stream().anyMatch(a -> a.isActive() && Objects.equals(a.getSku(), sku) && a.getType() == type);
    }
}
