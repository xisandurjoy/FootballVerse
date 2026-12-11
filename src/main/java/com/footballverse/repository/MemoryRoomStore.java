package com.footballverse.repository;

import com.footballverse.model.Room;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Repository
@ConditionalOnProperty(name = "footballverse.storage", havingValue = "memory")
public class MemoryRoomStore implements RoomStore {
    private final ConcurrentHashMap<String, Room> rooms = new ConcurrentHashMap<>();

    public Optional<Room> find(String code) { return Optional.ofNullable(rooms.get(code)); }
    public boolean insert(Room room) { return rooms.putIfAbsent(room.code(), room) == null; }
    public boolean replace(Room before, Room after) { return rooms.replace(before.code(), before, after); }
}
