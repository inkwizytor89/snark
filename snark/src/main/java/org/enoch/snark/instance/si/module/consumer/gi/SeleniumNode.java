package org.enoch.snark.instance.si.module.consumer.gi;

import org.openqa.selenium.By;
import org.openqa.selenium.SearchContext;
import org.openqa.selenium.WebElement;

import java.util.List;

final class SeleniumNode implements BrowserNode {
    private final SearchContext context;

    SeleniumNode(SearchContext context) {
        this.context = context;
    }

    @Override
    public BrowserNode findId(String id) {
        return new SeleniumNode(context.findElement(By.id(id)));
    }

    @Override
    public BrowserNode findClass(String name) {
        return new SeleniumNode(context.findElement(By.className(name)));
    }

    @Override
    public BrowserNode findTag(String name) {
        return new SeleniumNode(context.findElement(By.tagName(name)));
    }

    @Override
    public List<BrowserNode> findAllId(String id) {
        return context.findElements(By.id(id)).stream().<BrowserNode>map(SeleniumNode::new).toList();
    }

    @Override
    public List<BrowserNode> findAllClass(String name) {
        return context.findElements(By.className(name)).stream().<BrowserNode>map(SeleniumNode::new).toList();
    }

    @Override
    public List<BrowserNode> findAllTag(String name) {
        return context.findElements(By.tagName(name)).stream().<BrowserNode>map(SeleniumNode::new).toList();
    }

    @Override
    public String text() {
        return element().getText();
    }

    @Override
    public String attribute(String name) {
        return element().getAttribute(name);
    }

    private WebElement element() {
        if (context instanceof WebElement element) {
            return element;
        }
        throw new IllegalStateException("The document is not an element");
    }
}
