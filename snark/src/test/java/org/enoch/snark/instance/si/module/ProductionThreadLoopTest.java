package org.enoch.snark.instance.si.module;

import org.enoch.common.config.ThreadDefinition;
import org.enoch.snark.db.entity.ModuleEntity;
import org.enoch.snark.db.entity.ThreadEntity;
import org.junit.jupiter.api.Test;

import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionThreadLoopTest {
    @Test
    void productionLoopInitializesOnceAndRunsUntilStopped() throws Exception {
        var thread = new ProbeThread();
        var entity = new ThreadEntity("probe", new ModuleEntity("test"), "probe");
        entity.commandLimit = "-1";
        entity.pause = "0S";
        thread.setThreadEntity(entity);

        var executor = Executors.newSingleThreadExecutor();
        try {
            executor.submit(thread).get(5, TimeUnit.SECONDS);
        } finally {
            thread.destroy();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }

        assertThat(thread.starts).isEqualTo(1);
        assertThat(thread.steps).isEqualTo(1);
        assertThat(thread.stopThread).isSameAs(thread.startThread);
        assertThat(thread.stops).isEqualTo(1);
    }

    @Test
    void stopHookRunsWhenStartFails() {
        var thread = new ProbeThread();
        thread.failOnStart = true;
        var entity = new ThreadEntity("probe", new ModuleEntity("test"), "probe");
        thread.setThreadEntity(entity);

        assertThatThrownBy(thread::run)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("start failed");
        assertThat(thread.stopThread).isSameAs(thread.startThread);
        assertThat(thread.stops).isEqualTo(1);
        assertThat(thread.steps).isZero();
    }

    @Test
    void startFailureRemainsVisibleWhenStopAlsoFails() {
        var thread = new ProbeThread();
        thread.failOnStart = true;
        thread.failOnStop = true;
        thread.setThreadEntity(new ThreadEntity("probe", new ModuleEntity("test"), "probe"));

        assertThatThrownBy(thread::run)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("start failed")
                .satisfies(exception -> {
                    assertThat(exception.getSuppressed()).hasSize(1);
                    assertThat(exception.getSuppressed()[0])
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessage("stop failed");
                });
        assertThat(thread.stops).isEqualTo(1);
    }

    @Test
    void stopFailureIsNotHiddenAfterNormalLoopExit() {
        var thread = new ProbeThread();
        thread.failOnStop = true;
        var entity = new ThreadEntity("probe", new ModuleEntity("test"), "probe");
        entity.commandLimit = "-1";
        entity.pause = "0S";
        thread.setThreadEntity(entity);

        assertThatThrownBy(thread::run)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("stop failed");
        assertThat(thread.stops).isEqualTo(1);
    }

    private static class ProbeThread extends AbstractThread {
        int starts;
        int steps;
        int stops;
        Thread startThread;
        Thread stopThread;
        boolean failOnStart;
        boolean failOnStop;

        @Override
        protected void onStart() {
            starts++;
            startThread = Thread.currentThread();
            if (failOnStart) {
                throw new IllegalStateException("start failed");
            }
        }

        @Override
        protected boolean shouldWaitForDeque() {
            return false;
        }

        @Override
        protected void onStep() {
            steps++;
            destroy();
        }

        @Override
        protected void onStop() {
            stops++;
            stopThread = Thread.currentThread();
            if (failOnStop) {
                throw new IllegalStateException("stop failed");
            }
        }

        @Override
        public ThreadDefinition threadConfiguration(String thread, String module) {
            throw new UnsupportedOperationException();
        }
    }
}
