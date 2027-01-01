package org.enoch.snark.action.processor;

import org.enoch.snark.action.command.UpdateAnomalyStatusCommand;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.service.AnomalyState;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyReader;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyStatus;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class UpdateAnomalyStatusProcessorTest {
    @Test
    void publishesOnlyACompletedRead() {
        AnomalyState state = new AnomalyState();
        GIUrl url = mock(GIUrl.class);
        AnomalyReader reader = mock(AnomalyReader.class);
        ColonyEntity source = new ColonyEntity();
        source.cp = 12;
        var command = new UpdateAnomalyStatusCommand(source);
        when(reader.readStatus(source)).thenReturn(new AnomalyStatus(1, 4))
                .thenThrow(new IllegalStateException("page changed"));
        var processor = new UpdateAnomalyStatusProcessor(state);

        processor.execute(url, reader, command);
        assertThat(state.snapshot().sourceCp()).isEqualTo(12);
        assertThat(state.snapshot().status()).isEqualTo(new AnomalyStatus(1, 4));
        verify(url).openOrion(source, GIUrl.OrionTab.MISSIONS);

        assertThatThrownBy(() -> processor.execute(url, reader, command))
                .isInstanceOf(IllegalStateException.class);
        assertThat(state.snapshot()).isNull();
    }
}
