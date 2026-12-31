package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.model.types.ColonyType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.chrome.ChromeDriver;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class BaseGameInfoGIRTest {

    private final Wd wd = mock(Wd.class);
    private final ChromeDriver driver = mock(ChromeDriver.class);
    private final WebElement planetList = mock(WebElement.class);
    private final WebElement count = mock(WebElement.class);
    private final WebElement planet = mock(WebElement.class);
    private final WebElement coordinates = mock(WebElement.class);
    private final WebElement moon = mock(WebElement.class);

    @BeforeEach
    void setUp() {
        when(wd.getWebDriver()).thenReturn(driver);
        when(driver.findElement(By.id("planetList"))).thenReturn(planetList);
        when(driver.findElement(By.id("countColonies"))).thenReturn(count);
        when(planetList.findElements(By.xpath("*"))).thenReturn(List.of(planet));
        when(planet.getAttribute("id")).thenReturn("planet-11");
        when(planet.findElement(By.className("planet-koords"))).thenReturn(coordinates);
        when(coordinates.getText()).thenReturn("[1:2:3]");
        when(planet.findElements(By.className("moonlink"))).thenReturn(List.of(moon));
        when(moon.getAttribute("href")).thenReturn("http://127.0.0.1/game?cp=22");
        when(count.getText()).thenReturn("1 / 12");
    }

    @Test
    void readsPlanetAndMoonWithLinkedColonyIdentifiers() {
        List<ColonyEntity> colonies = new BaseGameInfoGIR(wd).loadPlanetList();

        assertThat(colonies).hasSize(2);
        ColonyEntity loadedMoon = colonies.get(0);
        ColonyEntity loadedPlanet = colonies.get(1);
        assertThat(loadedMoon.type).isEqualTo(ColonyType.MOON);
        assertThat(loadedMoon.cp).isEqualTo(22);
        assertThat(loadedMoon.cpm).isEqualTo(11);
        assertThat(loadedPlanet.type).isEqualTo(ColonyType.PLANET);
        assertThat(loadedPlanet.cp).isEqualTo(11);
        assertThat(loadedPlanet.cpm).isEqualTo(22);
        assertThat(loadedMoon.galaxy).isEqualTo(1);
        assertThat(loadedMoon.system).isEqualTo(2);
        assertThat(loadedMoon.position).isEqualTo(3);
        assertThat(loadedPlanet.galaxy).isEqualTo(1);
        assertThat(loadedPlanet.system).isEqualTo(2);
        assertThat(loadedPlanet.position).isEqualTo(3);
    }

    @Test
    void rejectsIncompletePlanetListInsteadOfReturningPartialData() {
        when(count.getText()).thenReturn("2 / 12");

        assertThatThrownBy(() -> new BaseGameInfoGIR(wd).loadPlanetList())
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("expected 2")
                .hasMessageContaining("was 1");
    }

    @Test
    void readsPlanetWithoutMoon() {
        when(planet.findElements(By.className("moonlink"))).thenReturn(List.of());

        List<ColonyEntity> colonies = new BaseGameInfoGIR(wd).loadPlanetList();

        assertThat(colonies).hasSize(1);
        assertThat(colonies.getFirst().type).isEqualTo(ColonyType.PLANET);
        assertThat(colonies.getFirst().cp).isEqualTo(11);
        assertThat(colonies.getFirst().cpm).isNull();
    }
}
