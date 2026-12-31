package org.enoch.snark.action.processor;

import org.enoch.snark.action.command.LoadColoniesCommand;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.db.repository.FleetRepository;
import org.enoch.snark.expression.ExpressionService;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.module.consumer.gi.ColonyReader;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enoch.snark.action.command.status.ExecutionIssue.NO_ISSUE;
import static org.mockito.Mockito.*;

class LoadColoniesCommitTest {
    @Test
    void publishesColonyFollowUpOnlyAfterCommit() {
        Core core = mock(Core.class);
        ColonyRepository colonies = mock(ColonyRepository.class);
        ExpressionService expressions = mock(ExpressionService.class);
        LoadColoniesProcessor processor = new LoadColoniesProcessor(core, colonies,
                mock(FleetRepository.class), expressions);
        ColonyEntity colony = new ColonyEntity();
        colony.cp = 12;
        colony.galaxy = 1;
        colony.system = 2;
        colony.position = 3;
        ColonyReader reader = mock(ColonyReader.class);
        when(reader.loadPlanetList()).thenReturn(List.of(colony));
        when(colonies.findAll()).thenReturn(List.of());
        ColonyEntity previous = Core.getLastVisited();
        Core.setLastVisited(colony);
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            assertThat(processor.execute(reader, new LoadColoniesCommand())).isEqualTo(NO_ISSUE);
            verifyNoInteractions(core, expressions);
            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
            verify(core, times(5)).push(any());
            verify(expressions).invalidateAll();
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
            TransactionSynchronizationManager.setActualTransactionActive(false);
            Core.setLastVisited(previous);
        }
    }
}
