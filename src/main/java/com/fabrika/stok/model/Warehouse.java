package com.fabrika.stok.model;

public class Warehouse {
    private String code;
    private String name;
    private String location;

    protected Warehouse() {
    }

    public Warehouse(String code, String name, String location) {
        this.code = code.trim().toUpperCase();
        this.name = name;
        this.location = location;
    }

    public String getCode() { return code; }
    public String getName() { return name; }
    public String getLocation() { return location; }

    @Override
    public String toString() {
        return code + " - " + name;
    }
}
