package org.enoch.snark.instance.si.module.consumer.gi;

import io.github.bonigarcia.wdm.WebDriverManager;
import lombok.Getter;
import lombok.Setter;
import org.enoch.snark.common.SleepUtil;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.PlayerEntity;
import org.enoch.snark.exception.GIException;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.openqa.selenium.*;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class Wd {

    public static final String TECHNOLOGIES = "technologies";

    @Getter
    public ChromeDriver webDriver;

    @Getter
    @Setter
    private String url;

    @Getter
    @Setter
    private String hash;

    @Getter
    @Setter
    private String serverName;

    private BrowserActionAttempt commandAttempt;

    public BrowserActionAttempt beginCommand() {
        if (commandAttempt != null) {
            throw new IllegalStateException("A browser command is already running");
        }
        commandAttempt = new BrowserActionAttempt();
        return commandAttempt;
    }

    public void endCommand() {
        commandAttempt = null;
    }

    public void markActionAttempted(String action) {
        if (commandAttempt == null) {
            throw new IllegalStateException("Browser action attempted outside a command");
        }
        commandAttempt.mark(action);
    }


    public Wd(String pathToDriver) {
        if(!new File(pathToDriver).exists()) System.err.println("Missing file for driver "+pathToDriver);
        System.setProperty("webdriver.chrome.driver", pathToDriver);
        setupDriver();
    }

    public GIUrl url() {
        return new GIUrl(this);
    }

    public void reopenWebDriver(String startUrl) {
        requireDriverAlive();
        ArrayList<String> tabs = new ArrayList<>(webDriver.getWindowHandles());
        webDriver.switchTo().window(tabs.get(0));
        closeOldsTabs();
        webDriver.get(startUrl);
    }

    public boolean isDriverAlive() {
        if (webDriver == null) {
            return false;
        }
        try {
            return !webDriver.getWindowHandles().isEmpty();
        } catch (WebDriverException e) {
            return false;
        }
    }

    public void requireDriverAlive() {
        if (!isDriverAlive()) {
            throw new BrowserWindowUnavailableException("ChromeDriver has no available browser window");
        }
    }

    public boolean hasWindow(String windowHandle) {
        if (windowHandle == null || !isDriverAlive()) {
            return false;
        }
        try {
            return webDriver.getWindowHandles().contains(windowHandle);
        } catch (WebDriverException e) {
            return false;
        }
    }

    public void requireWindow(String windowHandle) {
        if (!hasWindow(windowHandle)) {
            throw new BrowserWindowUnavailableException("The active game browser window is no longer available");
        }
    }

    private void setupDriver() {
        WebDriverManager.chromedriver().setup();
        ChromeOptions options = new ChromeOptions();
        options.addArguments("start-maximized"); // open Browser in maximized mode
//        options.addArguments("disable-infobars"); // disabling infobars
        options.addArguments("--disable-search-engine-choice-screen");

        options.setExperimentalOption(
                "excludeSwitches",
                List.of("enable-automation")
        );

        webDriver = new ChromeDriver(options);
        webDriver.manage().window().maximize();
    }

    public void closeOldsTabs() {
        String currentWindow = webDriver.getWindowHandle();

        for (String window : webDriver.getWindowHandles()) {
            if (!window.equals(currentWindow)) {
                webDriver.switchTo().window(window);
                webDriver.close();
            }
        }

        webDriver.switchTo().window(currentWindow);
    }

    public void addCookie(String key, String value) {
        if(value != null)
            webDriver.manage().addCookie(new Cookie(key, value,".gameforge.com", "/", null));
    }

    public void closeWebDriver() {
        ChromeDriver currentDriver = webDriver;
        webDriver = null;
        if (currentDriver == null) {
            System.out.println("[SHUTDOWN][WEBDRIVER] No active ChromeDriver to close");
            return;
        }
        long startedAt = System.nanoTime();
        System.out.println("[SHUTDOWN][WEBDRIVER] Calling ChromeDriver.quit()");
        try {
            currentDriver.quit();
            System.out.println("[SHUTDOWN][WEBDRIVER] ChromeDriver.quit() completed in "
                    + java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt) + " ms");
        } catch (RuntimeException e) {
            System.err.println("[SHUTDOWN][WEBDRIVER] ChromeDriver.quit() failed after "
                    + java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
                    + " ms: " + e.getMessage());
            e.printStackTrace(System.err);
            throw e;
        }
    }

    public WebElement findElement(String tag, String attribute, String value, String unacceptable) {
        WebElement element = findByXPath("//" + tag + "[@" + attribute + "='" + value + "']");
        for (int i = 1; i <= 10; i++) {
             element = findByXPath("//" + tag + "[@" + attribute + "='" + value + "']");
             if(!unacceptable.equals(element.getText())) {
                 break;
             }
            SleepUtil.pause(i);
        }
        if(unacceptable.equals(element.getText())) {
            throw new GIException(GIException.NOT_FOUND, "//"+tag+"[@" + attribute + "='"+value+"']",
                    "Found " + element.getText() + " but unacceptable was "+ unacceptable);
        }
        return element;
    }

    public WebElement findElement(String tag, String attribute, String value) {
        return findByXPath("//"+tag+"[@" + attribute + "='"+value+"']");
    }

    private WebElement findByXPath(String using) {
        List<WebElement> elements = webDriver.findElements(By.xpath(using));
        int i = 1;
        while(elements.isEmpty() && i <= 10) {
            SleepUtil.pause(i);
            i++;
            elements = webDriver.findElements(By.xpath(using));
        }

        if(elements.isEmpty()) {
            throw new GIException(GIException.NOT_FOUND, using, "No element " + using);
        } else if(elements.size() > 1) {
            throw new GIException(GIException.TOO_MANY, using, "No element " + using);
        }
        return elements.get(0);
    }

    public void updateResources(ColonyEntity colony) {
        new GameStateReader(new SeleniumNode(webDriver)).updateResources(colony);
    }

    public void updateDefence(ColonyEntity colony) {
        new GameStateReader(new SeleniumNode(webDriver)).updateDefence(colony);
    }

    public void updateFleet(ColonyEntity colony) {
        new GameStateReader(new SeleniumNode(webDriver)).updateFleet(colony);
    }

    public void updateLifeform(ColonyEntity colony) {
        new GameStateReader(new SeleniumNode(webDriver)).updateLifeform(colony);
    }

    public void updateFacilities(ColonyEntity colony) {
        new GameStateReader(new SeleniumNode(webDriver)).updateFacilities(colony);
    }

    public void updateResourcesProducers(ColonyEntity colony) {
        new GameStateReader(new SeleniumNode(webDriver)).updateResourcesProducers(colony);
    }

    public void updateResearch(PlayerEntity player) {
        new GameStateReader(new SeleniumNode(webDriver)).updateResearch(player);
    }


}
