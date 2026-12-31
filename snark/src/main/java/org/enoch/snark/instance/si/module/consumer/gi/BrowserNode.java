package org.enoch.snark.instance.si.module.consumer.gi;

import java.util.List;

public interface BrowserNode {
    BrowserNode findId(String id);
    BrowserNode findClass(String name);
    BrowserNode findTag(String name);
    List<BrowserNode> findAllId(String id);
    List<BrowserNode> findAllClass(String name);
    List<BrowserNode> findAllTag(String name);
    String text();
    String attribute(String name);
}
