package org.enoch.snark.instance.si.module.consumer;

import org.enoch.snark.action.processor.CommandProcessor;
import org.enoch.snark.db.entity.ModuleEntity;
import org.enoch.snark.db.entity.ThreadEntity;
import org.enoch.snark.db.repository.CacheEntryRepository;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.db.repository.ConfigRepository;
import org.enoch.snark.db.repository.GalaxyRepository;
import org.enoch.snark.expression.ExpressionService;
import org.enoch.snark.instance.WorkerLifecycle;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.module.ThreadBeanFactory;
import org.enoch.snark.instance.si.module.consumer.gi.GISession;
import org.enoch.snark.instance.si.module.consumer.gi.GISessionFactory;
import org.enoch.snark.instance.si.module.consumer.gi.Wd;
import org.enoch.snark.instance.si.module.consumer.gi.playwright.PlaywrightSessionFactory;
import org.enoch.snark.instance.si.module.consumer.gi.playwright.PlaywrightGameSession;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionAttempt;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionSession;
import org.enoch.snark.instance.si.CommandDeque;
import org.enoch.snark.action.command.LoadColoniesCommand;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AutowiredAnnotationBeanPostProcessor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.context.annotation.CommonAnnotationBeanPostProcessor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.enoch.snark.action.command.status.ExecutionIssue.NO_ISSUE;
import static org.enoch.snark.action.command.status.ExecutionStatus.SUCCESS;

class ConsumerThreadWiringTest {

    @Test
    void experimentalPlaywrightExecutesCommandsAndClosesItsSession() {
        CommandProcessor processor = mock(CommandProcessor.class);
        PlaywrightSessionFactory factory = mock(PlaywrightSessionFactory.class);
        PlaywrightGameSession session = mock(PlaywrightGameSession.class);
        BrowserActionSession actions = mock(BrowserActionSession.class);
        when(factory.createGameSession(eq(false), any())).thenReturn(session);
        when(session.actions()).thenReturn(actions);
        when(actions.beginCommand()).thenReturn(new BrowserActionAttempt());
        LoadColoniesCommand command = new LoadColoniesCommand();
        when(processor.execute(actions, command)).thenReturn(NO_ISSUE);
        ConsumerThread consumer = new ConsumerThread(processor, mock(CacheEntryRepository.class),
                mock(WorkerLifecycle.class), mock(ConfigRepository.class), mock(GISessionFactory.class), factory);
        ReflectionTestUtils.setField(consumer, "usePlaywright", true);
        ReflectionTestUtils.setField(consumer, "commandDeque", new CommandDeque());

        ReflectionTestUtils.invokeMethod(consumer, "startPlaywrightIfNeeded");
        ReflectionTestUtils.invokeMethod(consumer, "resolve", command);
        consumer.onStop();

        assertThat(command.getStatus().getStatus()).isEqualTo(SUCCESS);
        verify(actions).endCommand();
        verify(session).close();
    }

    @Test
    void springCreatesConsumerWithoutStartingBrowser() {
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        AutowiredAnnotationBeanPostProcessor autowired = new AutowiredAnnotationBeanPostProcessor();
        autowired.setBeanFactory(beans);
        beans.addBeanPostProcessor(autowired);
        CommonAnnotationBeanPostProcessor common = new CommonAnnotationBeanPostProcessor();
        common.setBeanFactory(beans);
        beans.addBeanPostProcessor(common);
        beans.registerSingleton("processor", mock(CommandProcessor.class));
        beans.registerSingleton("cacheEntryRepository", mock(CacheEntryRepository.class));
        beans.registerSingleton("workerLifecycle", mock(WorkerLifecycle.class));
        beans.registerSingleton("configRepository", mock(ConfigRepository.class));
        beans.registerSingleton("sessionFactory", new GISessionFactory());
        beans.registerSingleton("playwrightFactory", mock(PlaywrightSessionFactory.class));
        beans.registerSingleton("core", mock(Core.class));
        beans.registerSingleton("colonyRepository", mock(ColonyRepository.class));
        beans.registerSingleton("galaxyRepository", mock(GalaxyRepository.class));
        beans.registerSingleton("expressionService", mock(ExpressionService.class));

        try (var sessions = mockConstruction(GISession.class)) {
            ThreadBeanFactory factory = new ThreadBeanFactory(beans);
            ThreadEntity entity = new ThreadEntity("consumer", new ModuleEntity("test"), "consumer");
            ConsumerThread consumer = (ConsumerThread) factory.create(ConsumerThread.class, entity);

            assertThat(consumer.getThreadEntity()).isSameAs(entity);
            assertThat(sessions.constructed()).isEmpty();
            factory.destroy(consumer);
            assertThat(sessions.constructed()).isEmpty();
        } finally {
            beans.destroySingletons();
        }
    }

    @Test
    void closesBrowserOnTheConsumerThread() throws Exception {
        Wd wd = mock(Wd.class);
        AtomicReference<Thread> owner = new AtomicReference<>();
        AtomicReference<Thread> closer = new AtomicReference<>();
        doAnswer(invocation -> {
            closer.set(Thread.currentThread());
            return null;
        }).when(wd).closeWebDriver();
        ConsumerThread consumer = new ConsumerThread(
                mock(CommandProcessor.class), mock(CacheEntryRepository.class),
                mock(WorkerLifecycle.class), mock(ConfigRepository.class), mock(GISessionFactory.class),
                mock(PlaywrightSessionFactory.class)) {
            @Override
            protected void onStart() {
                owner.set(Thread.currentThread());
                ReflectionTestUtils.setField(this, "wd", wd);
            }

            @Override
            public void onStep() {
                destroy();
            }
        };
        consumer.setThreadEntity(new ThreadEntity("consumer", new ModuleEntity("test"), "consumer"));
        var executor = Executors.newSingleThreadExecutor();
        try {
            executor.submit(consumer).get(5, TimeUnit.SECONDS);
            assertThat(closer.get()).isSameAs(owner.get()).isNotSameAs(Thread.currentThread());
            verify(wd).closeWebDriver();
        } finally {
            executor.shutdownNow();
        }
    }
}
