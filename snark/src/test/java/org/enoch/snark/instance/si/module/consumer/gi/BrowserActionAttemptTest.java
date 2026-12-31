package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.action.command.SendMessageToPlayerCommand;
import org.enoch.snark.action.processor.SendMessageToPlayerProcessor;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.chrome.ChromeDriver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class BrowserActionAttemptTest {
    @Test
    void actionMustBelongToOneActiveCommand() {
        Wd wd = mock(Wd.class, CALLS_REAL_METHODS);
        assertThatThrownBy(() -> wd.markActionAttempted("fleet dispatch"))
                .isInstanceOf(IllegalStateException.class);
        BrowserActionAttempt first = wd.beginCommand();
        assertThatThrownBy(wd::beginCommand).isInstanceOf(IllegalStateException.class);
        wd.markActionAttempted("fleet dispatch");
        wd.markActionAttempted("fleet recall");
        assertThat(first.action()).isEqualTo("fleet dispatch");
        wd.endCommand();
        BrowserActionAttempt second = wd.beginCommand();
        assertThat(second.wasAttempted()).isFalse();
        wd.endCommand();
    }

    @Test
    void messageIsMarkedBeforeClickCanFail() {
        Wd wd = mock(Wd.class, CALLS_REAL_METHODS);
        ChromeDriver driver = mock(ChromeDriver.class);
        wd.webDriver = driver;
        WebElement text = mock(WebElement.class);
        WebElement send = mock(WebElement.class);
        doReturn(text).when(wd).findElement("textarea", "name", "text");
        doReturn(send).when(wd).findElement("a", "class", "btn_blue fright send_new_msg");
        BrowserActionAttempt attempt = wd.beginCommand();
        doAnswer(invocation -> {
            assertThat(attempt.action()).isEqualTo("send message");
            throw new IllegalStateException("click failed");
        }).when(send).click();
        SendMessageToPlayerCommand command =
                new SendMessageToPlayerCommand("http://127.0.0.1/synthetic", "synthetic");

        assertThatThrownBy(() -> new SendMessageToPlayerProcessor().execute(wd, command))
                .isInstanceOf(IllegalStateException.class).hasMessage("click failed");
        assertThat(attempt.wasAttempted()).isTrue();
        wd.endCommand();
    }
}
