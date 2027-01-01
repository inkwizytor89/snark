package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyStatus;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlaywrightAnomalyReaderTest {
    @Test
    void parsesLocalizedCountsAndExcludesTheIcon() {
        assertThat(PlaywrightAnomalyReader.parse(page("Misje anomalii: 0 / 4"), colony()))
                .isEqualTo(new AnomalyStatus(0, 4));
        assertThat(PlaywrightAnomalyReader.parse(page("Anomaly missions: 1 / 4"), colony()))
                .isEqualTo(new AnomalyStatus(1, 4));
        assertThat(PlaywrightAnomalyReader.parse(page("Missionen: 4 / 4"), colony()).hasFreeSlot())
                .isFalse();
    }

    @Test
    void rejectsMalformedAndMissingStatus() {
        for (String value : new String[]{"", "4", "-1 / 4", "5 / 4", "1 / -4",
                "1 / 999999999999999999999", "1 / 4 2 / 4"}) {
            assertThatThrownBy(() -> PlaywrightAnomalyReader.parse(page(value), colony()))
                    .as(value).isInstanceOf(IllegalStateException.class);
        }
        assertThatThrownBy(() -> PlaywrightAnomalyReader.parse("<div></div>", colony()))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> PlaywrightAnomalyReader.parse(
                page("0 / 4") + "<div id='orionMission'><span class='missionLimit'>0 / 4</span></div>",
                colony())).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsAnotherOrAmbiguousSelectedColony() {
        ColonyEntity other = new ColonyEntity();
        other.cp = 13;
        assertThatThrownBy(() -> PlaywrightAnomalyReader.parse(page("0 / 4"), other))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> PlaywrightAnomalyReader.parse(
                page("0 / 4").replace("</div><div id='orionMission'>",
                        "<a class='moonlink active' href='?cp=12'></a></div><div id='orionMission'>"), colony()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void verifiesTheExactMissionHasNoFleetBeforeDispatch() {
        String html = missionPage();
        PlaywrightAnomalyReader.validateUndispatchedMission(html, colony(), "42", new Planet(4, 155, 15));
        for (String invalid : new String[]{
                html.replace("ownSegment empty", "ownSegment"),
                html.replace("ownSegment empty", "ownSegment empty'><span class='fleetIcon'></span><div class='"),
                html.replace("ipiOrionSendFleet", "differentAction"),
                html.replace("<gradient-button>", "<gradient-button disabled>"),
                html.replace("4:155:15", "4:155:14"),
                html.replace("data-space-object-id='42'", "data-space-object-id='43'")
        }) {
            assertThatThrownBy(() -> PlaywrightAnomalyReader.validateUndispatchedMission(
                    invalid, colony(), "42", new Planet(4, 155, 15)))
                    .as(invalid).isInstanceOf(IllegalStateException.class);
        }
    }

    private static String missionPage() {
        return "<div id='planetList'><a class='planetlink active' href='?cp=12'></a></div>"
                + "<div id='orionMission'><span class='missionLimit'>1 / 4</span>"
                + "<div class='anomalyMission' data-space-object-id='42'>"
                + "<div class='missionRoute'><div class='routeSegment ownSegment empty'></div></div>"
                + "<a class='nodeCoords'>4:155:15</a><gradient-button>"
                + "<button class='primaryAction' data-ipi-hint='ipiOrionSendFleet'></button>"
                + "</gradient-button></div></div>";
    }

    private static ColonyEntity colony() {
        ColonyEntity colony = new ColonyEntity();
        colony.cp = 12;
        return colony;
    }

    private static String page(String value) {
        return "<div id='planetList'><a class='planetlink active' href='?cp=12'></a></div>"
                + "<div id='orionMission'><span class='missionLimit'><span class='infoIcon'>i</span>"
                + value + "</span></div>";
    }
}
