package com.ilanguard.e2e;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;

import com.ilanguard.e2e.pages.AdminPage;
import com.ilanguard.e2e.pages.HomePage;
import com.ilanguard.e2e.pages.ListingDetailPage;
import com.ilanguard.e2e.pages.ListingFormPage;
import com.ilanguard.e2e.pages.ListingsPage;
import com.ilanguard.support.IntegrationTestBase;

/**
 * Selenium testlerinin ortak tabanı. Uygulama gerçek sunucu ve gerçek PostgreSQL ile çalışır;
 * her test kendi temiz tarayıcısını açar. Test başarısız olursa ekran görüntüsü kaydedilir.
 * Tarayıcıyı görerek çalıştırmak için: -Dselenium.headless=false
 */
@ExtendWith(ScreenshotOnFailure.class)
abstract class E2ETestBase extends IntegrationTestBase {

    private WebDriver driver;

    @BeforeEach
    void startBrowser() {
        ChromeOptions options = new ChromeOptions();
        if (Boolean.parseBoolean(System.getProperty("selenium.headless", "true"))) {
            options.addArguments("--headless=new");
        }
        options.addArguments("--no-sandbox", "--disable-dev-shm-usage", "--window-size=1280,900");
        driver = new ChromeDriver(options);
    }

    @AfterEach
    void closeBrowser() {
        if (driver != null) {
            driver.quit();
        }
    }

    /** Açık tarayıcı; henüz açılmadıysa null. */
    WebDriver driver() {
        return driver;
    }

    protected HomePage openHomePage() {
        return HomePage.open(driver, url(""));
    }

    protected ListingFormPage openListingForm() {
        return ListingFormPage.open(driver, url(""));
    }

    protected ListingsPage openListings() {
        return ListingsPage.open(driver, url(""));
    }

    protected ListingDetailPage openListing(long listingId) {
        return ListingDetailPage.open(driver, url(""), listingId);
    }

    protected AdminPage openAdmin() {
        return AdminPage.open(driver, url(""));
    }

    /** Açık sayfada JavaScript çalıştırır ve sonucunu döner. */
    protected Object executeScript(String script) {
        return ((JavascriptExecutor) driver).executeScript(script);
    }

    /** Aynı veritabanını paylaşan diğer testlerin ilanlarıyla karışmayan bir başlık üretir. */
    protected static String uniqueTitle(String prefix) {
        return prefix + " " + UUID.randomUUID().toString().substring(0, 8);
    }
}
