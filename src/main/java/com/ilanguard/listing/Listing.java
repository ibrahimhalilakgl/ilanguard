package com.ilanguard.listing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import com.ilanguard.rules.Evaluation;
import com.ilanguard.rules.Finding;
import com.ilanguard.rules.ListingData;
import com.ilanguard.rules.ListingStatus;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

/**
 * Değerlendirilmiş bir araç ilanı. İlan, gönderildiği andaki değerlendirme sonucuyla birlikte oluşturulur;
 * sonrasında durumu yalnızca admin kararıyla değişebilir.
 */
@Entity
@Table(name = "listing")
public class Listing {

    /** Fiyat veritabanında kuruş hassasiyetiyle tutulur; bellekteki değer de aynı ölçekte olsun. */
    private static final int PRICE_SCALE = 2;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String title;

    @Column(nullable = false, length = 60)
    private String brand;

    @Column(nullable = false, length = 60)
    private String model;

    @Column(name = "model_year", nullable = false)
    private int modelYear;

    @Column(name = "mileage_km", nullable = false)
    private int mileageKm;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal price;

    @Column(name = "license_code", nullable = false, length = 40)
    private String licenseCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ListingStatus status;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "listing_finding", joinColumns = @JoinColumn(name = "listing_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "finding", nullable = false, length = 40)
    private Set<Finding> findings = EnumSet.noneOf(Finding.class);

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    protected Listing() {
    }

    public Listing(String title, ListingData data, Evaluation evaluation, Instant createdAt) {
        this.title = title.strip();
        this.brand = data.brand().strip();
        this.model = data.model().strip();
        this.modelYear = data.modelYear();
        this.mileageKm = data.mileageKm();
        this.price = data.price().setScale(PRICE_SCALE, RoundingMode.HALF_UP);
        this.licenseCode = data.licenseCode().strip();
        this.status = evaluation.status();
        this.findings.addAll(evaluation.findings());
        this.createdAt = toDatabasePrecision(createdAt);
    }

    /** A1: Yalnızca şüpheli ilan onaylanabilir. */
    public void approve(Instant reviewedAt) {
        decide(ListingStatus.APPROVED, reviewedAt);
    }

    /** A1: Yalnızca şüpheli ilan reddedilebilir. */
    public void reject(Instant reviewedAt) {
        decide(ListingStatus.REJECTED, reviewedAt);
    }

    private void decide(ListingStatus decision, Instant reviewedAt) {
        if (status != ListingStatus.FLAGGED) {
            throw new ListingNotReviewableException(id, status);
        }
        this.status = decision;
        this.reviewedAt = toDatabasePrecision(reviewedAt);
    }

    /** Veritabanı mikrosaniye tutar; bellekteki değer kaydedilenle aynı kalsın. */
    private static Instant toDatabasePrecision(Instant instant) {
        return instant.truncatedTo(ChronoUnit.MICROS);
    }

    public Long getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getBrand() {
        return brand;
    }

    public String getModel() {
        return model;
    }

    public int getModelYear() {
        return modelYear;
    }

    public int getMileageKm() {
        return mileageKm;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public String getLicenseCode() {
        return licenseCode;
    }

    public ListingStatus getStatus() {
        return status;
    }

    /** Bulgular, tanımlandıkları sırayla. */
    public List<Finding> getFindings() {
        return findings.stream().sorted().toList();
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public boolean isReviewedByAdmin() {
        return reviewedAt != null;
    }
}
