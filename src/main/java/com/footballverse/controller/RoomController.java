package com.footballverse.controller;

import com.footballverse.dto.RoomDtos.*;
import com.footballverse.exception.GameError;
import com.footballverse.model.Room;
import com.footballverse.service.RoomService;
import com.footballverse.websocket.RoomPresence;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/rooms")
public class RoomController {
    private final RoomService rooms;
    private final RoomPresence presence;

    public RoomController(RoomService rooms, RoomPresence presence) {
        this.rooms = rooms;
        this.presence = presence;
    }

    @ModelAttribute
    public void noCache(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    }

    @GetMapping("/options")
    public Options options() { return rooms.options(); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Guest create(@Valid @RequestBody Create data) { return rooms.create(data); }

    @PostMapping("/{code}/join")
    public Guest join(@PathVariable String code, @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String header) {
        String guest = token(header);
        if (header != null && guest == null) throw GameError.forbidden("Invalid guest session.");
        return rooms.join(code, guest);
    }

    @GetMapping("/{code}")
    public View view(@PathVariable String code, @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String header) {
        return rooms.view(code, token(header), memberId -> presence.connected(code, memberId));
    }

    @PostMapping("/{code}/leave")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leave(@PathVariable String code, @RequestHeader(HttpHeaders.AUTHORIZATION) String header) {
        rooms.leaveCompleted(code, token(header));
    }

    @PostMapping("/{code}/rematch")
    public Guest rematch(@PathVariable String code, @RequestHeader(HttpHeaders.AUTHORIZATION) String header) {
        return rooms.rematch(code, token(header));
    }

    @PutMapping("/{code}/settings")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void settings(@PathVariable String code, @RequestHeader(HttpHeaders.AUTHORIZATION) String header,
                         @Valid @RequestBody Settings data) { rooms.settings(code, token(header), data); }

    @PutMapping("/{code}/ready")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void ready(@PathVariable String code, @RequestHeader(HttpHeaders.AUTHORIZATION) String header,
                      @Valid @RequestBody Ready data) { rooms.ready(code, token(header), data); }

    @PostMapping("/{code}/kick/{participant}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void kick(@PathVariable String code, @PathVariable String participant, @RequestHeader(HttpHeaders.AUTHORIZATION) String header,
                     @Valid @RequestBody Revision data) { rooms.kick(code, token(header), participant, data.revision()); }

    @PostMapping("/{code}/start")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void start(@PathVariable String code, @RequestHeader(HttpHeaders.AUTHORIZATION) String header,
                      @Valid @RequestBody Revision data) { rooms.start(code, token(header), data.revision()); }

    @PostMapping("/{code}/recover")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void recover(@PathVariable String code, @RequestHeader(HttpHeaders.AUTHORIZATION) String header,
                        @Valid @RequestBody Revision data) { rooms.recover(code, token(header), data.revision()); }

    @PostMapping("/{code}/dice")
    public ResponseEntity<View> dice(@PathVariable String code, @RequestHeader(HttpHeaders.AUTHORIZATION) String header,
                                     @RequestParam(defaultValue = "false") boolean snapshot,
                                     @Valid @RequestBody Roll data) {
        String guest = token(header);
        return draftResponse(rooms.dice(code, guest, data), guest, snapshot);
    }

    @PostMapping("/{code}/pick")
    public ResponseEntity<View> pick(@PathVariable String code, @RequestHeader(HttpHeaders.AUTHORIZATION) String header,
                                     @RequestParam(defaultValue = "false") boolean snapshot,
                                     @Valid @RequestBody Confirm data) {
        String guest = token(header);
        return draftResponse(rooms.pick(code, guest, data), guest, snapshot);
    }

    @PostMapping("/{code}/rearrange")
    public ResponseEntity<View> rearrange(@PathVariable String code, @RequestHeader(HttpHeaders.AUTHORIZATION) String header,
                                          @Valid @RequestBody Rearrange data) {
        String guest = token(header);
        return draftResponse(rooms.rearrange(code, guest, data), guest, true);
    }

    private ResponseEntity<View> draftResponse(Room room, String token, boolean snapshot) {
        if (!snapshot) return ResponseEntity.noContent().build();
        return ResponseEntity.ok(rooms.view(room, token, memberId -> presence.connected(room.code(), memberId)));
    }

    public static String token(String header) {
        return header != null && header.startsWith("Bearer ") ? header.substring(7) : null;
    }
}
