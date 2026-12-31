package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import org.enoch.common.type.Ship;
import org.enoch.snark.db.entity.TargetEntity;
import org.enoch.snark.instance.model.technology.Building;
import org.enoch.snark.instance.model.technology.Defense;
import org.enoch.snark.instance.si.module.consumer.gi.MessageReader;
import org.enoch.snark.instance.si.module.consumer.gi.MessageLink;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

final class PlaywrightMessageReader implements MessageReader {
    private final PlaywrightSession session;
    private final Page page;
    private final URI origin;

    PlaywrightMessageReader(PlaywrightSession session, Page page, String baseUrl) {
        this.session = Objects.requireNonNull(session, "session");
        this.page = Objects.requireNonNull(page, "page");
        this.origin = URI.create(baseUrl);
        if (origin.getHost() == null || (!"http".equalsIgnoreCase(origin.getScheme())
                && !"https".equalsIgnoreCase(origin.getScheme()))) {
            throw new IllegalArgumentException("Invalid game server URL");
        }
    }

    @Override
    public List<String> links() {
        requirePage();
        URI current = requireOrigin(URI.create(page.url()));
        Locator links = page.locator("a[href*='messageId=']");
        links.first().waitFor(new Locator.WaitForOptions().setTimeout(15_000));
        int count = links.count();
        if (count == 0) throw new IllegalStateException("Message links disappeared during loading");
        List<String> result = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String href = links.nth(i).getAttribute("href");
            if (href == null || href.isBlank()) throw new IllegalStateException("Message link is missing");
            result.add(requireOrigin(current.resolve(href)).toString());
        }
        if (links.count() != count) throw new IllegalStateException("Message list changed during reading");
        return result;
    }

    @Override
    public Report read(String link) {
        requirePage();
        URI destination = requireOrigin(URI.create(link));
        page.navigate(destination.toString());
        URI loaded = requireOrigin(URI.create(page.url()));
        if (MessageLink.messageId(destination.toString()) != MessageLink.messageId(loaded.toString())) {
            throw new IllegalStateException("Loaded report does not match the requested message");
        }
        page.locator(".msg_title").first().waitFor(new Locator.WaitForOptions().setTimeout(15_000));
        page.locator(".researchSection").first().waitFor(new Locator.WaitForOptions().setTimeout(15_000));
        String html = page.content();
        URI snapshotUrl = requireOrigin(URI.create(page.url()));
        if (MessageLink.messageId(destination.toString()) != MessageLink.messageId(snapshotUrl.toString())) {
            throw new IllegalStateException("Message changed during report reading");
        }
        return new Report(html, parse(html));
    }

    private TargetEntity parse(String html) {
        if (html == null || html.isBlank()) throw new IllegalStateException("Spy report is empty");
        Document document = Jsoup.parse(html);
        Element title = document.selectFirst(".msg_title");
        if (title == null || title.text().isBlank()) throw new IllegalStateException("Spy report title is missing");
        String[] parts = title.text().trim().split("\\s+");
        String coordinate = parts[parts.length - 1];
        if (!coordinate.matches("\\[\\d+:\\d+:\\d+]")) {
            throw new IllegalStateException("Spy report coordinate is invalid");
        }
        String titleText = title.text().toLowerCase(Locale.ROOT);
        String type;
        if (titleText.contains("lanet")) type = "p";
        else if (titleText.contains("moon") || titleText.contains("księżyc")) type = "m";
        else throw new IllegalStateException("Spy report target type is unknown");
        TargetEntity target = new TargetEntity(type + coordinate);
        Element resources = document.selectFirst(".resourceLootInfo");
        if (document.selectFirst(".researchSection") == null || resources == null) {
            throw new IllegalStateException("Spy report is incomplete");
        }
        Elements resourceIcons = resources.select("resource-icon");
        if (resourceIcons.size() < 6) throw new IllegalStateException("Spy report resources are incomplete");
        target.metal = value(resourceIcons.get(0));
        target.crystal = value(resourceIcons.get(1));
        target.deuterium = value(resourceIcons.get(2));
        target.energy = value(resourceIcons.get(5));
        for (String section : List.of("fleetSection", "defenseSection", "buildingsSection")) {
            if (document.selectFirst("." + section) == null) {
                throw new IllegalStateException("Spy report section is missing: " + section);
            }
        }
        Elements fleet = document.select(".fleetSection technology-icon");
        for (Ship ship : Ship.values()) {
            Element icon = withAttribute(fleet, ship.name());
            if (icon != null) target.put(ship, value(icon));
        }
        target.calculateShips();
        Elements defense = document.select(".defenseSection technology-icon");
        for (Defense item : Defense.values()) {
            Element icon = withAttribute(defense, item.name());
            if (icon != null) target.put(item, value(icon));
        }
        target.calculateDefense();
        Elements buildings = document.select(".buildingsSection technology-icon");
        for (Building item : Building.baseBuildings()) {
            Element icon = withAttribute(buildings, item.name());
            if (icon != null) target.put(item, value(icon));
        }
        target.lastSpiedOn = LocalDateTime.now();
        return target;
    }

    private static Element withAttribute(Elements icons, String name) {
        String attribute = name.toLowerCase(Locale.ROOT);
        return icons.stream().filter(icon -> icon.hasAttr(attribute)).findFirst().orElse(null);
    }

    private static long value(Element icon) {
        String description = icon.attr("aria-description").trim();
        String[] parts = description.split("\\s+");
        String number = parts[parts.length - 1];
        if (!number.matches("\\d+")) throw new IllegalStateException("Invalid spy report value");
        try {
            return Long.parseLong(number);
        } catch (NumberFormatException exception) {
            throw new IllegalStateException("Invalid spy report value", exception);
        }
    }

    private void requirePage() {
        if (session.context() != page.context() || page.isClosed()) {
            throw new IllegalStateException("Game page is unavailable for this session");
        }
    }

    private URI requireOrigin(URI uri) {
        if (uri.getHost() == null || uri.getUserInfo() != null
                || !origin.getScheme().equalsIgnoreCase(uri.getScheme())
                || !origin.getHost().equalsIgnoreCase(uri.getHost())
                || port(origin) != port(uri)) {
            throw new IllegalStateException("Message link is outside the game server origin");
        }
        return uri;
    }

    private static int port(URI uri) {
        return uri.getPort() >= 0 ? uri.getPort() : ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80);
    }
}
