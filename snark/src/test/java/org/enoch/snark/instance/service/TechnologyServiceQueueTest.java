package org.enoch.snark.instance.service;

import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.common.type.Ship;
import org.enoch.snark.instance.model.technology.Building;
import org.enoch.snark.instance.model.technology.Defense;
import org.enoch.snark.instance.model.technology.LFBuilding;
import org.enoch.snark.instance.model.technology.Research;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class TechnologyServiceQueueTest {
    @Test
    void identifiesTheQueueForEachTechnology() {
        assertThat(TechnologyService.queueName(Building.metalMine)).isEqualTo(TechnologyService.BUILDING);
        assertThat(TechnologyService.queueName(Research.energyTechnology)).isEqualTo(TechnologyService.RESEARCH);
        assertThat(TechnologyService.queueName(LFBuilding.lifeformTech11101))
                .isEqualTo(TechnologyService.LIFE_FORM_BUILDINGS);
        assertThat(TechnologyService.queueName(Ship.transporterSmall)).isEqualTo(TechnologyService.SHIPYARD);
        assertThat(TechnologyService.queueName(Defense.rocketLauncher)).isEqualTo(TechnologyService.SHIPYARD);
    }

    @Test
    void onlyActiveBuildingQueuesBlockOtherTechnologies() throws Exception {
        var constructor = TechnologyService.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        TechnologyService service = constructor.newInstance();
        ColonyEntity colony = new ColonyEntity();

        service.update(colony, TechnologyService.BUILDING, LocalDateTime.now().plusMinutes(1),
                Building.researchLaboratory);
        assertThat(service.isBlocked(colony, Research.energyTechnology)).isTrue();
        service.clean(colony, TechnologyService.BUILDING);
        assertThat(service.isBlocked(colony, Research.energyTechnology)).isFalse();

        service.update(colony, TechnologyService.BUILDING, LocalDateTime.now().minusMinutes(1),
                Building.researchLaboratory);
        assertThat(service.isBlocked(colony, Research.energyTechnology)).isFalse();
        service.update(colony, TechnologyService.BUILDING, LocalDateTime.now().plusMinutes(1),
                Building.roboticsFactory);
        assertThat(service.isBlocked(colony, LFBuilding.lifeformTech11101)).isTrue();
        service.update(colony, TechnologyService.BUILDING, LocalDateTime.now().minusMinutes(1),
                Building.roboticsFactory);
        assertThat(service.isBlocked(colony, LFBuilding.lifeformTech11101)).isFalse();
    }
}
