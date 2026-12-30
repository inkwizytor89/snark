package org.enoch.snark.st.support;

import org.enoch.snark.action.command.AbstractCommand;
import org.enoch.snark.db.entity.ConfigEntity;
import org.enoch.snark.db.entity.ModuleEntity;
import org.enoch.snark.db.entity.ThreadEntity;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.db.repository.ModuleRepository;
import org.enoch.snark.db.repository.ThreadRepository;
import org.enoch.snark.expression.ExpressionCache;
import org.enoch.snark.instance.WorkerLifecycle;
import org.enoch.snark.instance.service.MessageService;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.ThreadManager;
import org.enoch.snark.instance.si.module.AbstractThread;
import org.enoch.snark.instance.si.module.ThreadBeanFactory;
import org.enoch.snark.instance.si.module.ThreadIterationDriver;
import org.enoch.snark.instance.si.module.queuesimulator.QueueSimulatorThread;
import org.enoch.snark.instance.si.module.consumer.gi.Wd;
import org.enoch.snark.ws.SnarkWebSocketClient;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.mockito.MockedConstruction;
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
        simulator = (QueueSimulatorThread) factory.create(QueueSimulatorThread.class);
        created.add(simulator);
        simulator.getCommandDeque();
    }

    @AfterEach
    protected void cleanUp() {
        try {
            created.forEach(factory::destroy);
        } finally {
            created.clear();
            try {
                if (browserGuard != null) {
                    browserGuard.close();
                    browserGuard = null;
                }
            } finally {
                resetRuntime();
            }
        }
    }

    private void resetRuntime() {
        ReflectionTestUtils.setField(Navigator.class, "INSTANCE", null);
        Navigator.setFleetCount(0);
        Navigator.setFleetMax(1);
        Navigator.setExpeditionCount(0);
        Navigator.setExpeditionMax(0);
        ReflectionTestUtils.setField(MessageService.class, "INSTANCE", null);
        ReflectionTestUtils.setField(MessageService.class, "released", "");
        Core.isSomethingAttacking = false;
        Core.setLastVisited(null);
        ReflectionTestUtils.setField(core, "commandDeque", null);
        ReflectionTestUtils.setField(core, "isDequeReady", false);
        expressionCache.clearAll();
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
        assertTrue(count >= 0, "Count must not be negative");
        for (int i = 0; i < count; i++) {
            int before = simulator.getProcessedCommands().size();
            simulator.processNextCommand();
            assertEquals(before + 1, simulator.getProcessedCommands().size(),
                    "No eligible command could be consumed; queue: " + queued());
            assertTrue(simulator.getProblems().isEmpty(), "Simulation problems: " + simulator.getProblems());
        }
    }
}
