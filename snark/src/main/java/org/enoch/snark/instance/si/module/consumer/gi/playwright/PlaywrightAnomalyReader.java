package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Page;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyReader;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyStatus;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.net.URI;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PlaywrightAnomalyReader implements AnomalyReader {
    private static final Pattern COUNTS = Pattern.compile("^[^\\d-]*(\\d+)\\s*/\\s*(\\d+)\\s*$");
    private final PlaywrightSession session;
    private final Page page;

    PlaywrightAnomalyReader(PlaywrightSession session, Page page) {
        this.session = Objects.requireNonNull(session, "session");
        this.page = Objects.requireNonNull(page, "page");
    }

    @Override
    public AnomalyStatus readStatus(ColonyEntity source) {
        if (session.context() != page.context() || page.isClosed()) {
            throw new IllegalStateException("Game page is unavailable for this session");
        }
        page.locator("#orionMission .missionLimit").waitFor();
        return parse(page.content(), source);
    }

    @Override
    public void requireUndispatchedMission(ColonyEntity source, String missionId, Planet target) {
        if (session.context() != page.context() || page.isClosed()) {
            throw new IllegalStateException("Game page is unavailable for this session");
        }
        page.locator("#orionMission .missionLimit").waitFor();
        validateUndispatchedMission(page.content(), source, missionId, target);
    }

    static void validateUndispatchedMission(String html, ColonyEntity source, String missionId, Planet target) {
        if (html == null || html.isBlank() || missionId == null || !missionId.matches("\\d+") || target == null) {
            throw new IllegalStateException("Anomaly mission identity or page is missing");
        }
        Document document = Jsoup.parse(html);
        requireSource(document, source);
        Elements missions = document.select("#orionMission .anomalyMission[data-space-object-id=" + missionId + "]");
        if (missions.size() != 1) throw new IllegalStateException("Anomaly mission is missing or ambiguous");
        Element mission = missions.first();
        Elements coords = mission.select(".nodeCoords");
        Elements segments = mission.select(".missionRoute .ownSegment");
        Elements buttons = mission.select("button.primaryAction[data-ipi-hint=ipiOrionSendFleet]");
        String expected = target.galaxy + ":" + target.system + ":" + target.position;
        if (coords.size() != 1 || !coords.first().text().replaceAll("\\s+", "").equals(expected)
                || segments.size() != 1 || !segments.first().hasClass("empty")
                || !segments.first().select(".fleetIcon").isEmpty()
                || buttons.size() != 1 || buttons.first().hasAttr("disabled")
                || buttons.first().parents().stream()
                .anyMatch(parent -> parent.tagName().equals("gradient-button") && parent.hasAttr("disabled"))) {
            throw new IllegalStateException("Anomaly mission is not confirmed ready for fleet dispatch");
        }
    }

    static AnomalyStatus parse(String html, ColonyEntity source) {
        if (html == null || html.isBlank() || source == null || source.cp == null) {
            throw new IllegalStateException("Anomaly page or source colony is missing");
        }
        Document document = Jsoup.parse(html);
        requireSource(document, source);
        Elements limits = document.select("#orionMission .missionLimit");
        if (limits.size() != 1) {
            throw new IllegalStateException("Anomaly mission limit is missing or ambiguous");
        }
        Matcher matcher = COUNTS.matcher(limits.first().ownText().trim());
        if (!matcher.matches()) {
            throw new IllegalStateException("Invalid anomaly mission limit");
        }
        try {
            return new AnomalyStatus(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)));
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("Invalid anomaly mission limit", exception);
        }
    }

    static void requireSource(Document document, ColonyEntity source) {
        if (source == null || source.cp == null) {
            throw new IllegalStateException("Anomaly source colony is missing");
        }
        Elements active = document.select("#planetList a.planetlink.active, #planetList a.moonlink.active");
        if (active.size() != 1 || !hasSource(active.first(), source.cp)) {
            throw new IllegalStateException("Anomaly page does not show the requested source colony");
        }
    }

    private static boolean hasSource(Element link, int sourceCp) {
        try {
            String query = URI.create(link.attr("href")).getRawQuery();
            if (query == null) return false;
            int matches = 0;
            for (String part : query.split("&")) {
                if (part.startsWith("cp=")) {
                    if (!part.equals("cp=" + sourceCp)) return false;
                    matches++;
                }
            }
            return matches == 1;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
