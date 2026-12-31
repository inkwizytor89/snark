package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.WaitForSelectorState;
import org.enoch.snark.instance.model.to.EventFleet;
import org.enoch.snark.instance.si.module.consumer.gi.EventFleetParser;
import org.enoch.snark.instance.si.module.consumer.gi.EventFleetReader;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

final class PlaywrightEventFleetReader implements EventFleetReader {
    private static final double TIMEOUT_MILLIS = 15_000;
    private final PlaywrightSession session;
    private final Page gamePage;

    PlaywrightEventFleetReader(PlaywrightSession session, Page gamePage) {
        this.session = Objects.requireNonNull(session, "session");
        this.gamePage = Objects.requireNonNull(gamePage, "gamePage");
    }

    @Override
    public List<EventFleet> readEventFleet() {
        return withRows(rows -> {
            List<EventFleet> events = new ArrayList<>();
            int count = rows.count();
            if (count == 0) {
                throw new IllegalStateException("Fleet event rows disappeared during loading");
            }
            for (int i = 0; i < count; i++) {
                EventFleet event = EventFleetParser.parse(new PlaywrightNode(session, rows.nth(i)));
                if (event != null) events.add(event);
            }
            if (rows.count() != count) {
                throw new IllegalStateException("Fleet event list changed during reading");
            }
            return events;
        });
    }

    <T> T withRows(Function<Locator, T> operation) {
        if (session.context() != gamePage.context()) {
            throw new IllegalArgumentException("Game page does not belong to this session");
        }
        Locator toggle = gamePage.locator(".event_list").first();
        toggle.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.VISIBLE).setTimeout(TIMEOUT_MILLIS));
        Locator header = gamePage.locator("#eventHeader");
        if (header.isVisible()) {
            toggle.click();
        }
        toggle.click();
        T result;
        try {
            Locator content = gamePage.locator("#eventContent");
            content.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.VISIBLE).setTimeout(TIMEOUT_MILLIS));
            Locator rows = content.locator("tr");
            rows.first().waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.VISIBLE)
                    .setTimeout(TIMEOUT_MILLIS));
            result = operation.apply(rows);
        } catch (RuntimeException | Error failure) {
            try {
                toggle.click();
            } catch (RuntimeException | Error closeFailure) {
                if (failure != closeFailure) failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
        toggle.click();
        return result;
    }
}
