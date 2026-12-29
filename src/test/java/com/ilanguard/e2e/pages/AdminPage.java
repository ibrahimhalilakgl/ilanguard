package com.ilanguard.e2e.pages;

import java.util.List;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;

/** Admin onay ekranı: {@code /admin} */
public class AdminPage extends Page {

    public AdminPage(WebDriver driver) {
        super(driver);
        waitForPath("/admin");
        waitFor(By.cssSelector("main h1"));
    }

    public static AdminPage open(WebDriver driver, String baseUrl) {
        driver.get(baseUrl + "/admin");
        return new AdminPage(driver);
    }

    /** İlan "Onay bekleyen ilanlar" tablosunda mı? */
    public boolean isPending(long listingId) {
        return isPresent(pendingRow(listingId));
    }

    public List<String> pendingFindingCodes(long listingId) {
        return attributes(By.cssSelector(pendingRowCss(listingId) + " [data-finding]"), "data-finding");
    }

    public AdminPage approve(long listingId) {
        clickAndWaitForNewPage(driver.findElement(By.cssSelector(pendingRowCss(listingId) + " .approve-btn")));
        return new AdminPage(driver);
    }

    public AdminPage reject(long listingId) {
        clickAndWaitForNewPage(driver.findElement(By.cssSelector(pendingRowCss(listingId) + " .reject-btn")));
        return new AdminPage(driver);
    }

    /** İlanın "Tüm ilanlar" tablosundaki durum kodu. */
    public String statusOf(long listingId) {
        return driver.findElement(By.cssSelector(
                "#all-listings tr[data-listing-id='" + listingId + "'] [data-status]")).getDomAttribute("data-status");
    }

    public boolean listsInAll(long listingId) {
        return isPresent(By.cssSelector("#all-listings tr[data-listing-id='" + listingId + "']"));
    }

    private static By pendingRow(long listingId) {
        return By.cssSelector(pendingRowCss(listingId));
    }

    private static String pendingRowCss(long listingId) {
        return "#pending-listings tr[data-listing-id='" + listingId + "']";
    }
}
