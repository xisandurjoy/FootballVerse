package com.footballverse.config;

import com.footballverse.controller.RoomController;
import com.footballverse.service.RoomService;
import com.footballverse.service.RoomService.Changed;
import com.footballverse.websocket.RoomPresence;
import com.footballverse.websocket.RoomUpdates;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.*;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.web.socket.config.annotation.*;

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {
    private final ObjectProvider<RoomService> rooms;
    private final RoomPresence presence;
    private final ApplicationEventPublisher events;
    private final ObjectProvider<ThreadPoolTaskScheduler> heartbeat;

    public WebSocketConfig(ObjectProvider<RoomService> rooms, RoomPresence presence, ApplicationEventPublisher events,
                           @Qualifier("brokerHeartbeatScheduler") ObjectProvider<ThreadPoolTaskScheduler> heartbeat) {
        this.rooms = rooms;
        this.presence = presence;
        this.events = events;
        this.heartbeat = heartbeat;
    }
    @Bean
    static ThreadPoolTaskScheduler brokerHeartbeatScheduler() {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("footballverse-heartbeat-");
        return scheduler;
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker(RoomUpdates.TOPIC).setTaskScheduler(heartbeat.getObject())
                .setHeartbeatValue(new long[]{10000, 10000});
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws");
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                var accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
                if (accessor == null || accessor.getCommand() == null) return message;
                if (accessor.getCommand() == StompCommand.SEND) {
                    throw new IllegalArgumentException("Room actions use the authenticated REST API.");
                }
                if (accessor.getCommand() == StompCommand.SUBSCRIBE) {
                    String destination = accessor.getDestination();
                    if (destination == null || !destination.startsWith(RoomUpdates.TOPIC)) {
                        throw new IllegalArgumentException("Subscribe to a private room topic.");
                    }
                    String code = destination.substring(RoomUpdates.TOPIC.length());
                    if (!code.matches("[A-Z2-9]{8}")) throw new IllegalArgumentException("Invalid room code.");
                    String member = rooms.getObject().memberId(code,
                            RoomController.token(accessor.getFirstNativeHeader("Authorization")));
                    if (presence.add(accessor.getSessionId(), code, member) == null) {
                        throw new IllegalArgumentException("One room subscription is allowed per connection.");
                    }
                    events.publishEvent(new Changed(code));
                }
                if (accessor.getCommand() == StompCommand.UNSUBSCRIBE) {
                    var previous = presence.remove(accessor.getSessionId());
                    if (previous != null) events.publishEvent(new Changed(previous.code()));
                }
                return message;
            }
        });
    }
}
