package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.ElementHandle;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import org.enoch.snark.action.command.SendCommand;
import org.enoch.snark.instance.model.to.EventFleet;
import org.enoch.snark.instance.si.module.consumer.gi.EventFleetParser;
import org.enoch.snark.instance.si.module.consumer.gi.FleetRecall;

import java.util.ArrayList;
import java.util.List;

final class PlaywrightFleetRecall implements FleetRecall {
    private final PlaywrightSession session;
    private final PlaywrightEventFleetReader events;
    private final Page gamePage;

    PlaywrightFleetRecall(PlaywrightSession session, PlaywrightEventFleetReader events, Page gamePage) {
        this.session = session;
        this.events = events;
        this.gamePage = gamePage;
    }

    @Override
    public boolean recall(SendCommand command) {
        session.requireActiveCommand();
        return events.withRows(rows -> {
            List<ElementHandle> buttons = new ArrayList<>();
            try {
                int count = rows.count();
                for (int i = 0; i < count; i++) {
                    Locator row = rows.nth(i);
                    EventFleet event = EventFleetParser.parse(new PlaywrightNode(session, row));
                    if (event != null && EventFleetParser.matches(event, command)) {
                        ElementHandle button = row.locator(".recallFleet").elementHandle();
                        if (button == null) throw new IllegalStateException("Fleet recall button is missing");
                        buttons.add(button);
                    }
                }
                if (rows.count() != count) throw new IllegalStateException("Fleet event list changed during reading");
                for (ElementHandle button : buttons) {
                    session.markActionAttempted("fleet recall");
                    button.click();
                    gamePage.locator("#errorBoxDecisionYes").click();
                }
            } catch (RuntimeException | Error failure) {
                for (ElementHandle button : buttons) {
                    try {
                        button.dispose();
                    } catch (RuntimeException | Error cleanup) {
                        if (cleanup != failure) failure.addSuppressed(cleanup);
                    }
                }
                throw failure;
            }
            buttons.forEach(ElementHandle::dispose);
            return true;
        });
    }
}
