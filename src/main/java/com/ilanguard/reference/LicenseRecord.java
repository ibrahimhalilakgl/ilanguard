package com.ilanguard.reference;

import com.ilanguard.rules.LicenseStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Yetki belgesi kaydı. Kayıtlar örnek veridir ve Flyway ile yüklenir.
 */
@Entity
@Table(name = "license_record")
public class LicenseRecord {

    @Id
    @Column(length = 7)
    private String code;

    @Column(name = "holder_name", nullable = false, length = 120)
    private String holderName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private LicenseStatus status;

    protected LicenseRecord() {
    }

    public String getCode() {
        return code;
    }

    public String getHolderName() {
        return holderName;
    }

    public LicenseStatus getStatus() {
        return status;
    }
}
