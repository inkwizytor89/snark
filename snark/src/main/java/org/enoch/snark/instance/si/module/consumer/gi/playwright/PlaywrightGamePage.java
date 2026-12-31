package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Page;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.PlayerEntity;
import org.enoch.snark.instance.si.module.consumer.gi.GameStateReader;
import org.enoch.snark.instance.si.module.consumer.gi.types.GamePage;

import java.util.Objects;

final class PlaywrightGamePage implements GamePage {
    private final PlaywrightSession session;
    private final Page gamePage;
    private final String baseUrl;

    PlaywrightGamePage(PlaywrightSession session, Page gamePage, String baseUrl) {
        this.session = Objects.requireNonNull(session, "session");
        this.gamePage = Objects.requireNonNull(gamePage, "gamePage");
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("Game server URL is missing");
        }
        this.baseUrl = baseUrl;
        requirePage();
    }

    private Page requirePage() {
        if (session.context() != gamePage.context()) {
            throw new IllegalArgumentException("Game page does not belong to this session");
        }
        if (gamePage.isClosed()) {
            throw new IllegalStateException("Game page is closed");
        }
        return gamePage;
    }

    private GameStateReader reader() {
        return session.gameState(requirePage());
    }

    @Override
    public String baseUrl() {
        requirePage();
        return baseUrl;
    }

    @Override
    public void navigate(String url) {
        requirePage().navigate(url);
    }

    @Override
    public String fleetSlots() {
        return requirePage().locator("#slots").innerText();
    }

    @Override
    public void updateResources(ColonyEntity colony) {
        reader().updateResources(colony);
    }

    @Override
    public void updateResourcesProducers(ColonyEntity colony) {
        reader().updateResourcesProducers(colony);
    }

    @Override
    public void updateFacilities(ColonyEntity colony) {
        reader().updateFacilities(colony);
    }

    @Override
    public void updateLifeform(ColonyEntity colony) {
        reader().updateLifeform(colony);
    }

    @Override
    public void updateFleet(ColonyEntity colony) {
        reader().updateFleet(colony);
    }

    @Override
    public void updateDefence(ColonyEntity colony) {
        reader().updateDefence(colony);
    }

    @Override
    public void updateResearch(PlayerEntity player) {
        reader().updateResearch(player);
    }

    @Override
    public void updateQueue(ColonyEntity colony, String queueType) {
        reader().updateQueue(colony, queueType);
    }
}
