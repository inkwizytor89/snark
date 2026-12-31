package org.enoch.snark.action.processor;

import org.enoch.snark.action.command.EmpireLoadCommand;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.PlayerEntity;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.db.repository.FleetRepository;
import org.enoch.snark.db.repository.PlayerRepository;
import org.enoch.snark.expression.ExpressionService;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.module.consumer.gi.EmpireReader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class EmpireProcessorTest {
    private final ColonyRepository colonies = mock(ColonyRepository.class);
    private final FleetRepository fleets = mock(FleetRepository.class);
    private final PlayerRepository players = mock(PlayerRepository.class);
    private final ExpressionService expressions = mock(ExpressionService.class);
    private final EmpireProcessor processor = new EmpireProcessor(
            colonies, fleets, players, expressions, new TestTransactionManager());
    private final ColonyEntity previousLastVisited = Core.getLastVisited();

    @AfterEach
    void restoreLastVisited() {
        Core.setLastVisited(previousLastVisited);
    }

    @Test
    void addsNewColoniesAndLinksPlanetToMoon() {
        ColonyEntity planet = colony(11, ColonyType.PLANET, 10L);
        ColonyEntity moon = colony(12, ColonyType.MOON, 20L);
        when(colonies.findAll()).thenReturn(List.of());
        when(players.mainPlayer()).thenReturn(new PlayerEntity());

        assertThat(processor.execute(reader(planet, moon), new EmpireLoadCommand()))
                .isEqualTo(ExecutionIssue.NO_ISSUE);

        verify(colonies).saveAndFlush(argThat(saved -> saved.cp.equals(11)
                && saved.cpm.equals(12) && saved.level.equals(1L) && saved.metal.equals(10L)));
        verify(colonies).saveAndFlush(argThat(saved -> saved.cp.equals(12)
                && saved.cpm.equals(11) && saved.metal.equals(20L)));
        verify(players).saveAndFlush(any(PlayerEntity.class));
        verify(expressions).invalidateAll();
    }

    @Test
    void updatesExistingColonyFieldsWithoutOverwritingUnrelatedState() {
        ColonyEntity existing = colony(11, ColonyType.PLANET, 1L);
        ColonyEntity refreshed = colony(11, ColonyType.PLANET, 99L);
        existing.cpm = 12;
        existing.tags = "keep";
        ColonyEntity incoming = colony(11, ColonyType.PLANET, 99L);
        when(colonies.findAll()).thenReturn(List.of(existing));
        when(colonies.findByCp(11)).thenReturn(Optional.of(refreshed));
        when(players.mainPlayer()).thenReturn(new PlayerEntity());
        Core.setLastVisited(existing);

        assertThat(processor.execute(reader(incoming), new EmpireLoadCommand()))
                .isEqualTo(ExecutionIssue.NO_ISSUE);

        verify(colonies).saveAndFlush(argThat(saved -> saved == existing
                && saved.metal.equals(99L) && saved.tags.equals("keep") && saved.cpm == null));
        verify(fleets, never()).deleteBySource(any());
        assertThat(Core.getLastVisited()).isSameAs(refreshed);
    }

    @Test
    void replacesLastVisitedWhenItsColonyWasRemoved() {
        ColonyEntity current = colony(11, ColonyType.PLANET, 15L);
        ColonyEntity removed = colony(22, ColonyType.PLANET, 5L);
        when(colonies.findAll()).thenReturn(List.of(current, removed));
        when(colonies.findByCp(11)).thenReturn(Optional.of(current));
        when(colonies.findByCp(22)).thenReturn(Optional.empty());
        when(players.mainPlayer()).thenReturn(new PlayerEntity());
        Core.setLastVisited(removed);

        assertThat(processor.execute(reader(colony(11, ColonyType.PLANET, 15L)), new EmpireLoadCommand()))
                .isEqualTo(ExecutionIssue.NO_ISSUE);

        assertThat(Core.getLastVisited()).isSameAs(current);
    }

    @Test
    void removesStaleColoniesAndTheirFleetsOnlyAfterAllCurrentColoniesSave() {
        ColonyEntity current = colony(11, ColonyType.PLANET, 10L);
        ColonyEntity stale = colony(22, ColonyType.PLANET, 5L);
        when(colonies.findAll()).thenReturn(List.of(current, stale));
        when(players.mainPlayer()).thenReturn(new PlayerEntity());

        assertThat(processor.execute(reader(colony(11, ColonyType.PLANET, 15L)), new EmpireLoadCommand()))
                .isEqualTo(ExecutionIssue.NO_ISSUE);

        verify(fleets).deleteBySource(stale);
        verify(colonies).delete(stale);
    }

    @Test
    void keepsStaleColoniesWhenAnyCurrentColonyFailsToSave() {
        ColonyEntity stale = colony(22, ColonyType.PLANET, 5L);
        when(colonies.findAll()).thenReturn(List.of(stale));
        when(colonies.saveAndFlush(any())).thenAnswer(invocation -> {
            ColonyEntity saved = invocation.getArgument(0);
            if (saved.cp == 11) {
                throw new IllegalStateException("database failure");
            }
            return saved;
        });
        when(players.mainPlayer()).thenReturn(new PlayerEntity());

        assertThat(processor.execute(reader(
                colony(11, ColonyType.PLANET, 15L), colony(12, ColonyType.PLANET, 16L)),
                new EmpireLoadCommand())).isEqualTo(ExecutionIssue.OTHER);

        verify(colonies, never()).delete(any());
        verify(fleets, never()).deleteBySource(any());
        verify(colonies).saveAndFlush(argThat(saved -> saved.cp == 12));
    }

    private static EmpireReader reader(ColonyEntity... colonies) {
        Map<String, Long> research = new LinkedHashMap<>();
        for (String field : List.of(
                "energyTechnology", "laserTechnology", "ionTechnology", "hyperspaceTechnology",
                "plasmaTechnology", "combustionDriveTechnology", "impulseDriveTechnology",
                "hyperspaceDriveTechnology", "espionageTechnology", "computerTechnology",
                "astrophysicsTechnology", "researchNetworkTechnology", "gravitonTechnology",
                "weaponsTechnology", "shieldingTechnology", "armorTechnology")) {
            research.put(field, 1L);
        }
        EmpireReader.EmpireSnapshot snapshot = new EmpireReader.EmpireSnapshot(List.of(colonies), research);
        return () -> snapshot;
    }

    private static ColonyEntity colony(int cp, ColonyType type, long metal) {
        ColonyEntity colony = new ColonyEntity();
        colony.cp = cp;
        colony.type = type;
        colony.galaxy = 1;
        colony.system = 2;
        colony.position = 3;
        colony.metal = metal;
        colony.crystal = 2L;
        colony.deuterium = 3L;
        return colony;
    }

    private static final class TestTransactionManager extends AbstractPlatformTransactionManager {
        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
        }
    }
}
