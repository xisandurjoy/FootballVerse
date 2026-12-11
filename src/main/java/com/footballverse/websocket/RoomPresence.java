package com.footballverse.websocket;

import org.springframework.stereotype.Component;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

@Component
public class RoomPresence {
    public record Connection(String code, String member) {}
    private final Map<String, Connection> sessions = new HashMap<>();
    private final Map<Connection, Integer> memberSessions = new HashMap<>();

    public synchronized boolean connected(String code, String member) {
        return memberSessions.containsKey(new Connection(code.toUpperCase(Locale.ROOT), member));
    }
    public synchronized Connection add(String session, String code, String member) {
        var connection = new Connection(code, member);
        if (sessions.putIfAbsent(session, connection) != null) return null;
        memberSessions.merge(connection, 1, Integer::sum);
        return connection;
    }
    public synchronized Connection remove(String session) {
        var connection = sessions.remove(session);
        if (connection != null) memberSessions.computeIfPresent(connection, (key, count) -> count == 1 ? null : count - 1);
        return connection;
    }
}
