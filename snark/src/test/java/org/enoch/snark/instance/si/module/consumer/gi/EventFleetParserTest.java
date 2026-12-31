package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.instance.model.to.EventFleet;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.instance.model.types.FleetDirectionType;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class EventFleetParserTest {
    @Test
    void parsesHostileReturningFleetAndOptionalFields() {
        BrowserNode row = mock(BrowserNode.class);
        BrowserNode countdown = node(row, "countDown", "00:12:00");
        when(countdown.findAllClass("hostile")).thenReturn(List.of(mock(BrowserNode.class)));
        node(row, "arrivalTime", "23:59:59");
        BrowserNode mission = node(row, "missionFleet", "");
        BrowserNode tooltip = mock(BrowserNode.class);
        when(mission.findAllClass("tooltipHTML")).thenReturn(List.of(tooltip));
        when(tooltip.attribute("data-tooltip-title")).thenReturn("Transport (R)");
        BrowserNode origin = node(row, "originFleet", "");
        BrowserNode figure = mock(BrowserNode.class);
        when(origin.findAllTag("figure")).thenReturn(List.of(figure));
        when(figure.attribute("class")).thenReturn("moon");
        node(row, "destFleet", "");
        node(row, "coordsOrigin", "[1:2:3]");
        node(row, "destCoords", "[1:2:4]");
        node(row, "detailsFleet", "12");
        BrowserNode probe = mock(BrowserNode.class);
        when(probe.text()).thenReturn("3");
        when(row.findAllClass("sendProbe")).thenReturn(List.of(probe));
        BrowserNode player = mock(BrowserNode.class);
        when(player.attribute("href")).thenReturn("/player");
        when(row.findAllClass("sendMail")).thenReturn(List.of(mock(BrowserNode.class), player));

        EventFleet event = EventFleetParser.parse(row);

        assertThat(event.isHostile).isTrue();
        assertThat(event.mission).isEqualTo(Mission.TRANSPORT);
        assertThat(event.iconMovement).isEqualTo(FleetDirectionType.BACK);
        assertThat(event.originFleet).isEqualTo(ColonyType.MOON);
        assertThat(event.destFleet).isEqualTo(ColonyType.UNKNOWN);
        assertThat(event.arrivalTime).isNotNull();
        assertThat(event.coordsOrigin).isEqualTo("[1:2:3]");
        assertThat(event.destCoords).isEqualTo("[1:2:4]");
        assertThat(event.detailsFleet).isEqualTo("12");
        assertThat(event.sendProbe).isEqualTo("3");
        assertThat(event.sendMail).isEqualTo("/player");
    }

    @Test
    void skipsRowsWithEmptyCountdown() {
        BrowserNode row = mock(BrowserNode.class);
        node(row, "countDown", "");
        assertThat(EventFleetParser.parse(row)).isNull();
    }

    private BrowserNode node(BrowserNode parent, String className, String text) {
        BrowserNode node = mock(BrowserNode.class);
        when(parent.findClass(className)).thenReturn(node);
        when(node.text()).thenReturn(text);
        return node;
    }
}
