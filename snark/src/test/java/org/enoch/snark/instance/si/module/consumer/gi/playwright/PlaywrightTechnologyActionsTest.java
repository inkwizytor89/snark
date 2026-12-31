package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.enoch.common.type.Ship;
import org.enoch.snark.instance.model.technology.Building;
import org.enoch.snark.instance.model.to.Resources;
import org.enoch.snark.instance.si.module.building.BuildRequest;
import org.enoch.snark.instance.si.module.building.BuildRequirements;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionAttempt;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PlaywrightTechnologyActionsTest {
    private final BrowserContext context = mock(BrowserContext.class);
    private final Page game = mock(Page.class);
    private final PlaywrightSession session = new PlaywrightSession(
            mock(Playwright.class), mock(Browser.class), context, mock(Page.class));
    private final Locator technologies = mock(Locator.class);
    private final Locator matches = mock(Locator.class);
    private final Locator building = mock(Locator.class);
    private final Locator levels = mock(Locator.class);
    private final Locator level = mock(Locator.class);
    private BrowserActionSession actions;

    @BeforeEach
    void setUp() {
        when(game.context()).thenReturn(context);
        when(game.locator("#technologies")).thenReturn(technologies);
        when(technologies.locator(anyString())).thenReturn(matches);
        when(matches.first()).thenReturn(building);
        when(building.locator(".level")).thenReturn(levels);
        when(levels.count()).thenReturn(1);
        when(levels.first()).thenReturn(level);
        when(level.innerText()).thenReturn("1");
        actions = session.gameActions(game, "http://127.0.0.1/game");
    }

    private BuildRequirements requirements(org.enoch.common.type.Technology technology, long requested) {
        BuildRequirements result = mock(BuildRequirements.class);
        result.request = new BuildRequest(technology, requested);
        return result;
    }

    @Test
    void refusesActionWithoutCommandAndRejectsNestedCommands() {
        assertThatThrownBy(actions::technologies).isInstanceOf(IllegalStateException.class);
        actions.beginCommand();
        assertThatThrownBy(actions::beginCommand).isInstanceOf(IllegalStateException.class);
        actions.endCommand();
        assertThatThrownBy(actions::endCommand).isInstanceOf(IllegalStateException.class);
        verify(game, never()).locator("#technologies");
    }

    @Test
    void recordsAttemptBeforeUpgradeClickAndRetainsFailure() {
        BrowserActionAttempt attempt = actions.beginCommand();
        Locator upgrades = mock(Locator.class);
        Locator upgrade = mock(Locator.class);
        when(building.locator(".upgrade")).thenReturn(upgrades);
        when(upgrades.count()).thenReturn(1);
        when(upgrades.first()).thenReturn(upgrade);
        doAnswer(invocation -> {
            assertThat(attempt.wasAttempted()).isTrue();
            throw new IllegalStateException("click failed");
        }).when(upgrade).click();

        assertThatThrownBy(() -> actions.technologies().upgradeBuilding(requirements(Building.metalMine, 2)))
                .hasMessage("click failed");
        assertThat(attempt.action()).isEqualTo("technology upgrade");
        actions.endCommand();
        assertThat(attempt.wasAttempted()).isTrue();
    }

    @Test
    void skipsAlreadyCompletedAndUnavailableUpgradesWithoutAttempt() {
        BrowserActionAttempt attempt = actions.beginCommand();
        assertThat(actions.technologies().upgradeBuilding(requirements(Building.metalMine, 1))).isTrue();
        Locator upgrades = mock(Locator.class);
        when(building.locator(".upgrade")).thenReturn(upgrades);
        assertThat(actions.technologies().upgradeBuilding(requirements(Building.metalMine, 2))).isFalse();
        assertThat(attempt.wasAttempted()).isFalse();
        actions.endCommand();
    }

    @Test
    void sendsShipAmountBeforeMarkingAndClickingUpgrade() {
        BrowserActionAttempt attempt = actions.beginCommand();
        Locator amount = mock(Locator.class);
        Locator upgradeMatches = mock(Locator.class);
        Locator upgrade = mock(Locator.class);
        when(game.locator("#build_amount")).thenReturn(amount);
        when(game.locator(".upgrade")).thenReturn(upgradeMatches);
        when(upgradeMatches.first()).thenReturn(upgrade);
        doAnswer(invocation -> {
            assertThat(attempt.wasAttempted()).isTrue();
            return null;
        }).when(upgrade).click();

        assertThat(actions.technologies().upgradeBuilding(requirements(Ship.transporterSmall, 5))).isTrue();
        var order = inOrder(building, amount, upgrade);
        order.verify(building).waitFor(any());
        order.verify(building).click();
        order.verify(amount).fill("5");
        order.verify(upgrade).click();
        actions.endCommand();
    }

    @Test
    void acceptsShipAmountWhenNoLevelExistsButRejectsMissingBuildingLevel() {
        BrowserActionAttempt attempt = actions.beginCommand();
        when(levels.count()).thenReturn(0);
        Locator amounts = mock(Locator.class);
        when(building.locator(".amount")).thenReturn(amounts);
        when(amounts.count()).thenReturn(1);
        Locator input = mock(Locator.class);
        Locator upgrades = mock(Locator.class);
        when(game.locator("#build_amount")).thenReturn(input);
        when(game.locator(".upgrade")).thenReturn(upgrades);
        when(upgrades.first()).thenReturn(mock(Locator.class));

        assertThat(actions.technologies().upgradeBuilding(requirements(Ship.transporterSmall, 5))).isTrue();
        assertThat(attempt.wasAttempted()).isTrue();
        actions.endCommand();

        BrowserActionAttempt next = actions.beginCommand();
        assertThatThrownBy(() -> actions.technologies().upgradeBuilding(requirements(Building.metalMine, 5)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("level is missing");
        assertThat(next.wasAttempted()).isFalse();
        actions.endCommand();
    }

    @Test
    void readsCostsWithoutMarkingAction() {
        BrowserActionAttempt attempt = actions.beginCommand();
        Locator costsMatches = mock(Locator.class);
        Locator costs = mock(Locator.class);
        Locator metalMatches = mock(Locator.class);
        Locator metal = mock(Locator.class);
        Locator missing = mock(Locator.class);
        when(game.locator(".costs")).thenReturn(costsMatches);
        when(costsMatches.first()).thenReturn(costs);
        when(costs.locator(".metal")).thenReturn(metalMatches);
        when(metalMatches.count()).thenReturn(1);
        when(metalMatches.first()).thenReturn(metal);
        when(metal.getAttribute("data-value")).thenReturn("900");
        when(costs.locator(".crystal")).thenReturn(missing);
        when(costs.locator(".deuterium")).thenReturn(missing);

        Resources result = actions.technologies().findTechnologyCosts("metalMine");
        assertThat(result.metal).isEqualTo(900L);
        assertThat(result.crystal).isZero();
        assertThat(result.deuterium).isZero();
        assertThat(attempt.wasAttempted()).isFalse();
        actions.endCommand();
    }
}
