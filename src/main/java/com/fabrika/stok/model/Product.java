package com.fabrika.stok.model;

import com.fabrika.stok.util.Num;

import java.math.BigDecimal;

/** Fabrikada stoklanan bir malzeme / ürün kartı. */
public class Product {
    private String sku;
    private String name;
    private String category;
    private ProductType type;
    private Unit unit;
    private BigDecimal unitCost = BigDecimal.ZERO;
    private BigDecimal minStock = BigDecimal.ZERO;     // yeniden sipariş noktası (ikaz eşiği)
    private BigDecimal safetyStock = BigDecimal.ZERO;  // emniyet stoğu (kritik eşik)
    private BigDecimal maxStock = BigDecimal.ZERO;     // 0 = üst limit yok
    private int leadTimeDays = 7;
    private String supplierId;
    private boolean perishable;
    private int shelfLifeDays;
    private boolean active = true;

    protected Product() {
    }

    public Product(String sku, String name, ProductType type, Unit unit) {
        this.sku = sku.trim().toUpperCase();
        this.name = name;
        this.type = type;
        this.unit = unit;
        this.category = type.label();
    }

    public String getSku() { return sku; }
    public String getName() { return name; }
    public String getCategory() { return category; }
    public ProductType getType() { return type; }
    public Unit getUnit() { return unit; }
    public BigDecimal getUnitCost() { return Num.nz(unitCost); }
    public BigDecimal getMinStock() { return Num.nz(minStock); }
    public BigDecimal getSafetyStock() { return Num.nz(safetyStock); }
    public BigDecimal getMaxStock() { return Num.nz(maxStock); }
    public int getLeadTimeDays() { return leadTimeDays; }
    public String getSupplierId() { return supplierId; }
    public boolean isPerishable() { return perishable; }
    public int getShelfLifeDays() { return shelfLifeDays; }
    public boolean isActive() { return active; }

    public Product name(String v) { this.name = v; return this; }
    public Product category(String v) { this.category = v; return this; }
    public Product unitCost(BigDecimal v) { this.unitCost = Num.money(v); return this; }
    public Product minStock(BigDecimal v) { this.minStock = Num.qty(v); return this; }
    public Product safetyStock(BigDecimal v) { this.safetyStock = Num.qty(v); return this; }
    public Product maxStock(BigDecimal v) { this.maxStock = Num.qty(v); return this; }
    public Product leadTimeDays(int v) { this.leadTimeDays = v; return this; }
    public Product supplierId(String v) { this.supplierId = v; return this; }
    public Product perishable(int shelfLifeDays) {
        this.perishable = shelfLifeDays > 0;
        this.shelfLifeDays = Math.max(0, shelfLifeDays);
        return this;
    }
    public Product active(boolean v) { this.active = v; return this; }

    @Override
    public String toString() {
        return sku + " - " + name;
    }
}
