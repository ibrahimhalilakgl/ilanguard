package com.ilanguard.e2e.pages;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;

/** Hata sayfası: bulunamayan ya da işlenemeyen istekler. */
public class ErrorPage extends Page {

    public ErrorPage(WebDriver driver) {
        super(driver);
        waitFor(By.id("error-title"));
    }

    public static ErrorPage open(WebDriver driver, String url) {
        driver.get(url);
        return new ErrorPage(driver);
    }

    public String heading() {
        return driver.findElement(By.id("error-title")).getText();
    }

    /** Sayfadaki "Yayındaki ilanlar" düğmesi. */
    public ListingsPage backToListings() {
        clickAndWaitForNewPage(driver.findElement(By.cssSelector("main .actions a[href$='/listings']")));
        return new ListingsPage(driver);
    }
}
