package com.fabrika.stok.persistence;

import com.fabrika.stok.model.Alert;
import com.fabrika.stok.model.BillOfMaterials;
import com.fabrika.stok.model.ProductionOrder;
import com.fabrika.stok.model.Product;
import com.fabrika.stok.model.PurchaseOrder;
import com.fabrika.stok.model.StockLot;
import com.fabrika.stok.model.StockMovement;
import com.fabrika.stok.model.Supplier;
import com.fabrika.stok.model.Warehouse;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Uygulamanın tüm durumunu tutan kök nesne. JSON olarak tek dosyaya yazılır. */
public class DataStore {
    public int schemaVersion = 1;
    public Map<String, Product> products = new LinkedHashMap<>();
    public Map<String, Warehouse> warehouses = new LinkedHashMap<>();
    public Map<String, Supplier> suppliers = new LinkedHashMap<>();
    public Map<String, BillOfMaterials> boms = new LinkedHashMap<>();
    public List<StockLot> lots = new ArrayList<>();
    public List<StockMovement> movements = new ArrayList<>();
    public Map<String, ProductionOrder> productionOrders = new LinkedHashMap<>();
    public Map<String, PurchaseOrder> purchaseOrders = new LinkedHashMap<>();
    public List<Alert> alerts = new ArrayList<>();
    public Map<String, Long> counters = new LinkedHashMap<>();

    /** Eski / eksik dosyalardan yüklenen null alanları tamamlar. */
    public DataStore normalize() {
        if (products == null) products = new LinkedHashMap<>();
        if (warehouses == null) warehouses = new LinkedHashMap<>();
        if (suppliers == null) suppliers = new LinkedHashMap<>();
        if (boms == null) boms = new LinkedHashMap<>();
        if (lots == null) lots = new ArrayList<>();
        if (movements == null) movements = new ArrayList<>();
        if (productionOrders == null) productionOrders = new LinkedHashMap<>();
        if (purchaseOrders == null) purchaseOrders = new LinkedHashMap<>();
        if (alerts == null) alerts = new ArrayList<>();
        if (counters == null) counters = new LinkedHashMap<>();
        return this;
    }
}
