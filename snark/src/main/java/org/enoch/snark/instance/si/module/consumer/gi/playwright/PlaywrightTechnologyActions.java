package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.WaitForSelectorState;
import org.enoch.common.type.Ship;
import org.enoch.common.type.Technology;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.model.technology.Defense;
import org.enoch.snark.instance.model.to.Resources;
import org.enoch.snark.instance.si.module.building.BuildRequirements;
import org.enoch.snark.instance.si.module.consumer.gi.TechnologyActions;

import java.util.Objects;

final class PlaywrightTechnologyActions implements TechnologyActions {
    private final PlaywrightSession session;
    private final Page gamePage;

    PlaywrightTechnologyActions(PlaywrightSession session, Page gamePage) {
        this.session = Objects.requireNonNull(session, "session");
        this.gamePage = Objects.requireNonNull(gamePage, "gamePage");
    }

    private void requirePage() {
        session.requireActiveCommand();
        if (session.context() != gamePage.context() || gamePage.isClosed()) {
            throw new IllegalStateException("Game page is unavailable for this session");
        }
    }

    @Override
    public boolean upgradeBuilding(BuildRequirements requirements) {
        requirePage();
        Technology technology = requirements.request.technology;
        Locator building = gamePage.locator("#technologies").locator("." + technology.name()).first();
        building.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.VISIBLE));
        boolean usesAmount = technology instanceof Ship || technology instanceof Defense;
        long currentLevel = currentLevel(building, usesAmount);
        if (currentLevel >= requirements.request.level) {
            return true;
        }
        if (usesAmount) {
            building.click();
            gamePage.locator("#build_amount").fill(requirements.request.level.toString());
            Locator upgrade = gamePage.locator(".upgrade").first();
            session.markActionAttempted("technology upgrade");
            upgrade.click();
            return true;
        }
        Locator upgrades = building.locator(".upgrade");
        if (upgrades.count() == 0) {
            return false;
        }
        session.markActionAttempted("technology upgrade");
        upgrades.first().click();
        return true;
    }

    private long currentLevel(Locator building, boolean usesAmount) {
        Locator levels = building.locator(".level");
        if (levels.count() == 0) {
            if (usesAmount && building.locator(".amount").count() > 0) {
                return 0L;
            }
            throw new IllegalStateException("Technology level is missing");
        }
        Locator level = levels.first();
        try {
            return Long.parseLong(level.innerText());
        } catch (NumberFormatException exception) {
            return Long.parseLong(level.getAttribute("data-value"));
        }
    }

    @Override
    public Resources findTechnologyCosts(String technologyName) {
        requirePage();
        gamePage.locator("#technologies").locator("." + technologyName).first().click();
        Locator costs = gamePage.locator(".costs").first();
        costs.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.VISIBLE));
        return new Resources(cost(costs, "metal"), cost(costs, "crystal"), cost(costs, "deuterium"));
    }

    private long cost(Locator costs, String name) {
        Locator resource = costs.locator("." + name);
        return resource.count() == 0 ? 0L : Long.parseLong(resource.first().getAttribute("data-value"));
    }

    @Override
    public Long updateQueue(ColonyEntity colony, String queueType) {
        requirePage();
        return session.gameState(gamePage).updateQueue(colony, queueType);
    }
}
