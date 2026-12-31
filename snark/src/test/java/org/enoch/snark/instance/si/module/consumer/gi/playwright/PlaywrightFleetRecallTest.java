package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.ElementHandle;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.enoch.snark.action.command.SendCommand;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.TargetEntity;
import org.enoch.snark.instance.model.to.EventFleet;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.model.to.PlanetData;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.instance.model.types.FleetDirectionType;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionAttempt;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionSession;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserNode;
import org.enoch.snark.instance.si.module.consumer.gi.EventFleetParser;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PlaywrightFleetRecallTest {
    @Test
    void recallsMatchingFleetAndMarksAttemptBeforeClick() {
        BrowserContext context = mock(BrowserContext.class);
        Page page = mock(Page.class);
        when(page.context()).thenReturn(context);
        PlaywrightSession session = new PlaywrightSession(mock(Playwright.class), mock(Browser.class), context, page);
        BrowserActionSession actions = session.gameActions(page, "https://example.invalid");
        BrowserActionAttempt attempt = actions.beginCommand();

        Locator toggles = mock(Locator.class);
        Locator toggle = mock(Locator.class);
        Locator content = mock(Locator.class);
        Locator rows = mock(Locator.class);
        Locator row = mock(Locator.class);
        Locator buttonLocator = mock(Locator.class);
        ElementHandle button = mock(ElementHandle.class);
        Locator confirm = mock(Locator.class);
        when(page.locator(".event_list")).thenReturn(toggles);
        when(toggles.first()).thenReturn(toggle);
        when(page.locator("#eventHeader")).thenReturn(mock(Locator.class));
        when(page.locator("#eventContent")).thenReturn(content);
        when(content.locator("tr")).thenReturn(rows);
        when(rows.first()).thenReturn(row);
        when(rows.nth(0)).thenReturn(row);
        when(rows.count()).thenReturn(1);
        when(row.locator(".recallFleet")).thenReturn(buttonLocator);
        when(buttonLocator.elementHandle()).thenReturn(button);
        when(page.locator("#errorBoxDecisionYes")).thenReturn(confirm);

        SendCommand command = mock(SendCommand.class);
        ColonyEntity source = mock(ColonyEntity.class);
        when(source.toPlanet()).thenReturn(new Planet(1, 2, 3));
        when(command.getSource()).thenReturn(source);
        when(command.getTarget()).thenReturn(new PlanetData(new TargetEntity(new Planet(1, 2, 4))));
        when(command.getMission()).thenReturn(Mission.TRANSPORT);
        EventFleet event = new EventFleet();
        event.iconMovement = FleetDirectionType.THERE;
        event.mission = Mission.TRANSPORT;
        event.coordsOrigin = "[1:2:3]";
        event.originFleet = ColonyType.PLANET;
        event.destCoords = "[1:2:4]";
        event.destFleet = ColonyType.PLANET;
        doAnswer(invocation -> {
            assertThat(attempt.wasAttempted()).isTrue();
            return null;
        }).when(button).click();

        try (MockedStatic<EventFleetParser> parser = mockStatic(EventFleetParser.class)) {
            parser.when(() -> EventFleetParser.parse(any(BrowserNode.class))).thenReturn(event);
            parser.when(() -> EventFleetParser.matches(any(), any())).thenCallRealMethod();
            assertThat(actions.recalls().recall(command)).isTrue();
        }
        var order = inOrder(toggle, button, confirm);
        order.verify(toggle).click();
        order.verify(button).click();
        order.verify(confirm).click();
        order.verify(toggle).click();
        verify(button).dispose();
        actions.endCommand();
    }
}
