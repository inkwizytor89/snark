package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.instance.WorkerLifecycle;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class GISessionFactoryTest {

    @Test
    void createsDistinctSessionsLazilyWithConsumerConfiguration() {
        WorkerLifecycle lifecycle = mock(WorkerLifecycle.class);
        GISessionFactory factory = new GISessionFactory();
        List<List<?>> arguments = new ArrayList<>();

        try (var sessions = mockConstruction(GISession.class,
                (session, context) -> arguments.add(context.arguments()))) {
            assertThat(sessions.constructed()).isEmpty();
            GISession first = factory.create("driver-one", lifecycle);
            GISession second = factory.create("driver-two", lifecycle);

            assertThat(first).isNotSameAs(second);
            assertThat(sessions.constructed()).containsExactly(first, second);
            assertThat(arguments).containsExactly(
                    List.of("driver-one", lifecycle), List.of("driver-two", lifecycle));
        }
    }
}
