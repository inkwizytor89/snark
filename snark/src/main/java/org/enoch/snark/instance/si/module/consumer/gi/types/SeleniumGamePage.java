package org.enoch.snark.instance.si.module.consumer.gi.types;

import org.enoch.snark.common.HashDecoder;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.PlayerEntity;
import org.enoch.snark.instance.si.module.consumer.gi.TechnologyGIR;
import org.enoch.snark.instance.si.module.consumer.gi.Wd;
import org.openqa.selenium.By;

import java.util.Objects;

final class SeleniumGamePage implements GamePage {
    private final Wd wd;

    SeleniumGamePage(Wd wd) {
        this.wd = Objects.requireNonNull(wd, "wd");
    }

    @Override
    public String baseUrl() {
        return wd.getUrl() != null ? wd.getUrl() : HashDecoder.parseLink(wd.getHash());
    }

    @Override
    public void navigate(String url) {
        wd.getWebDriver().get(url);
    }

    @Override
    public String fleetSlots() {
        return wd.getWebDriver().findElement(By.id("slots")).getText();
    }

    @Override
    public void updateResources(ColonyEntity colony) {
        wd.updateResources(colony);
    }

    @Override
    public void updateResourcesProducers(ColonyEntity colony) {
        wd.updateResourcesProducers(colony);
    }

    @Override
    public void updateFacilities(ColonyEntity colony) {
        wd.updateFacilities(colony);
    }

    @Override
    public void updateLifeform(ColonyEntity colony) {
        wd.updateLifeform(colony);
    }

    @Override
    public void updateFleet(ColonyEntity colony) {
        wd.updateFleet(colony);
    }

    @Override
    public void updateDefence(ColonyEntity colony) {
        wd.updateDefence(colony);
    }

    @Override
    public void updateResearch(PlayerEntity player) {
        wd.updateResearch(player);
    }

    @Override
    public void updateQueue(ColonyEntity colony, String queueType) {
        new TechnologyGIR(wd).updateQueue(colony, queueType);
    }
}
