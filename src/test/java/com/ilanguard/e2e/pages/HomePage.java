package com.ilanguard.e2e.pages;

import java.util.List;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;

/** Ana sayfa: {@code /} */
public class HomePage extends Page {

    public HomePage(WebDriver driver) {
        super(driver);
        waitFor(By.id("app-title"));
    }

    public static HomePage open(WebDriver driver, String baseUrl) {
        driver.get(baseUrl + "/");
        return new HomePage(driver);
    }

    public String heading() {
        return driver.findElement(By.id("app-title")).getText();
    }

    public List<String> ruleTitles() {
        return texts(By.cssSelector(".rule h2"));
    }

    /** Sayfanın ortasındaki "İlan ver" düğmesi. */
    public ListingFormPage startNewListing() {
        clickAndWaitForNewPage(driver.findElement(By.cssSelector("main .actions a[href$='/listings/new']")));
        return new ListingFormPage(driver);
    }
}
