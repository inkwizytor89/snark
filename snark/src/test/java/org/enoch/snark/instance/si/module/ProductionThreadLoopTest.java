package org.enoch.snark.instance.si.module;

import org.enoch.common.config.ThreadDefinition;
import org.enoch.snark.db.entity.ModuleEntity;
import org.enoch.snark.db.entity.ThreadEntity;
import org.junit.jupiter.api.Test;

import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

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
    }

    private static class ProbeThread extends AbstractThread {
        int starts;
        int steps;

        @Override
        protected void onStart() {
            starts++;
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
        public ThreadDefinition threadConfiguration(String thread, String module) {
            throw new UnsupportedOperationException();
        }
    }
}
