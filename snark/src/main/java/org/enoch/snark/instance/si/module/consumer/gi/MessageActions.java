package org.enoch.snark.instance.si.module.consumer.gi;

@FunctionalInterface
public interface MessageActions {
    void send(String href, String message);
}
