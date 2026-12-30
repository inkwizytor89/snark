package org.enoch.snark.st.infrastructure;

import org.enoch.snark.st.support.CleanupActions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.opentest4j.MultipleFailuresError;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("system")
class CleanupActionsSystemTest {
    @Test
    void runsAllActionsAndReportsEveryFailure() {
        var actions = new CleanupActions();
        List<String> completed = new ArrayList<>();
        actions.add(() -> {
            throw new IllegalStateException("first failure");
        });
        actions.add(() -> completed.add("second"));
        actions.add(() -> {
            throw new IllegalArgumentException("third failure");
        });
        actions.add(() -> completed.add("fourth"));

        assertThatThrownBy(() -> actions.run("cleanup"))
                .isInstanceOf(MultipleFailuresError.class)
                .hasMessageContaining("first failure")
                .hasMessageContaining("third failure");
        assertThat(completed).containsExactly("second", "fourth");
    }
}
