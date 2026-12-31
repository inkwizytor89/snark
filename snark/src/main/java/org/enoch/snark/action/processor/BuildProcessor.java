package org.enoch.snark.action.processor;

import lombok.RequiredArgsConstructor;
import org.enoch.snark.action.command.AbstractCommand;
import org.enoch.snark.action.command.BuildCommand;
import org.enoch.snark.action.command.OpenPageCommand;
import org.enoch.snark.action.command.UpdateResearchCommand;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.db.repository.PlayerRepository;
import org.enoch.snark.instance.model.technology.Research;
import org.enoch.common.type.Technology;
import org.enoch.snark.instance.si.module.consumer.gi.Wd;
import org.enoch.snark.instance.si.module.consumer.gi.TechnologyGIR;
import org.enoch.snark.instance.si.module.consumer.gi.TechnologyActions;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.enoch.snark.instance.model.to.Resources;
import org.enoch.snark.instance.service.TechnologyService;
import org.enoch.snark.instance.si.module.building.BuildRequest;
import org.enoch.snark.instance.si.module.building.BuildRequirements;
import org.enoch.snark.instance.si.module.building.BuildingCost;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import static org.enoch.snark.action.command.status.ExecutionIssue.NO_ISSUE;
import static org.enoch.snark.instance.si.QueueRunType.REFRESH_ACTION;

@RequiredArgsConstructor
@Component
@Scope("prototype")
public class BuildProcessor {

    private final ColonyRepository colonyRepository;
    private final PlayerRepository playerRepository;

    public ExecutionIssue execute(Wd wd, BuildCommand command) {
        return execute(wd.url(), new TechnologyGIR(wd), command);
    }

    public ExecutionIssue execute(GIUrl url, TechnologyActions gir, BuildCommand command) {
        BuildRequirements requirements = command.requirements;

        Technology technology = command.requirements.request.technology;
        ColonyEntity colony = command.colony;
        if(technology instanceof Research) {
            url.openResearch(playerRepository.mainPlayer());
        } else {
            colony = url.openComponent(technology.getPage(), command.colony);
            colonyRepository.save(colony);
        }

        if(isBuildQueueBlockedForBuildRequest(colony, requirements.request)) return NO_ISSUE;

        boolean isUpgraded = gir.upgradeBuilding(requirements);
        if(isUpgraded) {
            refreshAfterBuild(url, gir, command, requirements);
            return NO_ISSUE;
        }
        if(requirements.isResourceUnknown()) {
            Resources costs = gir.findTechnologyCosts(requirements.request.technology.name());
            BuildingCost.getInstance().put(requirements.request, costs);

//            String masterHref = Instance.getGlobalMainConfigMap().getConfig(MASTER, StringUtils.EMPTY);
//            if (masterHref != null && !masterHref.isEmpty()) {
//                new SendMessageToPlayerCommand(masterHref, "Master poprosze " + costs + " na " + colony).push();
//            }
        }
        return NO_ISSUE;
    }

    private void refreshAfterBuild(GIUrl url, TechnologyActions gir,
                                   BuildCommand command, BuildRequirements requirements) {
        Technology technology = requirements.request.technology;
        boolean research = technology instanceof Research;
        if (research) {
            url.openResearch(playerRepository.mainPlayer());
        } else {
            colonyRepository.save(url.openComponent(technology.getPage(), command.colony));
        }
        Long seconds = gir.updateQueue(research ? null : command.colony, TechnologyService.queueName(technology));
        if (seconds != null) {
            AbstractCommand refresh = research
                    ? new UpdateResearchCommand().setRunType(REFRESH_ACTION)
                    : new OpenPageCommand(technology.getPage(), command.colony)
                            .sourceHash(this.getClass().getSimpleName());
            command.setNext(refresh, seconds);
        }
    }

    private boolean isBuildQueueBlockedForBuildRequest(ColonyEntity colony, BuildRequest buildRequest) {
        return TechnologyService.getInstance().isBlocked(colony, buildRequest.technology);
    }
}
