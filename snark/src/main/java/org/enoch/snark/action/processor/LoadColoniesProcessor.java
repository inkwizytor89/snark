package org.enoch.snark.action.processor;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.enoch.snark.action.command.LoadColoniesCommand;
import org.enoch.snark.action.command.OpenPageCommand;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.db.repository.FleetRepository;
import org.enoch.snark.expression.ExpressionService;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.module.consumer.gi.BaseGameInfoGIR;
import org.enoch.snark.instance.si.module.consumer.gi.ColonyReader;
import org.enoch.snark.instance.model.action.DiffLists;
import org.enoch.snark.instance.si.module.consumer.gi.Wd;
import org.springframework.context.annotation.Scope;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

import static org.enoch.common.type.UrlComponent.DEFENSES;
import static org.enoch.common.type.UrlComponent.FACILITIES;
import static org.enoch.common.type.UrlComponent.FLEETDISPATCH;
import static org.enoch.common.type.UrlComponent.LFBUILDINGS;
import static org.enoch.common.type.UrlComponent.SUPPLIES;
import static org.enoch.snark.instance.model.types.ColonyType.PLANET;

@RequiredArgsConstructor
@Component
@Scope("prototype")
public class LoadColoniesProcessor {

    private final Core core;
    private final ColonyRepository colonyRepository;
    private final FleetRepository fleetRepository;
    private final ExpressionService expressionService;

    @Transactional
    public ExecutionIssue execute(Wd wd, LoadColoniesCommand command) {
        return execute(new BaseGameInfoGIR(wd), command);
    }

    @Transactional
    public ExecutionIssue execute(ColonyReader reader, LoadColoniesCommand command) {
        List<ColonyEntity> loaded;
        try {
            loaded = reader.loadPlanetList();
        } catch (RuntimeException e) {
            System.err.println(this + " with error " + e.getMessage());
            return ExecutionIssue.OTHER;
        }
        DiffLists<ColonyEntity> diff = new DiffLists<>(colonyRepository.findAll(), loaded);

        diff.added().forEach(colony -> {
            System.out.println(LoadColoniesProcessor.class.getSimpleName()+" add " + colony);
            colony.level = colony.formsLevel = 1L;
            colony.tags = colony.toString();
            Optional<ColonyEntity> cpmEntity = colonyRepository.findByCp(colony.cpm);
            cpmEntity.ifPresent(colonyEntity -> colonyEntity.cpm = colony.cp);
            colonyRepository.save(colony);
            AfterCommit.run(() -> {
                expressionService.invalidateAll();
                updateColony(colony);
            });
        });

        diff.removed().forEach(colony -> {
            System.out.println(LoadColoniesProcessor.class.getSimpleName()+" remove " + colony);
            fleetRepository.deleteBySource(colony);
            colonyRepository.delete(colony);
            AfterCommit.run(expressionService::invalidateAll);
        });

        if(Core.getLastVisited() == null) {
            ColonyEntity last = colonyRepository.findAll(Sort.by("updated")).getFirst();
            AfterCommit.run(() -> {
                if (Core.getLastVisited() == null) {
                    System.err.println("LoadColoniesProcessor setLastVisited=" + last);
                    Core.setLastVisited(last);
                }
            });
        }
        return ExecutionIssue.NO_ISSUE;
    }

    public void updateColony(ColonyEntity colony) {
        core.push(new OpenPageCommand(SUPPLIES, colony).sourceHash(this.getClass().getSimpleName()));
        core.push(new OpenPageCommand(FACILITIES, colony).sourceHash(this.getClass().getSimpleName()));
        if(colony.is(PLANET)) core.push(new OpenPageCommand(LFBUILDINGS, colony).sourceHash(this.getClass().getSimpleName()));
        core.push(new OpenPageCommand(FLEETDISPATCH, colony).sourceHash(this.getClass().getSimpleName()));
        core.push(new OpenPageCommand(DEFENSES, colony).sourceHash(this.getClass().getSimpleName()));
    }

    @Override
    public String toString() {
        return LoadColoniesProcessor.class.getSimpleName();
    }
}
