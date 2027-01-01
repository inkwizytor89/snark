package org.enoch.snark.instance.si.module.consumer.gi;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BrowserActionAttemptTest {
    @Test
    void retainsFirstAttemptAndRequiresAName() {
        BrowserActionAttempt first = new BrowserActionAttempt();
        assertThatThrownBy(() -> first.mark(" ")).isInstanceOf(IllegalArgumentException.class);
        first.mark("fleet dispatch");
        first.mark("fleet recall");
        assertThat(first.action()).isEqualTo("fleet dispatch");
        assertThat(first.latestAction()).isEqualTo("fleet recall");
        BrowserActionAttempt second = new BrowserActionAttempt();
        assertThat(second.wasAttempted()).isFalse();
        assertThat(second.latestAction()).isNull();
    }

}
