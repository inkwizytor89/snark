package org.enoch.snark.instance.si.module.consumer.gi;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FleetDurationTest {
    @Test
    void parsesDurationsAndRejectsInvalidInput() {
        assertThat(FleetDuration.parseSeconds("0:10:21 h")).isEqualTo(621L);
        assertThat(FleetDuration.parseSeconds("26:05:04")).isEqualTo(93_904L);
        assertThatThrownBy(() -> FleetDuration.parseSeconds("loading"))
                .isInstanceOf(IllegalStateException.class);
    }
}
