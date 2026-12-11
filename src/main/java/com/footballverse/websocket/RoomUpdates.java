package com.footballverse.websocket;

import com.footballverse.service.RoomService.Changed;
import org.springframework.context.event.EventListener;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import java.time.Instant;

@Component
public class RoomUpdates {
    private final SimpMessagingTemplate messaging;
    private final RoomPresence presence;
    private final TaskScheduler scheduler;
    public static final String TOPIC = "/topic/rooms/";

    public RoomUpdates(SimpMessagingTemplate messaging, RoomPresence presence,
                       @Qualifier("brokerHeartbeatScheduler") TaskScheduler scheduler) {
        this.messaging = messaging;
        this.presence = presence;
        this.scheduler = scheduler;
    }

    @EventListener
    public void changed(Changed event) {
        broadcast(event.code(), event.revision() == null ? "p" : "r" + event.revision());
        if (event.newDeadline() != null) {
            scheduler.schedule(() -> broadcast(event.code(), "d" + event.newDeadline()),
                    Instant.ofEpochMilli(event.newDeadline()));
        }
    }

    private void broadcast(String code, String signal) { messaging.convertAndSend(TOPIC + code, signal); }

    @EventListener
    public void disconnected(SessionDisconnectEvent event) {
        var connection = presence.remove(event.getSessionId());
        if (connection != null) changed(new Changed(connection.code()));
    }
}
