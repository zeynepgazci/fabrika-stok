package com.fabrika.stok.model;

public class Supplier {
    private String id;
    private String name;
    private String phone;
    private String email;

    protected Supplier() {
    }

    public Supplier(String id, String name, String phone, String email) {
        this.id = id.trim().toUpperCase();
        this.name = name;
        this.phone = phone;
        this.email = email;
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public String getPhone() { return phone; }
    public String getEmail() { return email; }

    @Override
    public String toString() {
        return id + " - " + name;
    }
}
