package com.ilanguard.rules;

import java.util.Optional;

/**
 * Yetki belgesi kayıtlarına erişim. Kurallar bu arayüzü kullanır;
 * kayıtların nerede tutulduğunu (veritabanı, servis) bilmez.
 */
public interface LicenseRegistry {

    Optional<LicenseStatus> findStatus(String licenseCode);
}
