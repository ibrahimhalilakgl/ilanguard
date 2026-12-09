package com.ilanguard.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Uygulamayı gerçek bir tarayıcıda açar.
 * Tarayıcıyı görerek çalıştırmak için: -Dselenium.headless=false
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HomePageE2E {

    @Value("${local.server.port}")
    private int port;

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

    @Test
    @DisplayName("Ana sayfa tarayıcıda açılır ve üç kural kartını gösterir")
    void homePageShowsTitleAndRules() {
        driver.get("http://localhost:" + port + "/");

        assertThat(driver.getTitle()).isEqualTo("İlanGuard");
        assertThat(driver.findElement(By.id("app-title")).getText()).isEqualTo("İlanGuard");
        assertThat(driver.findElements(By.cssSelector(".rule"))).hasSize(3);
    }
}
