package com.footballverse.websocket;

import com.footballverse.service.RoomService.Changed;
import com.footballverse.repository.RoomStore;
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
    private final RoomStore rooms;
    public static final String TOPIC = "/topic/rooms/";

    public RoomUpdates(SimpMessagingTemplate messaging, RoomPresence presence, RoomStore rooms,
                       @Qualifier("brokerHeartbeatScheduler") TaskScheduler scheduler) {
        this.messaging = messaging;
        this.presence = presence;
        this.rooms = rooms;
        this.scheduler = scheduler;
    }

    @EventListener
    public void changed(Changed event) {
        broadcast(event.code());
        if (event.newDeadline() != null) {
            scheduler.schedule(() -> rooms.find(event.code())
                    .filter(room -> room.turn() != null && room.turn().deadline() == event.newDeadline()
                            && !room.turn().locked())
                    .ifPresent(room -> broadcast(event.code())), Instant.ofEpochMilli(event.newDeadline()));
        }
    }

    private void broadcast(String code) { messaging.convertAndSend(TOPIC + code, code); }

    @EventListener
    public void disconnected(SessionDisconnectEvent event) {
        var connection = presence.remove(event.getSessionId());
        if (connection != null) changed(new Changed(connection.code()));
    }
}
