package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.common.DateUtil;
import org.enoch.snark.action.command.SendCommand;
import org.enoch.snark.instance.model.to.EventFleet;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.instance.model.types.FleetDirectionType;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;

import java.util.List;

public final class EventFleetParser {
    private EventFleetParser() {
    }

    public static boolean matches(EventFleet event, SendCommand command) {
        return FleetDirectionType.THERE.equals(event.iconMovement)
                && event.mission.equals(command.getMission())
                && event.getFrom().equals(command.getSource().toPlanet())
                && event.getTo().equals(command.getTarget().getPlanet());
    }

    public static EventFleet parse(BrowserNode row) {
        EventFleet event = new EventFleet();
        BrowserNode countDown = row.findClass("countDown");
        event.isHostile = !countDown.findAllClass("hostile").isEmpty();
        event.countDown = countDown.text();
        if (event.countDown.isEmpty()) return null;
        event.arrivalTime = DateUtil.parseStringTimeToDateTime(row.findClass("arrivalTime").text());
        BrowserNode mission = row.findClass("missionFleet");
        List<BrowserNode> tooltips = mission.findAllClass("tooltipHTML");
        String missionText = (tooltips.isEmpty() ? mission.findClass("tooltip") : tooltips.getFirst())
                .attribute("data-tooltip-title");
        event.mission = Mission.convert(missionText);
        event.originFleet = colonyType(row.findClass("originFleet"));
        event.coordsOrigin = row.findClass("coordsOrigin").text();
        event.detailsFleet = row.findClass("detailsFleet").text();
        event.iconMovement = missionText.contains("(R)") ? FleetDirectionType.BACK : FleetDirectionType.THERE;
        event.destFleet = colonyType(row.findClass("destFleet"));
        event.destCoords = row.findClass("destCoords").text();
        List<BrowserNode> probes = row.findAllClass("sendProbe");
        if (!probes.isEmpty()) event.sendProbe = probes.getFirst().text();
        List<BrowserNode> players = row.findAllClass("sendMail");
        event.sendMail = players.size() > 1 ? players.get(1).attribute("href") : "";
        return event;
    }

    private static ColonyType colonyType(BrowserNode element) {
        List<BrowserNode> figures = element.findAllTag("figure");
        if (figures.isEmpty()) return ColonyType.UNKNOWN;
        return figures.getFirst().attribute("class").contains("moon") ? ColonyType.MOON : ColonyType.PLANET;
    }
}
