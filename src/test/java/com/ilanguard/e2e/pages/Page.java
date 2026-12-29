package com.ilanguard.e2e.pages;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

/**
 * Sayfa nesnelerinin ortak tabanı: bekleme, üst menü ve bilgi mesajları.
 * Testler tarayıcıya doğrudan değil sayfa nesneleri üzerinden erişir; böylece bir sayfanın HTML'i
 * değiştiğinde yalnızca o sayfanın nesnesi güncellenir.
 */
public abstract class Page {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    protected final WebDriver driver;

    protected Page(WebDriver driver) {
        this.driver = driver;
    }

    // ---- Üst menü

    public ListingsPage goToListings() {
        clickAndWaitForNewPage(driver.findElement(By.id("nav-listings")));
        return new ListingsPage(driver);
    }

    public ListingFormPage goToNewListing() {
        clickAndWaitForNewPage(driver.findElement(By.id("nav-new-listing")));
        return new ListingFormPage(driver);
    }

    public AdminPage goToAdmin() {
        clickAndWaitForNewPage(driver.findElement(By.id("nav-admin")));
        return new AdminPage(driver);
    }

    public HomePage goToHome() {
        clickAndWaitForNewPage(driver.findElement(By.cssSelector("header a.brand")));
        return new HomePage(driver);
    }

    // ---- Sayfa bilgisi

    public String browserTitle() {
        return driver.getTitle();
    }

    /** Başarı mesajı (yeşil kutu); yoksa boş. */
    public Optional<String> flashMessage() {
        return optionalText(By.id("flash-message"));
    }

    /** Hata mesajı (kırmızı kutu); yoksa boş. */
    public Optional<String> flashError() {
        return optionalText(By.id("flash-error"));
    }

    // ---- Alt sınıflar için yardımcılar

    protected WebElement waitFor(By locator) {
        return newWait().until(ExpectedConditions.visibilityOfElementLocated(locator));
    }

    protected void waitForPath(String pathRegex) {
        newWait().until(ExpectedConditions.urlMatches("^https?://[^/]+" + pathRegex + "$"));
    }

    /**
     * Yeni sayfa yüklenmesine yol açan tıklama. Eski sayfanın kaybolması beklenir;
     * böylece ardından gelen kontroller yanlışlıkla eski sayfaya bakmaz.
     */
    protected void clickAndWaitForNewPage(WebElement element) {
        WebElement oldPage = driver.findElement(By.tagName("html"));
        element.click();
        newWait().until(ExpectedConditions.stalenessOf(oldPage));
    }

    protected boolean isPresent(By locator) {
        return !driver.findElements(locator).isEmpty();
    }

    protected Optional<String> optionalText(By locator) {
        List<WebElement> elements = driver.findElements(locator);
        return elements.isEmpty() ? Optional.empty() : Optional.of(elements.get(0).getText());
    }

    protected List<String> texts(By locator) {
        return driver.findElements(locator).stream().map(WebElement::getText).toList();
    }

    protected List<String> attributes(By locator, String attribute) {
        return driver.findElements(locator).stream().map(element -> element.getDomAttribute(attribute)).toList();
    }

    private WebDriverWait newWait() {
        return new WebDriverWait(driver, TIMEOUT);
    }
}
