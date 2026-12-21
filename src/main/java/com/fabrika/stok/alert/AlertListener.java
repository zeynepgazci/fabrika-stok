package com.fabrika.stok.alert;

import com.fabrika.stok.model.Alert;

/** Yeni bir uyarı oluştuğunda veya kapandığında bilgilendirilen dinleyici (Observer). */
public interface AlertListener {
    void onAlertRaised(Alert alert);

    default void onAlertResolved(Alert alert) {
    }
}
