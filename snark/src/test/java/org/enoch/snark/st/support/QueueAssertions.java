package org.enoch.snark.st.support;

import org.enoch.common.type.Ship;
import org.enoch.common.type.UrlComponent;
import org.enoch.common.type.Technology;
import org.enoch.snark.action.command.AbstractCommand;
import org.enoch.snark.action.command.BuildCommand;
import org.enoch.snark.action.command.FleetSendCommand;
import org.enoch.snark.action.command.LoadColoniesCommand;
import org.enoch.snark.action.command.OpenPageCommand;
import org.enoch.snark.action.command.UpdateFleetEventsCommand;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.model.to.ShipsMap;
import org.enoch.snark.instance.si.QueueRunType;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

public final class QueueAssertions {
    private final List<AbstractCommand> commands;

    private QueueAssertions(List<AbstractCommand> commands) {
        this.commands = Objects.requireNonNull(commands);
    }

    public static QueueAssertions assertQueue(List<AbstractCommand> commands) {
        return new QueueAssertions(commands);
    }

    public static FleetSendPattern fleetSend() {
        return new FleetSendPattern();
    }

    public static OpenPagePattern openPage() {
        return new OpenPagePattern();
    }

    public static BuildPattern build() {
        return new BuildPattern();
    }

    public static CommandPattern<LoadColoniesCommand> loadColonies() {
        return new CommandPattern<>(LoadColoniesCommand.class);
    }

    public static CommandPattern<UpdateFleetEventsCommand> updateFleetEvents() {
        return new CommandPattern<>(UpdateFleetEventsCommand.class);
    }

    public void containsExactly(CommandPattern<?>... expected) {
        assertThat(commands.size()).as("command queue size").isEqualTo(expected.length);
        assertThat(commands).as("command queue").satisfiesExactly(expected);
    }

    public void containsExactlyInAnyOrder(CommandPattern<?>... expected) {
        assertThat(commands.size()).as("command queue size").isEqualTo(expected.length);
        try {
            assertThat(commands).as("command queue").satisfiesExactlyInAnyOrder(expected);
        } catch (AssertionError mismatch) {
            StringBuilder details = new StringBuilder("Command queue did not match in any order; actual types: ")
                    .append(commands.stream().map(command -> command.getClass().getSimpleName()).toList());
            for (int i = 0; i < expected.length; i++) {
                CommandPattern<?> pattern = expected[i];
                details.append("\nExpected pattern ").append(i + 1).append(" (")
                        .append(pattern.type.getSimpleName()).append("):");
                boolean foundType = false;
                for (int j = 0; j < commands.size(); j++) {
                    AbstractCommand command = commands.get(j);
                    if (!pattern.type.isInstance(command)) {
                        continue;
                    }
                    foundType = true;
                    try {
                        pattern.accept(command);
                        details.append("\n  command ").append(j + 1).append(" matches");
                    } catch (AssertionError failure) {
                        details.append("\n  command ").append(j + 1).append(": ").append(failure.getMessage());
                    }
                }
                if (!foundType) {
                    details.append(" no command of this type");
                }
            }
            throw new AssertionError(details.toString(), mismatch);
        }
    }

    public static class CommandPattern<T extends AbstractCommand> implements Consumer<AbstractCommand> {
        private final Class<T> type;
        private final List<Consumer<T>> checks = new ArrayList<>();

        CommandPattern(Class<T> type) {
            this.type = type;
        }

        public CommandPattern<T> runType(QueueRunType expected) {
            checks.add(command -> assertThat(command.getRunType()).as("run type").isEqualTo(expected));
            return this;
        }

        public CommandPattern<T> hash(String expected) {
            checks.add(command -> assertThat(command.hash()).as("command hash").isEqualTo(expected));
            return this;
        }

        void check(Consumer<T> check) {
            checks.add(check);
        }

        @Override
        public void accept(AbstractCommand command) {
            assertThat(command).as("command").isNotNull();
            assertThat(command.getClass()).as("command type").isAssignableTo(type);
            T typedCommand = type.cast(command);
            checks.forEach(check -> check.accept(typedCommand));
        }
    }

    public static final class BuildPattern extends CommandPattern<BuildCommand> {
        BuildPattern() {
            super(BuildCommand.class);
        }

        public BuildPattern colony(ColonyEntity colony) {
            Long id = Objects.requireNonNull(Objects.requireNonNull(colony).id, "colony id");
            check(command -> {
                assertThat(command.colony).as("build colony").isNotNull();
                assertThat(command.colony.id).as("build colony id").isEqualTo(id);
            });
            return this;
        }

        public BuildPattern technology(Technology technology, long level) {
            Objects.requireNonNull(technology);
            check(command -> {
                assertThat(command.requirements).as("build requirements").isNotNull();
                assertThat(command.requirements.request).as("build request").isNotNull();
                assertThat(command.requirements.request.technology).as("build technology").isEqualTo(technology);
                assertThat(command.requirements.request.level).as("build level").isEqualTo(level);
            });
            return this;
        }
    }

    public static final class FleetSendPattern extends CommandPattern<FleetSendCommand> {
        FleetSendPattern() {
            super(FleetSendCommand.class);
        }

        public FleetSendPattern from(ColonyEntity source) {
            Long id = Objects.requireNonNull(Objects.requireNonNull(source).id, "source id");
            check(command -> {
                assertThat(command.getSource()).as("fleet source").isNotNull();
                assertThat(command.getSource().id).as("fleet source id").isEqualTo(id);
            });
            return this;
        }

        public FleetSendPattern to(String coordinate) {
            Planet expected = Planet.fromUnderscoreString(coordinate);
            check(command -> {
                assertThat(command.getTarget()).as("fleet target").isNotNull();
                assertThat(command.getTarget().getPlanet()).as("fleet target coordinate").isEqualTo(expected);
            });
            return this;
        }

        public FleetSendPattern mission(Mission expected) {
            Objects.requireNonNull(expected);
            check(command -> assertThat(command.getMission()).as("fleet mission").isEqualTo(expected));
            return this;
        }

        public FleetSendPattern ships(String expression) {
            ShipsMap parsed = ShipsMap.parse(Objects.requireNonNull(expression));
            if (parsed == ShipsMap.ALL_SHIPS) {
                throw new IllegalArgumentException("All ships is not a concrete fleet");
            }
            Map<Ship, Long> expected = new HashMap<>(parsed);
            if (expected.entrySet().stream().anyMatch(entry ->
                    entry.getKey() == null || entry.getValue() == null || entry.getValue() < 0)) {
                throw new IllegalArgumentException("Ship counts must be non-negative and have a ship type");
            }
            check(command -> {
                assertThat(command.getShipsMap()).as("fleet ships").isNotNull();
                assertThat(command.getShipsMap()).as("fleet ships must be concrete").isNotSameAs(ShipsMap.ALL_SHIPS);
                assertThat(new HashMap<>(command.getShipsMap())).as("fleet ships").isEqualTo(expected);
            });
            return this;
        }
    }

    public static final class OpenPagePattern extends CommandPattern<OpenPageCommand> {
        OpenPagePattern() {
            super(OpenPageCommand.class);
        }

        public OpenPagePattern component(UrlComponent component) {
            Objects.requireNonNull(component);
            check(command -> assertThat(command.component).as("page component").isEqualTo(component));
            return this;
        }

        public OpenPagePattern colony(ColonyEntity colony) {
            Long id = Objects.requireNonNull(Objects.requireNonNull(colony).id, "colony id");
            check(command -> {
                assertThat(command.colony).as("page colony").isNotNull();
                assertThat(command.colony.id).as("page colony id").isEqualTo(id);
            });
            return this;
        }
    }
}
