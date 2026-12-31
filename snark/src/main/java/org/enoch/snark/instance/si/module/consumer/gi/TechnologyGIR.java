package org.enoch.snark.instance.si.module.consumer.gi;


import org.enoch.snark.common.SleepUtil;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.model.technology.Defense;
import org.enoch.common.type.Ship;
import org.enoch.common.type.Technology;
import org.enoch.snark.instance.model.to.Resources;
import org.enoch.snark.instance.si.module.building.BuildRequirements;
import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;

import java.util.List;

import static org.enoch.snark.instance.si.module.consumer.gi.Wd.TECHNOLOGIES;

public class TechnologyGIR extends GraphicalInterfaceReader implements TechnologyActions {

    public TechnologyGIR(Wd wd) {
        super(wd);
    }

    public Long updateQueue(ColonyEntity colony, String queueType) {
        return new GameStateReader(new SeleniumNode(wd())).updateQueue(colony, queueType);
    }

    public boolean upgradeBuilding(BuildRequirements requirements) {
        WebElement technologies = wd().findElement(By.id(TECHNOLOGIES));
        WebElement buildingElement = technologies.findElement(By.className(requirements.request.technology.name()));
        Long buildingLevel = getLevel(technologies, requirements.request.technology.name());
        if(buildingLevel >= requirements.request.level) {
            return true;
        }
        Technology technology = requirements.request.technology;
        if(technology instanceof Ship || technology instanceof Defense) {
            buildingElement.click();
            SleepUtil.sleep();
            wd().findElement(By.id("build_amount")).sendKeys(requirements.request.level.toString());
            WebElement upgrade = wd().findElement(By.className("upgrade"));
            wd.markActionAttempted("technology upgrade");
            upgrade.click();
            return true;
        } else {
            List<WebElement> upgrades = buildingElement.findElements(By.className("upgrade"));
            if (upgrades.isEmpty()) {
                return false;
            }
            wd.markActionAttempted("technology upgrade");
            upgrades.get(0).click();
            return true;
        }
    }

    public Resources findTechnologyCosts(String technologyName) {
        WebElement technologies = wd().findElement(By.id(TECHNOLOGIES));
        WebElement buildingIcon = technologies.findElement(By.className(technologyName));
        buildingIcon.click();
        SleepUtil.sleep();
        WebElement costsWe = wd().findElement(By.className("costs"));
        return new Resources(
                getCost(costsWe, "metal"),
                getCost(costsWe, "crystal"),
                getCost(costsWe, "deuterium"));
    }

    private Long getCost(WebElement costsElement, String resourceName) {
        List<WebElement>resourceList = costsElement.findElements(By.className(resourceName));
        if(resourceList.isEmpty()) {
            return 0L;
        }
        WebElement resourceElement = resourceList.get(0);
        return Long.parseLong(resourceElement.getAttribute("data-value"));
    }

}
