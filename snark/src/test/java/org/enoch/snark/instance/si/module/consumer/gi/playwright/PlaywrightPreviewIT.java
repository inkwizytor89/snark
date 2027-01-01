package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Page;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.enoch.common.type.UrlComponent;
import org.enoch.snark.action.command.OpenPageCommand;
import org.enoch.snark.action.command.BuildCommand;
import org.enoch.snark.action.command.FleetSendCommand;
import org.enoch.snark.action.command.GalaxyAnalyzeCommand;
import org.enoch.snark.action.command.ReadMessageCommand;
import org.enoch.snark.action.command.RecallCommand;
import org.enoch.snark.action.command.SendMessageToPlayerCommand;
import org.enoch.snark.action.command.UpdateFleetEventsCommand;
import org.enoch.snark.action.command.UpdateResearchCommand;
import org.enoch.snark.action.processor.*;
import org.enoch.snark.common.HashDecoder;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.ConfigEntity;
import org.enoch.snark.db.entity.FleetEntity;
import org.enoch.snark.db.entity.MessageEntity;
import org.enoch.snark.db.entity.ModuleEntity;
import org.enoch.snark.db.entity.PlayerEntity;
import org.enoch.snark.db.entity.TargetEntity;
import org.enoch.snark.db.entity.ThreadEntity;
import org.enoch.snark.db.repository.CacheEntryRepository;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.db.repository.ConfigRepository;
import org.enoch.snark.db.repository.FleetRepository;
import org.enoch.snark.db.repository.GalaxyRepository;
import org.enoch.snark.db.repository.MessageRepository;
import org.enoch.snark.db.repository.PlayerRepository;
import org.enoch.snark.db.repository.TargetRepository;
import org.enoch.snark.db.repository.ThreadRepository;
import org.enoch.snark.expression.ExpressionService;
import org.enoch.snark.instance.WorkerLifecycle;
import org.enoch.snark.instance.model.technology.Building;
import org.enoch.snark.instance.model.technology.Research;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.model.to.PlanetData;
import org.enoch.snark.instance.model.to.ShipsMap;
import org.enoch.snark.instance.model.to.SystemView;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.instance.service.ConditionChecker;
import org.enoch.snark.instance.service.MessageService;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.service.ShipService;
import org.enoch.snark.instance.si.CommandDeque;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.ThreadManager;
import org.enoch.snark.instance.si.module.building.BuildRequest;
import org.enoch.snark.instance.si.module.building.BuildRequirements;
import org.enoch.snark.instance.si.module.DatabaseThreadTypeRegistry;
import org.enoch.snark.instance.si.module.ThreadBeanFactory;
import org.enoch.snark.instance.si.module.consumer.ConsumerThread;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserReadSession;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enoch.snark.action.command.status.ExecutionStatus.SUCCESS;
import static org.enoch.snark.instance.si.QueueRunType.CRITICAL;
import static org.enoch.snark.instance.si.module.consumer.gi.types.Mission.TRANSPORT;
import static org.mockito.Mockito.*;

class PlaywrightPreviewIT {
    @Test
    void signsInOpensGameAndReadsColonyThroughProcessors() throws IOException {
        requireNetworkIsolation();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", PlaywrightPreviewIT::serve);
        server.start();
        ColonyEntity previous = Core.getLastVisited();
        try (PlaywrightSession session = new PlaywrightSessionFactory().create(true);
             var navigators = mockStatic(Navigator.class);
             var messageServices = mockStatic(MessageService.class)) {
            Navigator navigator = mock(Navigator.class);
            navigators.when(Navigator::getInstance).thenReturn(navigator);
            navigators.when(Navigator::isFleetFreeSlot).thenReturn(true);
            MessageService messageService = mock(MessageService.class);
            messageServices.when(MessageService::getInstance).thenReturn(messageService);
            String origin = "http://127.0.0.1:" + server.getAddress().getPort();
            URI lobbyUrl = URI.create(origin + "/lobby/");
            URI accountsUrl = URI.create(origin + "/lobby/accounts");
            URI signInUrl = URI.create(origin + "/sign-in");
            URI gameUrl = URI.create(origin + "/game");
            WorkerLifecycle lifecycle = mock(WorkerLifecycle.class);
            PlaywrightGameSession gameSession = new PlaywrightGameSession(session, lifecycle, lobbyUrl, accountsUrl, signInUrl);
            PlaywrightSessionFactory factory = mock(PlaywrightSessionFactory.class);
            when(factory.createGameSession(true, lifecycle)).thenReturn(gameSession);
            ConfigRepository configs = mock(ConfigRepository.class);
            when(configs.findByThread_Module_NameAndThread_Name("fixture", "main")).thenReturn(List.of());
            ColonyRepository colonies = mock(ColonyRepository.class);
            List<ColonyEntity> saved = new ArrayList<>();
            when(colonies.findAll()).thenAnswer(invocation -> List.copyOf(saved));
            when(colonies.findAll(any(Sort.class))).thenAnswer(invocation -> List.copyOf(saved));
            when(colonies.save(any(ColonyEntity.class))).thenAnswer(invocation -> {
                ColonyEntity colony = invocation.getArgument(0);
                if (!saved.contains(colony)) saved.add(colony);
                return colony;
            });
            Core core = mock(Core.class);
            ExpressionService expressions = mock(ExpressionService.class);
            PlayerRepository players = mock(PlayerRepository.class);
            PlayerEntity player = new PlayerEntity();
            when(players.mainPlayer()).thenReturn(player);
            when(players.save(any(PlayerEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
            FleetRepository fleets = mock(FleetRepository.class);
            TargetRepository targets = mock(TargetRepository.class);
            when(targets.findByGalaxyAndSystem(1, 2)).thenReturn(new ArrayList<>());
            GalaxyRepository galaxies = mock(GalaxyRepository.class);
            MessageRepository messages = mock(MessageRepository.class);
            UpdateFleetEventsProcessor eventsProcessor = new UpdateFleetEventsProcessor(colonies);
            Core.setLastVisited(null);
            CommandProcessor dispatcher = new CommandProcessor(new BuildProcessor(colonies, players),
                    new OpenPageProcessor(colonies), new GalaxyAnalyzeProcessor(players, targets, galaxies),
                    new LoadColoniesProcessor(core, colonies, fleets, expressions),
                    mock(EmpireProcessor.class),
                    new ReadMessageProcessor(core, colonies, targets, players, messages),
                    new RecallProcessor(eventsProcessor, colonies),
                    new SendMessageToPlayerProcessor(), eventsProcessor,
                    new UpdateResearchProcessor(players), new FleetSendProcessor(mock(ConditionChecker.class),
                    targets, players, fleets, colonies, mock(ShipService.class), core),
                    mock(UpdateAnomalyStatusProcessor.class), mock(PrepareAnomalyProcessor.class));
            CacheEntryRepository cache = mock(CacheEntryRepository.class);
            ConsumerThread consumer = new ConsumerThread(dispatcher, cache, lifecycle, configs,
                    factory);
            ThreadEntity thread = new ThreadEntity("consumer", new ModuleEntity("fixture"), "consumer");
            new ConfigEntity(thread, "headless", "true");
            new ConfigEntity(thread, "login", "fixture");
            new ConfigEntity(thread, "password", "fixture");
            new ConfigEntity(thread, "hash", HashDecoder.encode("Fixture universe;" + gameUrl));
            consumer.setThreadEntity(thread);
            ReflectionTestUtils.setField(consumer, "core", core);
            ReflectionTestUtils.setField(consumer, "colonyRepository", colonies);
            ReflectionTestUtils.setField(consumer, "expressionService", expressions);
            ReflectionTestUtils.invokeMethod(consumer, "onStart");
            consumer.onStep();

            assertThat(saved).hasSize(1);
            ColonyEntity colony = saved.getFirst();
            assertThat(colony.cp).isEqualTo(11);
            assertThat(colony.galaxy).isEqualTo(1);
            verify(cache).setValue("gf-token-production", "fixture-token");
            Page game = session.context().pages().stream().filter(page -> page != session.page())
                    .findFirst().orElseThrow();
            ArgumentCaptor<CommandDeque> queue = ArgumentCaptor.forClass(CommandDeque.class);
            verify(core).register(queue.capture());
            OpenPageCommand open = new OpenPageCommand(UrlComponent.OVERVIEW, colony);
            queue.getValue().push(open);
            consumer.onStep();

            assertThat(open.getStatus().getStatus()).isEqualTo(SUCCESS);
            assertThat(colony.metal).isEqualTo(42L);
            verify(colonies, atLeast(2)).save(same(colony));

            UpdateResearchCommand research = new UpdateResearchCommand();
            research.setRunType(CRITICAL);
            research.hash("fixture-research");
            queue.getValue().push(research);
            consumer.onStep();
            assertThat(research.getStatus().getStatus()).isEqualTo(SUCCESS);
            assertThat(player.energyTechnology).isEqualTo(5L);

            BuildRequirements requirements = mock(BuildRequirements.class);
            requirements.request = new BuildRequest(Building.metalMine, 2);
            BuildCommand build = new BuildCommand(colony, requirements);
            build.setRunType(CRITICAL);
            queue.getValue().push(build);
            consumer.onStep();
            assertThat(build.getStatus().getStatus()).isEqualTo(SUCCESS);
            assertThat(colony.metalMine).isEqualTo(2L);

            UpdateFleetEventsCommand events = new UpdateFleetEventsCommand();
            events.hash("fixture-events");
            events.setRunType(CRITICAL);
            queue.getValue().push(events);
            consumer.onStep();
            assertThat(events.getStatus().getStatus()).isEqualTo(SUCCESS);
            verify(navigator).informAboutEventFleets(argThat(list ->
                    list.size() == 1 && list.getFirst().mission == TRANSPORT));

            FleetSendCommand fleet = new FleetSendCommand();
            fleet.setSource(colony);
            fleet.setTarget(new PlanetData(new TargetEntity(new Planet(1, 2, 4, ColonyType.PLANET))));
            fleet.setMission(TRANSPORT);
            fleet.setShipsMap(ShipsMap.ALL_SHIPS);
            fleet.setRunType(CRITICAL);
            queue.getValue().push(fleet);
            consumer.onStep();
            assertThat(fleet.getStatus().getStatus()).isEqualTo(SUCCESS);
            assertThat(game.evaluate("localStorage.getItem('fleetSent')")).isEqualTo("yes");
            verify(fleets).save(argThat((FleetEntity sent) ->
                    sent.mission == TRANSPORT && sent.targetPosition == 4));

            RecallCommand recall = new RecallCommand(fleet);
            recall.setRunType(CRITICAL);
            queue.getValue().push(recall);
            consumer.onStep();
            assertThat(recall.getStatus().getStatus()).isEqualTo(SUCCESS);
            assertThat(game.evaluate("localStorage.getItem('fleetRecalled')")).isEqualTo("yes");

            Planet spyTarget = new Planet(1, 2, 4, ColonyType.PLANET);
            GalaxyAnalyzeCommand galaxy = new GalaxyAnalyzeCommand(new SystemView(1, 2));
            galaxy.setSpyPositions(List.of(spyTarget));
            galaxy.setRunType(CRITICAL);
            queue.getValue().push(galaxy);
            consumer.onStep();
            assertThat(galaxy.getStatus().getStatus()).isEqualTo(SUCCESS);
            assertThat(galaxy.getSpyPositions().get(spyTarget)).isTrue();
            assertThat(game.evaluate("localStorage.getItem('spySent')")).isEqualTo("yes");
            verify(messageService).put(spyTarget);
            @SuppressWarnings("unchecked")
            ArgumentCaptor<Iterable<TargetEntity>> discovered = ArgumentCaptor.forClass(Iterable.class);
            verify(targets).saveAll(discovered.capture());
            assertThat(discovered.getValue()).hasSize(1);
            TargetEntity target = discovered.getValue().iterator().next();
            assertThat(target.toPlanet()).isEqualTo(spyTarget);
            assertThat(target.player.code).isEqualTo("123");
            when(targets.find(spyTarget)).thenReturn(Optional.of(target));

            ReadMessageCommand report = new ReadMessageCommand();
            report.setRunType(CRITICAL);
            queue.getValue().push(report);
            consumer.onStep();
            assertThat(report.getStatus().getStatus()).isEqualTo(SUCCESS);
            verify(messages).save(argThat((MessageEntity savedMessage) ->
                    Long.valueOf(42).equals(savedMessage.messageId)
                            && savedMessage.content.contains("Planet [1:2:4]")));
            assertThat(target.metal).isEqualTo(10L);
            assertThat(target.crystal).isEqualTo(20L);
            assertThat(target.deuterium).isEqualTo(30L);
            verify(targets).save(same(target));
            verify(messageService).release(spyTarget);

            SendMessageToPlayerCommand message = new SendMessageToPlayerCommand(origin + "/message", "Fixture message");
            message.setRunType(CRITICAL);
            queue.getValue().push(message);
            consumer.onStep();
            assertThat(message.getStatus().getStatus()).isEqualTo(SUCCESS);
            assertThat(game.locator("#sent").innerText()).isEqualTo("Fixture message");
            ReflectionTestUtils.invokeMethod(consumer, "onStop");
            assertThat(game.isClosed()).isTrue();
        } finally {
            Core.setLastVisited(previous);
            server.stop(0);
        }
    }

    @Test
    void threadManagerStartsAndStopsBrowserOnConsumerThread() throws Exception {
        requireNetworkIsolation();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", PlaywrightPreviewIT::serve);
        server.start();
        String origin = "http://127.0.0.1:" + server.getAddress().getPort();
        CountDownLatch processed = new CountDownLatch(1);
        CountDownLatch closed = new CountDownLatch(1);
        AtomicReference<Page> lobbyPage = new AtomicReference<>();
        AtomicBoolean pageClosed = new AtomicBoolean();
        PlaywrightSessionFactory factory = mock(PlaywrightSessionFactory.class);
        when(factory.createGameSession(eq(true), any())).thenAnswer(invocation -> {
            PlaywrightSession session = new PlaywrightSessionFactory().create(true);
            lobbyPage.set(session.page());
            return new PlaywrightGameSession(session, invocation.getArgument(1),
                        URI.create(origin + "/lobby/"), URI.create(origin + "/lobby/accounts"),
                        URI.create(origin + "/sign-in"));
        });
        CommandProcessor dispatcher = mock(CommandProcessor.class);
        when(dispatcher.execute(any(BrowserReadSession.class), any())).thenAnswer(invocation -> {
            processed.countDown();
            return org.enoch.snark.action.command.status.ExecutionIssue.NO_ISSUE;
        });
        ConsumerThread consumer = new ConsumerThread(dispatcher, mock(CacheEntryRepository.class),
                mock(WorkerLifecycle.class), mock(ConfigRepository.class), factory) {
            @Override
            protected void onStop() {
                super.onStop();
                pageClosed.set(lobbyPage.get().isClosed());
                closed.countDown();
            }
        };
        ModuleEntity module = new ModuleEntity("fixture");
        ThreadEntity entity = new ThreadEntity("consumer", module, "consumer");
        entity.time = "on";
        new ConfigEntity(entity, "headless", "true");
        new ConfigEntity(entity, "login", "fixture");
        new ConfigEntity(entity, "password", "fixture");
        new ConfigEntity(entity, "hash", HashDecoder.encode("Fixture universe;" + origin + "/game"));
        consumer.setThreadEntity(entity);
        ReflectionTestUtils.setField(consumer, "core", mock(Core.class));
        ReflectionTestUtils.setField(consumer, "colonyRepository", mock(ColonyRepository.class));
        ExpressionService expressions = mock(ExpressionService.class);
        when(expressions.evaluateCondition(anyString(), anyMap())).thenReturn(true);
        ThreadRepository threads = mock(ThreadRepository.class);
        when(threads.findAllWithModule()).thenReturn(List.of(entity));
        ThreadBeanFactory beans = mock(ThreadBeanFactory.class);
        when(beans.create(ConsumerThread.class, entity)).thenReturn(consumer);
        ThreadManager manager = new ThreadManager(threads, beans, new DatabaseThreadTypeRegistry(), expressions);
        try {
            manager.run(null);
            assertThat(processed.await(60, TimeUnit.SECONDS)).as("consumer processed a command").isTrue();
            manager.closeBrowserSessions();
            assertThat(closed.await(5, TimeUnit.SECONDS)).as("consumer closed its session").isTrue();
            assertThat(pageClosed.get()).as("lobby page was closed").isTrue();
            verify(beans).destroy(consumer);
        } finally {
            manager.shutdown();
            server.stop(0);
        }
    }

    private static void requireNetworkIsolation() throws IOException {
        assertThat(Collections.list(NetworkInterface.getNetworkInterfaces()))
                .filteredOn(network -> {
                    try {
                        return network.isUp() && !network.isLoopback();
                    } catch (IOException e) {
                        throw new IllegalStateException("Cannot verify network isolation", e);
                    }
                }).as("Only loopback may be enabled for browser tests").isEmpty();
    }

    private static void serve(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String cookie = exchange.getRequestHeaders().getFirst("Cookie");
        if (path.equals("/lobby/accounts") && (cookie == null || !cookie.contains("gf-token-production="))) {
            exchange.getResponseHeaders().set("Location", "/sign-in");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
            return;
        }
        String html = switch (path) {
            case "/lobby/" -> "<html><body>Fixture lobby</body></html>";
            case "/lobby/accounts" -> """
                    <div id="myAccounts"><div role="row">Fixture universe
                    <button onclick="window.open('/game')">Play</button></div></div>
                    """;
            case "/sign-in" -> """
                    <input id="QA_SignIn_Email_Input">
                    <button id="QA_SignIn_Next_Button">Next</button>
                    <input id="QA_SignIn_Password_Input" type="password">
                    <button id="QA_SignIn_SignIn_Button"
                      onclick="document.cookie='gf-token-production=fixture-token; path=/'; location.href='/lobby/accounts'">
                      Sign in</button>
                    """;
            case "/message" -> """
                    <div id="attack_alert" class="normal"></div>
                    <textarea name="text"></textarea>
                    <a class="btn_blue fright send_new_msg" href="#"
                      onclick="document.getElementById('sent').innerText=document.querySelector('textarea').value; return false">
                      Send</a><div id="sent"></div>
                    """;
            case "/game" -> exchange.getRequestURI().getQuery() != null
                    && exchange.getRequestURI().getQuery().contains("messageId=42")
                    ? reportPage() : """
                    <div id="attack_alert" class="normal"></div>
                    <div id="countColonies">1 / 12</div>
                    <div id="planetList"><div id="planet-11">
                      <span class="planet-koords">[1:2:3]</span></div></div>
                    <div id="resources"><span id="resources_metal" data-raw="42"></span>
                      <span id="resources_crystal" data-raw="12"></span>
                      <span id="resources_deuterium" data-raw="9"></span>
                      <span id="resources_energy" data-raw="5"></span></div>
                    """ + technologies() + fleetPage() + pageContent(exchange.getRequestURI().getQuery());
            default -> throw new IllegalArgumentException("Unexpected fixture path: " + path);
        };
        byte[] response = html.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
        exchange.sendResponseHeaders(200, response.length);
        try (var body = exchange.getResponseBody()) {
            body.write(response);
        }
    }

    private static String technologies() {
        StringBuilder html = new StringBuilder("<div id='technologies'>");
        for (Research research : Research.values()) {
            html.append("<div class='").append(research.name()).append("'><span class='level'>5</span></div>");
        }
        for (String name : List.of("metalMine", "crystalMine", "deuteriumSynthesizer", "solarPlant",
                "fusionPlant", "metalStorage", "crystalStorage", "deuteriumStorage")) {
            html.append("<div class='").append(name).append("'><span class='level'>1</span>");
            if (name.equals("metalMine")) {
                html.append("<button class='upgrade' onclick=\"localStorage.setItem('upgraded','yes')\">Build</button>");
            }
            html.append("</div>");
        }
        return html.append("<div class='solarSatellite'><span class='amount'>0</span></div></div>")
                .append("<script>if(localStorage.getItem('upgraded'))")
                .append("document.querySelector('.metalMine .level').innerText='2';</script>").toString();
    }

    private static String fleetPage() {
        return """
                <div id="slots">Fleets 1 / 10 Expeditions 0 / 5</div>
                <div class="planet-header">Ships</div><button id="sendall">All</button>
                <button id="continueToFleet2" class="continue on">Continue</button>
                <span id="duration">01:00:00 h</span><span id="arrivalTime">31.12.26 12:00:00</span>
                <span id="returnTime">31.12.26 13:00:00</span><button id="missionButton3">Transport</button>
                <button id="sendFleet" class="on" onclick="localStorage.setItem('fleetSent','yes')">Send</button>
                <button class="event_list" onclick="let e=document.getElementById('eventContent');
                  e.style.display=e.style.display==='none'?'block':'none'">Events</button>
                <div id="eventHeader" style="display:none"></div>
                <div id="eventContent" style="display:none"><table><tr>
                <td class="countDown">00:12:00</td><td class="arrivalTime">23:59:59</td>
                <td class="missionFleet"><span class="tooltipHTML" data-tooltip-title="Transport"></span></td>
                <td class="originFleet"><figure class="planet"></figure></td>
                <td class="coordsOrigin">[1:2:3]</td><td class="detailsFleet">5</td>
                <td class="destFleet"><figure class="planet"></figure></td>
                <td class="destCoords">[1:2:4]</td>
                <td><button class="recallFleet">Recall</button></td></tr></table></div>
                <button id="errorBoxDecisionYes" onclick="localStorage.setItem('fleetRecalled','yes')">Confirm</button>
                """ + fleetTechnologies();
    }

    private static String fleetTechnologies() {
        StringBuilder html = new StringBuilder("<script>const tech=document.getElementById('technologies');");
        for (String ship : List.of("fighterLight", "fighterHeavy", "cruiser", "battleship", "interceptor",
                "bomber", "destroyer", "deathstar", "reaper", "explorer", "transporterSmall",
                "transporterLarge", "colonyShip", "recycler", "espionageProbe")) {
            html.append("tech.insertAdjacentHTML('beforeend',\"<div class='").append(ship)
                    .append("'><span class='amount'>5</span></div>\");");
        }
        return html.append("</script>").toString();
    }

    private static String galaxyPage() {
        StringBuilder html = new StringBuilder("<input id='galaxy_input' value='1'>"
                + "<input id='system_input' value='2'>");
        for (int position = 1; position <= 15; position++) {
            html.append("<div class='galaxyRow' id='galaxyRow").append(position)
                    .append("'><span class='cellPosition'>").append(position).append("</span>");
            if (position == 4) {
                html.append("""
                        <div class="cellPlayerName"><span class="playerName" rel="player123">Fixture player</span>
                        <pre>i</pre></div><div class="cellAlliance">Fixture alliance</div>
                        <button class="microplanet" onclick="localStorage.setItem('spySent','yes');
                          this.insertAdjacentHTML('beforeend','<span class=fleetHostile></span>')">Spy</button>
                        """);
            }
            html.append("</div>");
        }
        return html.toString();
    }

    private static String pageContent(String query) {
        if (query != null && query.contains("component=galaxy")) return galaxyPage();
        if (query != null && query.contains("component=messages")) {
            return "<a href='/game?page=report&amp;messageId=42'>Spy report</a>";
        }
        return "";
    }

    private static String reportPage() {
        return """
                <div class="msg_title">Planet [1:2:4]</div><div class="researchSection">Research</div>
                <div class="resourceLootInfo"><resource-icon aria-description="Metal 10"></resource-icon>
                <resource-icon aria-description="Crystal 20"></resource-icon>
                <resource-icon aria-description="Deuterium 30"></resource-icon>
                <resource-icon aria-description="Unused 0"></resource-icon>
                <resource-icon aria-description="Unused 0"></resource-icon>
                <resource-icon aria-description="Energy 40"></resource-icon></div>
                <div class="fleetSection"></div><div class="defenseSection"></div>
                <div class="buildingsSection"></div>
                """;
    }
}
