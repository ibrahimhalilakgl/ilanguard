package com.ilanguard.e2e.pages;

import java.util.List;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;

/** İlan ayrıntısı ve değerlendirme sonucu: {@code /listings/{id}} */
public class ListingDetailPage extends Page {

    public ListingDetailPage(WebDriver driver) {
        super(driver);
        waitForPath("/listings/\\d+");
        waitFor(By.id("listing-title"));
    }

    public static ListingDetailPage open(WebDriver driver, String baseUrl, long listingId) {
        driver.get(baseUrl + "/listings/" + listingId);
        return new ListingDetailPage(driver);
    }

    /** İlanın kimliği, adres çubuğundan okunur. */
    public long listingId() {
        String url = driver.getCurrentUrl();
        return Long.parseLong(url.substring(url.lastIndexOf('/') + 1));
    }

    public String title() {
        return driver.findElement(By.id("listing-title")).getText();
    }

    /** Durumun kodu: APPROVED, FLAGGED ya da REJECTED. */
    public String status() {
        return driver.findElement(By.cssSelector("#listing-status [data-status]")).getDomAttribute("data-status");
    }

    /** Durumun kullanıcıya gösterilen adı. */
    public String statusLabel() {
        return driver.findElement(By.cssSelector("#listing-status [data-status]")).getText();
    }

    public List<String> findingCodes() {
        return attributes(By.cssSelector("#findings [data-finding]"), "data-finding");
    }

    /** Bulguların kullanıcıya gösterilen metinleri (düzey ve açıklama). */
    public List<String> findingTexts() {
        return texts(By.cssSelector("#findings [data-finding]"));
    }

    public boolean saysNoFindings() {
        return isPresent(By.id("no-findings"));
    }

    public boolean showsAdminDecision() {
        return isPresent(By.id("admin-decision"));
    }

    /** Ayrıntı tablosundaki bir satırın değeri; ör. {@code detail("Fiyat")}. */
    public String detail(String label) {
        return driver.findElement(By.xpath(
                "//dl[contains(@class,'details')]/dt[normalize-space()='" + label + "']/following-sibling::dd[1]"))
                .getText();
    }
}
