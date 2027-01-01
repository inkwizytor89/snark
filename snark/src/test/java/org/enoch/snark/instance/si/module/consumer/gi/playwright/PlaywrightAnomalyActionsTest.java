package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.model.to.Planet;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlaywrightAnomalyActionsTest {
    @Test
    void validatesScannerResponseBeforeUsingItsResultCards() {
        ObjectMapper mapper = new ObjectMapper();
        var result = mapper.createObjectNode().put("returnAjaxList",
                "<div class='scannerResultCard'><button class='discoverButton' "
                        + "onclick='scanner.discoverAnomaly(this, 42)'></button></div>");
        assertThat(PlaywrightAnomalyActions.scanButtons(result))
                .containsExactly("scanner.discoverAnomaly(this, 42)");
        result.put("returnAjaxList", "<span class='noAnomaliesAvailable'>Empty</span>");
        assertThat(PlaywrightAnomalyActions.scanButtons(result)).isEmpty();
        for (String invalid : new String[]{"", "<div>Loading</div>",
                "<div class='scannerResultCard'><button class='discoverButton'></button></div>",
                "<div class='scannerResultCard'><button class='discoverButton' onclick='a()'></button>"
                        + "<button class='discoverButton' onclick='b()'></button></div>"}) {
            result.put("returnAjaxList", invalid);
            assertThatThrownBy(() -> PlaywrightAnomalyActions.scanButtons(result))
                    .as(invalid).isInstanceOf(IllegalStateException.class);
        }
        result.remove("returnAjaxList");
        assertThatThrownBy(() -> PlaywrightAnomalyActions.scanButtons(result))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("no result list");
        result.put("returnAjaxList", 123);
        assertThatThrownBy(() -> PlaywrightAnomalyActions.scanButtons(result))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void identifiesNewMissionAmongExistingMissions() {
        String old = mission("41", "2:4:5") + mission("40", "3:6:7");
        Set<String> before = PlaywrightAnomalyActions.missionIds(page(old), source());
        var result = PlaywrightAnomalyActions.newMission(page(old + mission("42", "4:155:15")), source(), before);
        assertThat(result.missionId()).isEqualTo("42");
        assertThat(result.target()).isEqualTo(new Planet(4, 155, 15));
    }

    @Test
    void refusesMissingAmbiguousChangedOrInvalidMissions() {
        Set<String> before = Set.of("41");
        String old = mission("41", "2:4:5");
        for (String content : new String[]{old, "", old + mission("42", "1:2:3") + mission("43", "1:2:4"),
                old + mission("42", "4:155:99"), old + mission("42", "bad"),
                old + mission("41", "1:2:3")}) {
            assertThatThrownBy(() -> PlaywrightAnomalyActions.newMission(page(content), source(), before))
                    .as(content).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void requiresTheRequestedSourceAndACompleteMissionsPage() {
        ColonyEntity other = source();
        other.cp = 13;
        assertThatThrownBy(() -> PlaywrightAnomalyActions.missionIds(page(""), other))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> PlaywrightAnomalyActions.missionIds("<div></div>", source()))
                .isInstanceOf(IllegalStateException.class);
    }

    private static ColonyEntity source() {
        ColonyEntity source = new ColonyEntity();
        source.cp = 12;
        return source;
    }

    private static String page(String missions) {
        return "<div id='planetList'><a class='planetlink active' href='?cp=12'></a></div>"
                + "<div id='orionMission'><span class='missionLimit'>0 / 4</span>"
                + missions + "</div>";
    }

    private static String mission(String id, String coordinates) {
        return "<div class='anomalyMission' data-space-object-id='" + id + "'>"
                + "<a class='nodeCoords'>" + coordinates + "</a></div>";
    }
}
