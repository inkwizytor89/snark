package org.enoch.snark.st.support;

import com.microsoft.playwright.Playwright;
import org.enoch.snark.action.command.AbstractCommand;
import org.enoch.snark.action.command.FleetSendCommand;
import org.enoch.snark.db.entity.ConfigEntity;
import org.enoch.snark.db.entity.ModuleEntity;
import org.enoch.snark.db.entity.ThreadEntity;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.db.repository.ModuleRepository;
import org.enoch.snark.db.repository.ThreadRepository;
import org.enoch.snark.expression.ExpressionCache;
import org.enoch.snark.instance.WorkerLifecycle;
import org.enoch.snark.instance.service.Cleaner;
import org.enoch.snark.instance.service.MessageService;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.service.TechnologyService;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.ThreadManager;
import org.enoch.snark.instance.si.module.AbstractThread;
import org.enoch.snark.instance.si.module.ThreadBeanFactory;
import org.enoch.snark.instance.si.module.ThreadIterationDriver;
import org.enoch.snark.instance.si.module.building.BuildingCost;
import org.enoch.snark.instance.si.module.queuesimulator.QueueSimulatorThread;
import org.enoch.snark.instance.si.module.consumer.gi.Wd;
import org.enoch.snark.instance.si.module.defense.AlarmSoundPlayer;
import org.enoch.snark.instance.si.module.event.NotificationSoundPlayer;
import org.enoch.snark.ws.SnarkWebSocketClient;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.openqa.selenium.chrome.ChromeDriver;
import io.github.bonigarcia.wdm.WebDriverManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;

@Tag("system")
@Execution(ExecutionMode.SAME_THREAD)
@ActiveProfiles("system-test")
@SpringBootTest(classes = SystemTestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"properties=", "managerUrl="})
public abstract class ThreadSystemTest {
    @MockitoBean ThreadManager threadManager;
    @MockitoBean SnarkWebSocketClient webSocketClient;
    @MockitoBean WorkerLifecycle workerLifecycle;

    @Autowired protected Flyway flyway;
    @Autowired protected ThreadBeanFactory factory;
    @Autowired protected ModuleRepository modules;
    @Autowired protected ThreadRepository threads;
    @Autowired protected ColonyRepository colonies;
    @Autowired protected ExpressionCache expressionCache;
    @Autowired protected Core core;
    @Autowired protected JdbcTemplate jdbc;

    private final List<AbstractThread> created = new ArrayList<>();
    private MockedConstruction<Wd> browserGuard;
    private MockedConstruction<ChromeDriver> chromeGuard;
    private MockedStatic<WebDriverManager> driverManagerGuard;
    private MockedStatic<Playwright> playwrightGuard;
    private MockedStatic<Cleaner> cleanerGuard;
    private MockedStatic<AlarmSoundPlayer> alarmGuard;
    private MockedStatic<NotificationSoundPlayer> notificationGuard;
    private boolean allowAlarm;
    private final List<String> alarmEvents = new ArrayList<>();
    protected QueueSimulatorThread simulator;

    @BeforeEach
    protected void resetEnvironment() {
        assertTrue(flyway.getConfiguration().getDataSource() instanceof org.springframework.jdbc.datasource.DriverManagerDataSource);
        var dataSource = (org.springframework.jdbc.datasource.DriverManagerDataSource) flyway.getConfiguration().getDataSource();
        assertSame(dataSource, jdbc.getDataSource(), "Flyway and cleanup must use the same test datasource");
        assertTrue(dataSource.getUrl().matches(
                "jdbc:h2:mem:snark_[0-9a-f]{32};MODE=PostgreSQL;DB_CLOSE_DELAY=-1"));
        List<String> tables = jdbc.queryForList("""
                SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES
                WHERE TABLE_SCHEMA = 'PUBLIC' AND TABLE_TYPE = 'BASE TABLE'
                AND LOWER(TABLE_NAME) <> 'flyway_schema_history'
                """, String.class);
        jdbc.execute("SET REFERENTIAL_INTEGRITY FALSE");
        try {
            for (String table : tables) {
                jdbc.execute("TRUNCATE TABLE PUBLIC.\"" + table.replace("\"", "\"\"") + "\" RESTART IDENTITY");
            }
        } finally {
            jdbc.execute("SET REFERENTIAL_INTEGRITY TRUE");
        }
        resetRuntime();
        browserGuard = mockConstruction(Wd.class, (mock, context) -> {
            throw new IllegalStateException("Browser access is forbidden in system tests");
        });
        chromeGuard = mockConstruction(ChromeDriver.class, (mock, context) -> {
            throw new IllegalStateException("ChromeDriver access is forbidden in system tests");
        });
        driverManagerGuard = mockStatic(WebDriverManager.class, invocation -> {
            throw new IllegalStateException("WebDriverManager access is forbidden in system tests");
        });
        playwrightGuard = mockStatic(Playwright.class, invocation -> {
            throw new IllegalStateException("Playwright access is forbidden in system tests");
        });
        cleanerGuard = mockStatic(Cleaner.class, invocation -> {
            throw new IllegalStateException("Cleaner access is forbidden in system tests");
        });
        alarmGuard = mockStatic(AlarmSoundPlayer.class, invocation -> {
            if (!allowAlarm) {
                throw new IllegalStateException("Alarm access is forbidden in system tests");
            }
            String name = invocation.getMethod().getName();
            if ("start".equals(name)) {
                alarmEvents.add("start:" + invocation.getArgument(0));
            } else if ("stop".equals(name)) {
                alarmEvents.add("stop");
            } else {
                throw new IllegalStateException("Unexpected alarm operation: " + name);
            }
            return null;
        });
        notificationGuard = mockStatic(NotificationSoundPlayer.class, invocation -> {
            throw new IllegalStateException("Notification sound is forbidden in system tests");
        });
        simulator = (QueueSimulatorThread) factory.create(QueueSimulatorThread.class);
        created.add(simulator);
        simulator.getCommandDeque();
    }

    @AfterEach
    protected void cleanUp() {
        CleanupActions cleanup = new CleanupActions();
        created.forEach(thread -> cleanup.add(() -> factory.destroy(thread)));
        created.clear();
        if (notificationGuard != null) cleanup.add(notificationGuard::close);
        if (alarmGuard != null) cleanup.add(alarmGuard::close);
        if (cleanerGuard != null) cleanup.add(cleanerGuard::close);
        if (playwrightGuard != null) cleanup.add(playwrightGuard::close);
        if (driverManagerGuard != null) cleanup.add(driverManagerGuard::close);
        if (chromeGuard != null) cleanup.add(chromeGuard::close);
        if (browserGuard != null) cleanup.add(browserGuard::close);
        notificationGuard = null;
        alarmGuard = null;
        cleanerGuard = null;
        playwrightGuard = null;
        driverManagerGuard = null;
        chromeGuard = null;
        browserGuard = null;
        allowAlarm = false;
        alarmEvents.clear();
        cleanup.add(this::resetRuntime);
        cleanup.run("System test cleanup");
    }

    protected List<String> recordAlarmEvents() {
        allowAlarm = true;
        return alarmEvents;
    }

    private void resetRuntime() {
        CleanupActions reset = new CleanupActions();
        reset.add(() -> ReflectionTestUtils.setField(Navigator.class, "INSTANCE", null));
        reset.add(() -> Navigator.setFleetCount(0));
        reset.add(() -> Navigator.setFleetMax(1));
        reset.add(() -> Navigator.setExpeditionCount(0));
        reset.add(() -> Navigator.setExpeditionMax(0));
        reset.add(() -> ReflectionTestUtils.setField(MessageService.class, "INSTANCE", null));
        reset.add(() -> ReflectionTestUtils.setField(MessageService.class, "released", ""));
        reset.add(() -> ReflectionTestUtils.setField(TechnologyService.class, "INSTANCE", null));
        reset.add(() -> ReflectionTestUtils.setField(BuildingCost.class, "INSTANCE", null));
        reset.add(() -> Core.isSomethingAttacking = false);
        reset.add(() -> Core.setLastVisited(null));
        reset.add(() -> ReflectionTestUtils.setField(core, "commandDeque", null));
        reset.add(() -> ReflectionTestUtils.setField(core, "isDequeReady", false));
        reset.add(expressionCache::clearAll);
        reset.run("System test runtime reset");
    }

    protected <T extends AbstractThread> T worker(Class<T> type, String threadType, String limit,
                                        Map<String, String> configs) {
        ModuleEntity module = modules.saveAndFlush(new ModuleEntity("test"));
        ThreadEntity entity = new ThreadEntity(threadType, module, threadType);
        entity.commandLimit = limit;
        configs.forEach((key, value) -> new ConfigEntity(entity, key, value));
        threads.saveAndFlush(entity);
        T worker = type.cast(factory.create(type, entity));
        created.add(worker);
        ThreadIterationDriver.start(worker);
        return worker;
    }

    protected void step(AbstractThread worker) {
        assertTrue(ThreadIterationDriver.execute(worker), "Worker was blocked by the command deque");
        ThreadIterationDriver.finish(worker);
    }

    protected List<AbstractCommand> queued() {
        return simulator.getCommandDeque().peek();
    }

    protected void consume(int count) {
        consume(count, new AbstractCommand[0]);
    }

    protected void consume(int count, AbstractCommand... acceptedWithoutEffects) {
        assertTrue(count >= 0, "Count must not be negative");
        List<AbstractCommand> accepted = List.of(acceptedWithoutEffects);
        for (int i = 0; i < count; i++) {
            int before = simulator.getProcessedCommands().size();
            simulator.processNextCommand(command -> {
                if (!(command instanceof FleetSendCommand)
                        && accepted.stream().noneMatch(allowed -> allowed == command)) {
                    throw new AssertionError("Command has no simulated effects: "
                            + command.getClass().getSimpleName() + " [" + command.hash()
                            + "]; explicitly accept this command to consume it");
                }
            });
            assertEquals(before + 1, simulator.getProcessedCommands().size(),
                    "No eligible command could be consumed; queue: " + queued());
            assertTrue(simulator.getProblems().isEmpty(), "Simulation problems: " + simulator.getProblems());
        }
    }
}
