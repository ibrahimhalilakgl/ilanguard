package com.ilanguard.e2e.pages;

import java.util.List;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

/** İlan formu: {@code /listings/new} */
public class ListingFormPage extends Page {

    public ListingFormPage(WebDriver driver) {
        super(driver);
        waitFor(By.id("listing-form"));
    }

    public static ListingFormPage open(WebDriver driver, String baseUrl) {
        driver.get(baseUrl + "/listings/new");
        return new ListingFormPage(driver);
    }

    public ListingFormPage fill(ListingInput listing) {
        type("title", listing.title());
        type("brand", listing.brand());
        type("model", listing.model());
        type("modelYear", listing.modelYear());
        type("mileageKm", listing.mileageKm());
        type("price", listing.price());
        type("licenseCode", listing.licenseCode());
        return this;
    }

    /** Tek bir alana yazar; alan kimliği giriş kutusunun {@code id} değeridir. */
    public ListingFormPage type(String fieldId, String value) {
        WebElement input = driver.findElement(By.id(fieldId));
        input.clear();
        input.sendKeys(value);
        return this;
    }

    /** Formu gönderir; ilanın kaydedilip sonuç sayfasının açılmasını bekler. */
    public ListingDetailPage submit() {
        clickAndWaitForNewPage(driver.findElement(By.id("submit-listing")));
        return new ListingDetailPage(driver);
    }

    /** Formu gönderir; formun hata mesajlarıyla yeniden gösterilmesini bekler. */
    public ListingFormPage submitExpectingErrors() {
        clickAndWaitForNewPage(driver.findElement(By.id("submit-listing")));
        ListingFormPage redisplayed = new ListingFormPage(driver);
        redisplayed.waitFor(By.id("form-errors"));
        return redisplayed;
    }

    public boolean showsErrorBanner() {
        return isPresent(By.id("form-errors"));
    }

    public List<String> fieldErrors() {
        return texts(By.cssSelector("#listing-form .field-error"));
    }

    public String valueOf(String fieldId) {
        return driver.findElement(By.id(fieldId)).getDomProperty("value");
    }

    /** Marka kutusunun önerdiği, referans fiyatı bilinen markalar. */
    public List<String> brandSuggestions() {
        return attributes(By.cssSelector("#brand-options option"), "value");
    }
}
