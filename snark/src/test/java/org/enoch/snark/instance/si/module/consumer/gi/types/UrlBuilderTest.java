package org.enoch.snark.instance.si.module.consumer.gi.types;

import org.enoch.common.type.UrlComponent;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UrlBuilderTest {

    @Test
    void buildsComponentAddressWithoutBrowserSession() {
        String result = new UrlBuilder("http://127.0.0.1/game", UrlComponent.OVERVIEW)
                .param(UrlBuilder.CP_PARAM, 42)
                .get();

        assertThat(result).isEqualTo("http://127.0.0.1/game?page=ingame&component=overview&cp=42");
    }

    @Test
    void omitsNullParameters() {
        String result = new UrlBuilder("http://127.0.0.1/game", UrlPage.HIGHSCORE)
                .param(UrlBuilder.SITE_PARAM, null)
                .get();

        assertThat(result).isEqualTo("http://127.0.0.1/game?page=highscore");
    }
}
