package com.ilanguard.e2e.pages;

import java.util.List;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;

/** Yayındaki ilanlar: {@code /listings} */
public class ListingsPage extends Page {

    public ListingsPage(WebDriver driver) {
        super(driver);
        waitForPath("/listings");
        waitFor(By.cssSelector("main h1"));
    }

    public static ListingsPage open(WebDriver driver, String baseUrl) {
        driver.get(baseUrl + "/listings");
        return new ListingsPage(driver);
    }

    public boolean shows(long listingId) {
        return isPresent(row(listingId));
    }

    public List<String> titles() {
        return texts(By.cssSelector("#listings tbody tr td:first-child a"));
    }

    /** Listedeki bir ilanın satırı: başlık, araç, model yılı, kilometre ve fiyat hücreleri. */
    public List<String> cellsOf(long listingId) {
        return texts(By.cssSelector("#listings tr[data-listing-id='" + listingId + "'] td"));
    }

    public ListingDetailPage openListing(long listingId) {
        clickAndWaitForNewPage(driver.findElement(row(listingId)).findElement(By.cssSelector("a")));
        return new ListingDetailPage(driver);
    }

    private static By row(long listingId) {
        return By.cssSelector("#listings tr[data-listing-id='" + listingId + "']");
    }
}
