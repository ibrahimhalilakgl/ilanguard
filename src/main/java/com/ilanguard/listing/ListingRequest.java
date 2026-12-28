package com.ilanguard.listing;

import java.math.BigDecimal;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * İlan gönderimi için dışarıdan gelen veri; hem web formu hem REST API bu sınıfı kullanır.
 * Buradaki koşullar biçimseldir (G1–G5): sağlanmazsa ilan hiç kaydedilmez.
 * Negatif fiyat gibi iş kuralı ihlalleri burada değil, değerlendirmede yakalanır.
 */
public class ListingRequest {

    private static final String NO_CONTROL_CHARS = "[^\\p{Cntrl}]*";
    private static final String CONTROL_CHARS_MESSAGE = "Kontrol karakteri içeremez";

    @NotBlank(message = "Başlık boş olamaz")
    @Size(max = 120, message = "Başlık en çok 120 karakter olabilir")
    @Pattern(regexp = NO_CONTROL_CHARS, message = CONTROL_CHARS_MESSAGE)
    private String title;

    @NotBlank(message = "Yetki belgesi kodu boş olamaz")
    @Size(max = 40, message = "Yetki belgesi kodu en çok 40 karakter olabilir")
    @Pattern(regexp = NO_CONTROL_CHARS, message = CONTROL_CHARS_MESSAGE)
    private String licenseCode;

    @NotBlank(message = "Marka boş olamaz")
    @Size(max = 60, message = "Marka en çok 60 karakter olabilir")
    @Pattern(regexp = NO_CONTROL_CHARS, message = CONTROL_CHARS_MESSAGE)
    private String brand;

    @NotBlank(message = "Model boş olamaz")
    @Size(max = 60, message = "Model en çok 60 karakter olabilir")
    @Pattern(regexp = NO_CONTROL_CHARS, message = CONTROL_CHARS_MESSAGE)
    private String model;

    @NotNull(message = "Model yılı boş olamaz")
    private Integer modelYear;

    @NotNull(message = "Kilometre boş olamaz")
    private Integer mileageKm;

    @NotNull(message = "Fiyat boş olamaz")
    @Digits(integer = 12, fraction = 2, message = "Fiyatın tam kısmı en çok 12, ondalık kısmı en çok 2 hane olabilir")
    private BigDecimal price;

    public NewListing toNewListing() {
        return new NewListing(title, licenseCode, brand, model, modelYear, mileageKm, price);
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getLicenseCode() {
        return licenseCode;
    }

    public void setLicenseCode(String licenseCode) {
        this.licenseCode = licenseCode;
    }

    public String getBrand() {
        return brand;
    }

    public void setBrand(String brand) {
        this.brand = brand;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public Integer getModelYear() {
        return modelYear;
    }

    public void setModelYear(Integer modelYear) {
        this.modelYear = modelYear;
    }

    public Integer getMileageKm() {
        return mileageKm;
    }

    public void setMileageKm(Integer mileageKm) {
        this.mileageKm = mileageKm;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }
}
