package org.enoch.snark.action.processor;

import org.enoch.common.type.UrlComponent;
import org.enoch.snark.action.command.UpdateFleetEventsCommand;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.instance.model.to.EventFleet;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.si.module.consumer.gi.EventFleetReader;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class UpdateFleetEventsProcessorTest {
    @Test
    void updatesColonyAndPublishesReadEvents() {
        ColonyRepository repository = mock(ColonyRepository.class);
        GIUrl url = mock(GIUrl.class);
        ColonyEntity colony = new ColonyEntity();
        when(url.openComponent(UrlComponent.FLEETDISPATCH, null)).thenReturn(colony);
        EventFleet event = new EventFleet();
        List<EventFleet> events = List.of(event);
        Navigator navigator = mock(Navigator.class);
        try (var singleton = mockStatic(Navigator.class)) {
            singleton.when(Navigator::getInstance).thenReturn(navigator);

            assertThat(new UpdateFleetEventsProcessor(repository).execute(url, () -> events,
                    new UpdateFleetEventsCommand())).isEqualTo(ExecutionIssue.NO_ISSUE);

            verify(repository).save(colony);
            verify(navigator).informAboutEventFleets(events);
        }
    }

    @Test
    void failedReadDoesNotReplaceNavigatorStateOrReportSuccess() {
        ColonyRepository repository = mock(ColonyRepository.class);
        GIUrl url = mock(GIUrl.class);
        when(url.openComponent(UrlComponent.FLEETDISPATCH, null)).thenReturn(new ColonyEntity());
        EventFleetReader reader = () -> null;
        try (var singleton = mockStatic(Navigator.class)) {
            assertThat(new UpdateFleetEventsProcessor(repository).execute(url, reader,
                    new UpdateFleetEventsCommand())).isEqualTo(ExecutionIssue.OTHER);
            singleton.verifyNoInteractions();
        }
    }
}
