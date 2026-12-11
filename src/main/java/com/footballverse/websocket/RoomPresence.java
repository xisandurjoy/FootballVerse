package com.footballverse.websocket;

import org.springframework.stereotype.Component;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class RoomPresence {
    public record Connection(String code, String member) {}
    private final ConcurrentHashMap<String, Connection> sessions = new ConcurrentHashMap<>();

    public boolean connected(String code, String member) {
        return sessions.containsValue(new Connection(code.toUpperCase(Locale.ROOT), member));
    }
    public Connection add(String session, String code, String member) {
        var connection = new Connection(code, member);
        return sessions.putIfAbsent(session, connection) == null ? connection : null;
    }
    public Connection remove(String session) { return sessions.remove(session); }
}
