package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Locator;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserNode;

import java.util.ArrayList;
import java.util.List;

final class PlaywrightNode implements BrowserNode {
    private final PlaywrightSession session;
    private final Locator locator;

    PlaywrightNode(PlaywrightSession session, Locator locator) {
        this.session = session;
        this.locator = locator;
    }

    @Override
    public BrowserNode findId(String id) {
        session.context();
        return new PlaywrightNode(session, locator.locator("#" + id).first());
    }

    @Override
    public BrowserNode findClass(String name) {
        session.context();
        return new PlaywrightNode(session, locator.locator("." + name).first());
    }

    @Override
    public BrowserNode findTag(String name) {
        session.context();
        return new PlaywrightNode(session, locator.locator(name).first());
    }

    @Override
    public List<BrowserNode> findAllId(String id) {
        session.context();
        return all(locator.locator("#" + id));
    }

    @Override
    public List<BrowserNode> findAllClass(String name) {
        session.context();
        return all(locator.locator("." + name));
    }

    @Override
    public List<BrowserNode> findAllTag(String name) {
        session.context();
        return all(locator.locator(name));
    }

    @Override
    public String text() {
        session.context();
        return locator.innerText();
    }

    @Override
    public String attribute(String name) {
        session.context();
        return locator.getAttribute(name);
    }

    private List<BrowserNode> all(Locator matches) {
        int count = matches.count();
        List<BrowserNode> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            result.add(new PlaywrightNode(session, matches.nth(i)));
        }
        return result;
    }
}
