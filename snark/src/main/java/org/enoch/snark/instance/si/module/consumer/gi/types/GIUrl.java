package org.enoch.snark.instance.si.module.consumer.gi.types;

import org.enoch.common.type.UrlComponent;

import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.PlayerEntity;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.service.TechnologyService;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.model.to.SystemView;
import org.enoch.snark.instance.model.types.ColonyType;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.enoch.snark.instance.si.module.consumer.gi.types.UrlBuilder.*;
import static org.enoch.common.type.UrlComponent.*;
import static org.enoch.snark.instance.si.module.consumer.gi.types.UrlPage.HIGHSCORE;

public class GIUrl {

    private static final Pattern FLEET_STATUS_PATTERN =
            Pattern.compile("\\D+(\\d+)\\D+(\\d+)\\D+(\\d+)\\D+(\\d+)");
    private final GamePage page;

    public GIUrl(GamePage page) {
        this.page = Objects.requireNonNull(page, "page");
    }

    private void openUrl(String url) {
        page.navigate(url);
    }

    public void openMessages() {
        openUrl(new UrlBuilder(baseUrl(), MESSAGES).get());
    }

    public void openHighScore(String site) {
        openUrl(new UrlBuilder(baseUrl(), HIGHSCORE).param(SITE_PARAM, site).get());
    }

    public void openOrion(ColonyEntity source, OrionTab tab) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(tab, "tab");
        if (source.cp == null) {
            throw new IllegalArgumentException("Orion source colony has no cp");
        }
        openUrl(new UrlBuilder(baseUrl(), ORION)
                .param(CP_PARAM, source.cp)
                .param(TAB_PARAM, tab.name().toLowerCase(java.util.Locale.ROOT))
                .get());
    }

    public enum OrionTab {
        MISSIONS, SCANNER
    }

    public ColonyEntity openSendFleetView(ColonyEntity source, Planet target, Mission mission) {
        openUrl(new UrlBuilder(baseUrl(), FLEETDISPATCH)
                .param(CP_PARAM, source.cp)
                .param(GALAXY_PARAM, target.galaxy)
                .param(SYSTEM_PARAM, target.system)
                .param(POSITION_PARAM, target.position)
                .param(TYPE_PARAM, mission == Mission.ANOMALY ? "4" : generateTargetType(target.type))
                .param(MISSION_PARAM, mission.getValue())
                .get());

        updateColony(source);
        loadFleetStatus();
        page.updateFleet(source);
        return source;
    }

    public ColonyEntity openGalaxy(SystemView systemView, ColonyEntity colony) {
        if(colony == null) {
            colony = Core.getLastVisited();
        }
        openUrl(new UrlBuilder(baseUrl(), GALAXY)
                .param(GALAXY_PARAM, systemView.galaxy)
                .param(SYSTEM_PARAM, systemView.system)
                .param(CP_PARAM, colony.cp)
                .get());

        Core.setLastVisited(colony);
        updateColony(colony);
        return colony;
    }

    public void openResearch(PlayerEntity mainPlayer) {
        openUrl(new UrlBuilder(baseUrl(), RESEARCH).get());

        page.updateResearch(mainPlayer);
        page.updateQueue(null, TechnologyService.RESEARCH);
        mainPlayer.updated = LocalDateTime.now();
    }

    public ColonyEntity openComponent(UrlComponent component, ColonyEntity colony) {
        return openComponent(component, colony, false);
    }

    public ColonyEntity openComponent(UrlComponent component, ColonyEntity colony, boolean debug) {
        if(colony == null) {
            colony = Core.getLastVisited();
        }
        if(colony == null)
            System.err.println("yyyyyyyyyy");
        String url = new UrlBuilder(baseUrl(), component).param(CP_PARAM, colony.cp).get();
        openUrl(url);
        if(debug) System.err.println("GET URL: "+url);
        Core.setLastVisited(colony);

        updateColony(colony);
        if (SUPPLIES.equals(component)) {
            page.updateResourcesProducers(colony);
            page.updateQueue(colony, TechnologyService.BUILDING);
            page.updateQueue(colony, TechnologyService.SHIPYARD);
        } else if (FACILITIES.equals(component)) {
            page.updateFacilities(colony);
            page.updateQueue(colony, TechnologyService.BUILDING);
        } else if (LFBUILDINGS.equals(component)) {
            page.updateLifeform(colony);
            page.updateQueue(colony, TechnologyService.LIFE_FORM_BUILDINGS);
        } else if (FLEETDISPATCH.equals(component)) {
            loadFleetStatus();
            page.updateFleet(colony);
        } else if (SHIPYARD.equals(component)) {
            page.updateFleet(colony);
        } else if (DEFENSES.equals(component)) {
            page.updateDefence(colony);
            page.updateQueue(colony, TechnologyService.SHIPYARD);
        }
        return colony;
    }

    private String generateTargetType(ColonyType type) {
        switch (type) {
            case MOON: return "3";
            case DEBRIS: return "2";
            default: return "1";
        }
    }

    public void loadFleetStatus() {
        String slots = page.fleetSlots();
        if (slots == null) {
            throw new IllegalStateException("Fleet slot counts are missing");
        }
        Matcher matcher = FLEET_STATUS_PATTERN.matcher(slots);
        if (!matcher.find()) {
            throw new IllegalStateException("Fleet slot counts are invalid");
        }
        int fleetCount;
        int fleetMax;
        int expeditionCount;
        int expeditionMax;
        try {
            fleetCount = Integer.parseInt(matcher.group(1));
            fleetMax = Integer.parseInt(matcher.group(2));
            expeditionCount = Integer.parseInt(matcher.group(3));
            expeditionMax = Integer.parseInt(matcher.group(4));
        } catch (NumberFormatException exception) {
            throw new IllegalStateException("Fleet slot counts are outside the supported range", exception);
        }
        Navigator.setFleetCount(fleetCount);
        Navigator.setFleetMax(fleetMax);
        Navigator.setExpeditionCount(expeditionCount);
        Navigator.setExpeditionMax(expeditionMax);
    }

    private void updateColony(ColonyEntity colony) {
        page.updateResources(colony);
        colony.updated = LocalDateTime.now();
    }

    private String baseUrl() {
        return page.baseUrl();
    }
}
