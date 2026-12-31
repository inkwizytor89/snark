package org.enoch.snark.instance.si.module.consumer.gi;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

public final class MessageLink {
    private MessageLink() {
    }

    public static long messageId(String link) {
        String query = URI.create(link).getRawQuery();
        if (query == null) throw new IllegalArgumentException("Message link has no query");
        String id = null;
        for (String part : query.split("&")) {
            String[] pair = part.split("=", 2);
            if (URLDecoder.decode(pair[0], StandardCharsets.UTF_8).equals("messageId")) {
                if (id != null || pair.length != 2) throw new IllegalArgumentException("Invalid message identifier");
                id = URLDecoder.decode(pair[1], StandardCharsets.UTF_8);
            }
        }
        if (id == null || !id.matches("[0-9]+")) throw new IllegalArgumentException("Invalid message identifier");
        return Long.parseLong(id);
    }
}
