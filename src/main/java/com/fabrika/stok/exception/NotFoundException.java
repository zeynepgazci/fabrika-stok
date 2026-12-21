package com.fabrika.stok.exception;

public class NotFoundException extends StockException {
    public NotFoundException(String what, String id) {
        super(what + " bulunamadı: " + id);
    }
}
