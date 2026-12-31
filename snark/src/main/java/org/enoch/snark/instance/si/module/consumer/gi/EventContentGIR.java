package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.action.command.SendCommand;
import org.enoch.snark.common.SleepUtil;
import org.enoch.snark.instance.model.to.EventFleet;
import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

public class EventContentGIR extends GraphicalInterfaceReader implements EventFleetReader, FleetRecall {

    public EventContentGIR(Wd wd) {
        super(wd);
    }

    public boolean recall(SendCommand promise) {
        List<WebElement> toRecall = new ArrayList<>();
        try {
            List<WebElement> tableRows = activateEventTable();
            for(WebElement row : tableRows) {
                EventFleet event = EventFleetParser.parse(new SeleniumNode(row));
                if (event == null) continue;
                if(EventFleetParser.matches(event, promise)) {
                    toRecall.add(row);
                    System.err.println("Recall fleet "+event);
                }
            }
            for(WebElement row : toRecall) {
                WebElement recallButton = row.findElement(By.className("recallFleet"));
                wd.markActionAttempted("fleet recall");
                recallButton.click();
                SleepUtil.sleep();
                wd().findElement(By.id("errorBoxDecisionYes")).click();
            }
            wd().findElement(By.className("event_list")).click();
        } catch (Exception e) {
            System.err.println("Can not load EventFleet "+e.getClass().getName()+" cause:" +e.getMessage());
            e.printStackTrace();
            return false;
        }
        return true;
    }

    @Override
    public List<EventFleet> readEventFleet() {
        List<EventFleet> eventFleets;
        try {
            List<WebElement> tableRows = activateEventTable();
            eventFleets = readTableRows(tableRows);
            List<WebElement> eventList = wd().findElements(By.className("event_list"));
            if (!eventList.isEmpty()) {
                eventList.getFirst().click();
            }
        } catch (Exception e) {
            System.err.println("Can not load EventFleet "+e.getClass().getName()+" cause:" +e.getMessage());
            return null;
        }
        return eventFleets;
    }

    private List<WebElement> activateEventTable() {
        SleepUtil.pause(3);
        List<WebElement> eventHeader = wd().findElements(By.id("eventHeader"));
        if(!eventHeader.isEmpty()) {
            if(eventHeader.get(0).isDisplayed())
                wd().findElement(By.className("event_list")).click();
        }
        List<WebElement> event_list = wd().findElements(By.className("event_list"));
        if(event_list.isEmpty()) {
            return new ArrayList<>();
        }
        event_list.get(0).click();
        SleepUtil.sleep();
        List<WebElement> tableRows = null;
        WebDriverWait wait = new WebDriverWait(wd(), Duration.ofSeconds(15));
        WebElement eventContent = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("eventContent")));
        return wait.until(ExpectedConditions.visibilityOfNestedElementsLocatedBy(eventContent, By.tagName(TR_TAG)));
    }

    private static List<EventFleet> readTableRows(List<WebElement> tableRows) {
        List<EventFleet> eventFleets = new ArrayList<>();
        for (WebElement we : tableRows) {
            EventFleet event = EventFleetParser.parse(new SeleniumNode(we));
            if (event == null) continue;
            eventFleets.add(event);
        }
        return eventFleets;
    }

}
