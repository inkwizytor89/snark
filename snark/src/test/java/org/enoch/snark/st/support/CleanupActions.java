package org.enoch.snark.st.support;

import org.junit.jupiter.api.function.Executable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertAll;

public final class CleanupActions {
    private final List<Executable> actions = new ArrayList<>();

    public void add(Executable action) {
        actions.add(Objects.requireNonNull(action));
    }

    public void run(String description) {
        assertAll(description, actions);
    }
}
