package org.enoch.snark.instance.si.module.update;

import lombok.RequiredArgsConstructor;
import org.enoch.common.config.ThreadDefinition;
import org.enoch.snark.action.command.*;
import org.enoch.common.time.Duration;
import org.enoch.snark.db.repository.ConfigRepository;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.instance.model.to.FleetMovement;
import org.enoch.snark.instance.service.MessageService;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.QueueRunType;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.model.to.EventFleet;
import org.enoch.snark.instance.si.module.AbstractThread;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import static org.enoch.snark.instance.model.types.FleetDirectionType.THERE;
import static org.enoch.common.type.UrlComponent.FLEETDISPATCH;

/**
 * See {@code doc/domain/thread/update.md} for the thread's behavior and configuration.
 */
@RequiredArgsConstructor
public class UpdateThread extends AbstractThread {

    public static final String threadType = "update";
    public static final String REFRESH = "refresh";
    public static final String CHECK_SPY_REPORTS_DURATION = "check_spy_reports_duration";
    public static final String EMPIRE_LOAD_DURATION = "empire_load_duration";
    private static final String EMPIRE_LOAD_COMMAND = "update_EmpireLoadCommand";

    private final ColonyRepository colonyRepository;
    private final ConfigRepository configRepository;

    private final Duration refresh = new Duration("12M");
    private UpdateDefinition config;

    private Navigator navigator;
    private List<EventFleet> events;
    private LocalDateTime lastEmpireLoad = LocalDateTime.now();

    @Override
    protected void onStart() {
        super.onStart();
        config = new UpdateDefinition();
        config.update(configRepository.findByThread_Module_NameAndThread_Name(
                threadEntity.module.name, "main"));
        config.update(threadEntity.configs);
        navigator = Navigator.getInstance();
        lastEmpireLoad = LocalDateTime.now();
    }

    @Override
    protected void onStep() {
        refresh.update(config.getRefresh());
        List<FleetMovement> pulled = Navigator.getInstance().pollExpired();
        updateColonies(pulled);

        if(isNavigatorExpired()) {
            updateState();
        }
        events = navigator.getEventFleetList();

        java.time.Duration duration = new Duration(config.getCheckSpyReportsDuration()).getValue();
        if(MessageService.getInstance().shouldTrigger(duration) && !alreadyWaiting(CHECK_SPY_REPORTS_DURATION)) {
            pushCommand(CHECK_SPY_REPORTS_DURATION, new ReadMessageCommand());
        }

        java.time.Duration empireDuration = new Duration(config.getEmpireLoadDuration()).getValue();
        LocalDateTime now = LocalDateTime.now();
        if (!now.isBefore(lastEmpireLoad.plus(empireDuration)) && !alreadyWaiting(EMPIRE_LOAD_COMMAND)) {
            refreshCommand(EMPIRE_LOAD_COMMAND, new EmpireLoadCommand().setRunType(QueueRunType.MAJOR));
            lastEmpireLoad = now;
        }

        if (events == null) return;
        markSpecialFleets();
    }

    @Override
    public ThreadDefinition threadConfiguration(String thread, String module) {
        return config.threadConfiguration(threadEntity.name, threadEntity.module.name);
    }

    private void updateColonies(List<FleetMovement> movements) {
        movements.stream()
                .filter(FleetMovement::haveImpactOnColony)
                .map(movement -> THERE.equals(movement.getDirection()) ? movement.getTo() : movement.getFrom())
                .collect(Collectors.toSet())
                .stream().map(colonyRepository::byPlanet)
                .filter(Objects::nonNull)
                .forEach(colony -> pushCommand(new OpenPageCommand(FLEETDISPATCH, colony).sourceHash(this.getClass().getSimpleName())));
    }

    private boolean isNavigatorExpired() {
        return  (Core.isSomethingAttacking && Navigator.getInstance().isExpiredAfter(new Duration("2M"))) ||
         navigator.isExpiredAfter(refresh);
    }

    public void updateState() {
        refreshCommand(new LoadColoniesCommand()
                .hash(threadType +"_LoadColoniesCommand")
                .setRunType(QueueRunType.MAJOR));
        refreshCommand(new UpdateFleetEventsCommand()
                .hash(threadType +"_UpdateFleetEventsCommand")
                .setRunType(QueueRunType.MAJOR));
    }

    private void markSpecialFleets() {
//        CacheEntryDAO cacheEntryDAO = CacheEntryDAO.getInstance();
//        markMainFleet();

//        ColonyEntity probeSwarmColony = ProbeSwarmFinder.find();
//        cacheEntryDAO.setValue(PROBE_SWAM, probeSwarmColony != null ? probeSwarmColony.toString() : null);
    }

//    private void markMainFleet() {
//        ShipsMap noProbe = new ShipsMap();
//        noProbe.put(Ship.espionageProbe, 0L);
//
//        List<Long> fleetCounts = ColonyDAO.getInstance().fetchAll().stream()
//                .map(colony -> colony.getShipsMap().reduce(noProbe).count())
//                .collect(Collectors.toList());
//        events.stream()
//                .filter(eventFleet -> !eventFleet.detailsFleet.trim().isEmpty())
//                .map(event -> NumberUtil.toLong(event.detailsFleet))
//                .collect(Collectors.toCollection(() -> fleetCounts));
//        OptionalLong max = fleetCounts.stream().mapToLong(value -> value).max();
//        if(max.isPresent()) {
//            return;
//        }
//    }
}
