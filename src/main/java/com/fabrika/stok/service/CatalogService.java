package com.fabrika.stok.service;

import com.fabrika.stok.exception.NotFoundException;
import com.fabrika.stok.exception.ValidationException;
import com.fabrika.stok.model.Product;
import com.fabrika.stok.model.ProductType;
import com.fabrika.stok.model.Supplier;
import com.fabrika.stok.model.Warehouse;
import com.fabrika.stok.persistence.DataStore;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Ürün, depo ve tedarikçi ana verilerini yönetir. */
public class CatalogService {
    private static final Locale TR = Locale.forLanguageTag("tr");
    private final DataStore store;

    public CatalogService(DataStore store) {
        this.store = store;
    }

    // ---------- Ürünler ----------
    public synchronized Product addProduct(Product p) {
        validate(p);
        if (store.products.containsKey(p.getSku())) {
            throw new ValidationException("Bu stok kodu zaten kayıtlı: " + p.getSku());
        }
        store.products.put(p.getSku(), p);
        return p;
    }

    public synchronized Product updateProduct(Product p) {
        validate(p);
        product(p.getSku());
        store.products.put(p.getSku(), p);
        return p;
    }

    private void validate(Product p) {
        if (p.getSku() == null || !p.getSku().matches("[A-Z0-9][A-Z0-9_.-]{1,29}")) {
            throw new ValidationException("Geçersiz stok kodu (2-30 karakter, harf/rakam/-/_/.): " + p.getSku());
        }
        if (p.getName() == null || p.getName().isBlank()) {
            throw new ValidationException("Ürün adı boş olamaz");
        }
        if (p.getUnitCost().signum() < 0 || p.getMinStock().signum() < 0 || p.getSafetyStock().signum() < 0
                || p.getMaxStock().signum() < 0) {
            throw new ValidationException("Maliyet ve stok eşikleri negatif olamaz");
        }
        if (p.getSafetyStock().compareTo(p.getMinStock()) > 0 && p.getMinStock().signum() > 0) {
            throw new ValidationException("Emniyet stoğu, sipariş noktasından büyük olamaz");
        }
        if (p.getMaxStock().signum() > 0 && p.getMaxStock().compareTo(p.getMinStock()) <= 0) {
            throw new ValidationException("Azami stok, sipariş noktasından büyük olmalı");
        }
        if (p.getLeadTimeDays() < 0) {
            throw new ValidationException("Tedarik süresi negatif olamaz");
        }
        if (p.getSupplierId() != null && !store.suppliers.containsKey(p.getSupplierId())) {
            throw new ValidationException("Tanımsız tedarikçi: " + p.getSupplierId());
        }
    }

    public synchronized Product product(String sku) {
        Product p = store.products.get(normalize(sku));
        if (p == null) {
            throw new NotFoundException("Ürün", sku);
        }
        return p;
    }

    public synchronized boolean hasProduct(String sku) {
        return store.products.containsKey(normalize(sku));
    }

    public synchronized List<Product> products() {
        return store.products.values().stream().sorted(Comparator.comparing(Product::getSku)).toList();
    }

    public synchronized List<Product> activeProducts() {
        return products().stream().filter(Product::isActive).toList();
    }

    public synchronized List<Product> search(String text) {
        String q = text.toLowerCase(TR);
        return products().stream()
                .filter(p -> p.getSku().toLowerCase(TR).contains(q)
                        || p.getName().toLowerCase(TR).contains(q)
                        || (p.getCategory() != null && p.getCategory().toLowerCase(TR).contains(q)))
                .toList();
    }

    public synchronized List<Product> byType(ProductType type) {
        return products().stream().filter(p -> p.getType() == type).toList();
    }

    // ---------- Depolar ----------
    public synchronized Warehouse addWarehouse(Warehouse w) {
        if (w.getCode() == null || w.getCode().isBlank()) {
            throw new ValidationException("Depo kodu boş olamaz");
        }
        if (store.warehouses.containsKey(w.getCode())) {
            throw new ValidationException("Bu depo kodu zaten kayıtlı: " + w.getCode());
        }
        store.warehouses.put(w.getCode(), w);
        return w;
    }

    public synchronized Warehouse warehouse(String code) {
        Warehouse w = store.warehouses.get(normalize(code));
        if (w == null) {
            throw new NotFoundException("Depo", code);
        }
        return w;
    }

    public synchronized List<Warehouse> warehouses() {
        return List.copyOf(store.warehouses.values());
    }

    // ---------- Tedarikçiler ----------
    public synchronized Supplier addSupplier(Supplier s) {
        if (store.suppliers.containsKey(s.getId())) {
            throw new ValidationException("Bu tedarikçi kodu zaten kayıtlı: " + s.getId());
        }
        store.suppliers.put(s.getId(), s);
        return s;
    }

    public synchronized Supplier supplier(String id) {
        Supplier s = store.suppliers.get(normalize(id));
        if (s == null) {
            throw new NotFoundException("Tedarikçi", id);
        }
        return s;
    }

    public synchronized List<Supplier> suppliers() {
        return List.copyOf(store.suppliers.values());
    }

    public static String normalize(String code) {
        return code == null ? null : code.trim().toUpperCase(Locale.ROOT);
    }
}
