package org.enoch.snark.instance.si.module.consumer.gi;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.chrome.ChromeDriver;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class SeleniumNodeTest {
    @Test
    void adaptsSeleniumLookupAndElementValues() {
        ChromeDriver driver = mock(ChromeDriver.class);
        WebElement root = mock(WebElement.class);
        WebElement child = mock(WebElement.class);
        when(driver.findElement(By.id("resources"))).thenReturn(root);
        when(root.findElement(By.className("amount"))).thenReturn(child);
        when(root.findElements(By.className("warning"))).thenReturn(List.of(child));
        when(child.getText()).thenReturn("17");
        when(child.getAttribute("data-value")).thenReturn("42");

        BrowserNode node = new SeleniumNode(driver).findId("resources");
        assertThat(node.findClass("amount").text()).isEqualTo("17");
        assertThat(node.findAllClass("warning")).singleElement()
                .satisfies(item -> assertThat(item.attribute("data-value")).isEqualTo("42"));
    }
}
