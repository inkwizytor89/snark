package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.common.SleepUtil;
import org.enoch.snark.db.entity.TargetEntity;
import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;

import java.util.ArrayList;
import java.util.List;

public final class SeleniumMessageReader implements MessageReader {
    private final Wd wd;

    public SeleniumMessageReader(Wd wd) {
        this.wd = wd;
    }

    @Override
    public List<String> links() {
        SleepUtil.secondsToSleep(8L);
        List<String> links = new ArrayList<>();
        for (WebElement element : wd.getWebDriver().findElements(By.tagName("a"))) {
            String href = element.getAttribute("href");
            if (href != null && href.contains("messageId")) links.add(href);
        }
        return links;
    }

    @Override
    public Report read(String link) {
        TargetEntity target = new SpyReportGIR(wd).readTargetFromReport(link);
        return new Report(wd.getWebDriver().getPageSource(), target);
    }
}
