package com.ilanguard.reference;

import java.util.Optional;

import org.springframework.stereotype.Component;

import com.ilanguard.rules.LicenseRegistry;
import com.ilanguard.rules.LicenseStatus;

/**
 * Yetki belgesi durumunu veritabanındaki kayıtlardan okur.
 */
@Component
public class JpaLicenseRegistry implements LicenseRegistry {

    private final LicenseRecordRepository repository;

    public JpaLicenseRegistry(LicenseRecordRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<LicenseStatus> findStatus(String licenseCode) {
        return repository.findById(licenseCode).map(LicenseRecord::getStatus);
    }
}
