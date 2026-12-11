package com.footballverse.repository;

import com.footballverse.model.Room;
import java.util.Optional;

public interface RoomStore {
    Optional<Room> find(String code);
    boolean insert(Room room);
    boolean replace(Room before, Room after);
}
