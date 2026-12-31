package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.springframework.stereotype.Component;
import org.enoch.snark.instance.WorkerLifecycle;

import java.util.List;
import java.util.Map;

@Component
public class PlaywrightSessionFactory {
    public PlaywrightGameSession createGameSession(boolean headless, WorkerLifecycle lifecycle) {
        PlaywrightSession session = create(headless);
        try {
            return new PlaywrightGameSession(session, lifecycle);
        } catch (RuntimeException | Error failure) {
            PlaywrightSession.closeResources(failure, session::close);
            throw failure;
        }
    }

    PlaywrightSession create(boolean headless) {
        Playwright playwright = Playwright.create(new Playwright.CreateOptions()
                .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
        Browser browser = null;
        BrowserContext context = null;
        try {
            BrowserType.LaunchOptions launchOptions = new BrowserType.LaunchOptions().setHeadless(headless);
            Browser.NewContextOptions contextOptions = new Browser.NewContextOptions();
            if (!headless) {
                launchOptions.setArgs(List.of("--start-maximized"));
                contextOptions.setViewportSize(null);
            }
            browser = playwright.chromium().launch(launchOptions);
            context = browser.newContext(contextOptions);
            Page page = context.newPage();
            return new PlaywrightSession(playwright, browser, context, page);
        } catch (RuntimeException | Error failure) {
            BrowserContext contextToClose = context;
            Browser browserToClose = browser;
            PlaywrightSession.closeResources(failure,
                    () -> { if (contextToClose != null) contextToClose.close(); },
                    () -> { if (browserToClose != null) browserToClose.close(); },
                    playwright::close);
            throw failure;
        }
    }
}
