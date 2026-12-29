package com.ilanguard.e2e;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.extension.AfterTestExecutionCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.openqa.selenium.OutputType;
import org.openqa.selenium.TakesScreenshot;
import org.openqa.selenium.WebDriver;

/**
 * Başarısız olan Selenium testinde, tarayıcı kapanmadan önce ekran görüntüsünü ve sayfanın HTML'ini
 * {@code target/e2e-screenshots} altına kaydeder. Pipeline bu klasörü artifact olarak yükler;
 * böylece hata, tarayıcının o an ne gösterdiğine bakılarak incelenebilir.
 */
class ScreenshotOnFailure implements AfterTestExecutionCallback {

    static final Path DIRECTORY = Path.of("target", "e2e-screenshots");

    @Override
    public void afterTestExecution(ExtensionContext context) {
        if (context.getExecutionException().isEmpty()) {
            return;
        }
        if (!(context.getRequiredTestInstance() instanceof E2ETestBase test) || test.driver() == null) {
            return;
        }
        WebDriver driver = test.driver();
        String name = context.getRequiredTestClass().getSimpleName() + "." + context.getRequiredTestMethod().getName();
        try {
            Files.createDirectories(DIRECTORY);
            Path screenshot = DIRECTORY.resolve(name + ".png");
            Files.write(screenshot, ((TakesScreenshot) driver).getScreenshotAs(OutputType.BYTES));
            Files.writeString(DIRECTORY.resolve(name + ".html"),
                    "<!-- " + driver.getCurrentUrl() + " -->\n" + driver.getPageSource(), StandardCharsets.UTF_8);
            System.err.println("[E2E] Test başarısız; ekran görüntüsü: " + screenshot.toAbsolutePath());
        } catch (IOException | RuntimeException e) {
            // Ekran görüntüsü alınamaması testin asıl hatasını gölgelememeli.
            System.err.println("[E2E] Ekran görüntüsü alınamadı: " + e);
        }
    }
}
