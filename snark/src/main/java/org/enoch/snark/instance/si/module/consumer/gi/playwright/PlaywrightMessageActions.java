package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import org.enoch.snark.instance.si.module.consumer.gi.MessageActions;

import java.util.Objects;

final class PlaywrightMessageActions implements MessageActions {
    private final PlaywrightSession session;
    private final Page gamePage;

    PlaywrightMessageActions(PlaywrightSession session, Page gamePage) {
        this.session = Objects.requireNonNull(session, "session");
        this.gamePage = Objects.requireNonNull(gamePage, "gamePage");
    }

    @Override
    public void send(String href, String message) {
        session.requireActiveCommand();
        if (session.context() != gamePage.context() || gamePage.isClosed()) {
            throw new IllegalStateException("Game page is unavailable for this session");
        }
        gamePage.navigate(href);
        gamePage.locator("textarea[name='text']").fill(message);
        Locator send = gamePage.locator("a[class='btn_blue fright send_new_msg']");
        session.markActionAttempted("send message");
        send.click();
    }
}
