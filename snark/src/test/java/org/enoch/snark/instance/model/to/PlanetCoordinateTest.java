package org.enoch.snark.instance.model.to;

import org.enoch.snark.instance.model.types.ColonyType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class PlanetCoordinateTest {
    @Test
    void parsesUnderscoreCoordinatesForEachType() {
        assertThat(Planet.fromUnderscoreString("p_1_2_3")).isEqualTo(new Planet(1, 2, 3, ColonyType.PLANET));
        assertThat(Planet.fromUnderscoreString("m_4_5_6")).isEqualTo(new Planet(4, 5, 6, ColonyType.MOON));
        assertThat(Planet.fromUnderscoreString("d_7_8_9")).isEqualTo(new Planet(7, 8, 9, ColonyType.DEBRIS));
    }

    @Test
    void rejectsMalformedAndOverflowingCoordinates() {
        for (String invalid : new String[]{null, "", "x_1_2_3", "m_1_2", "p_1_2_3_4",
                "p[-1:2:3]", "m_1_-2_3", "p_999999999999999_2_3"}) {
            assertThatIllegalArgumentException().isThrownBy(() -> Planet.fromUnderscoreString(invalid))
                    .withMessageContaining("Invalid coordinate");
        }
    }
}
