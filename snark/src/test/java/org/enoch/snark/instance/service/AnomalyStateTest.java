package org.enoch.snark.instance.service;

import org.enoch.snark.instance.si.module.consumer.gi.AnomalyStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AnomalyStateTest {
    @Test
    void snapshotsAreWorkerLocalAndInvalidationDoesNotAffectOtherInstances() {
        AnomalyState first = new AnomalyState();
        AnomalyState second = new AnomalyState();
        Instant before = Instant.now();
        first.update(12, new AnomalyStatus(1, 4));
        var snapshot = first.snapshot();

        assertThat(snapshot.sourceCp()).isEqualTo(12);
        assertThat(snapshot.status()).isEqualTo(new AnomalyStatus(1, 4));
        assertThat(snapshot.observedAt()).isBetween(before, Instant.now());
        assertThat(second.snapshot()).isNull();
        second.update(13, new AnomalyStatus(2, 5));
        first.invalidate();
        assertThat(first.snapshot()).isNull();
        assertThat(second.snapshot().status()).isEqualTo(new AnomalyStatus(2, 5));
        assertThatThrownBy(() -> second.update(13, null)).isInstanceOf(NullPointerException.class);
        assertThat(second.snapshot().status()).isEqualTo(new AnomalyStatus(2, 5));
    }

    @Test
    void concurrentReadersObserveWholeSnapshots() throws Exception {
        AnomalyState state = new AnomalyState();
        AnomalyStatus first = new AnomalyStatus(1, 4);
        AnomalyStatus second = new AnomalyStatus(2, 5);
        state.update(12, first);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(3)) {
            var writer = executor.submit(() -> {
                start.await();
                for (int i = 0; i < 50_000; i++) {
                    if ((i & 1) == 0) state.update(12, first);
                    else state.update(13, second);
                }
                return null;
            });
            var reader1 = executor.submit(() -> {
                start.await();
                checkSnapshots(state, first, second);
                return null;
            });
            var reader2 = executor.submit(() -> {
                start.await();
                checkSnapshots(state, first, second);
                return null;
            });
            start.countDown();
            writer.get(10, TimeUnit.SECONDS);
            reader1.get(10, TimeUnit.SECONDS);
            reader2.get(10, TimeUnit.SECONDS);
        }
    }

    private static void checkSnapshots(AnomalyState state, AnomalyStatus first, AnomalyStatus second) {
        for (int i = 0; i < 50_000; i++) {
            var snapshot = state.snapshot();
            assertThat(snapshot.observedAt()).isNotNull();
            if (snapshot.sourceCp() == 12) assertThat(snapshot.status()).isEqualTo(first);
            else {
                assertThat(snapshot.sourceCp()).isEqualTo(13);
                assertThat(snapshot.status()).isEqualTo(second);
            }
        }
    }
}
