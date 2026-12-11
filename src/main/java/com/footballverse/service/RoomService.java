package com.footballverse.service;

import com.footballverse.draft.Availability;
import com.footballverse.draft.DraftEngine;
import com.footballverse.dto.RoomDtos.*;
import com.footballverse.exception.GameError;
import com.footballverse.game.Formations;
import com.footballverse.model.CatalogData.Competition;
import com.footballverse.model.Room;
import com.footballverse.model.Room.*;
import com.footballverse.repository.RoomStore;
import com.footballverse.simulation.MatchEngine;
import com.footballverse.simulation.TeamRatings;
import com.footballverse.tournament.Tournament;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.*;
import java.util.function.BiFunction;

@Service
public class RoomService {
    public record Changed(String code, Long revision, Long newDeadline) {
        public Changed(String code) { this(code, null, null); }
    }
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private final RoomStore store;
    private final Availability availability;
    private final DraftEngine draft;
    private final Clock clock;
    private final ApplicationEventPublisher events;
    private final SecureRandom random = new SecureRandom();

    public RoomService(RoomStore store, Availability availability, DraftEngine draft,
                       Clock clock, ApplicationEventPublisher events) {
        this.store = store;
        this.availability = availability;
        this.draft = draft;
        this.clock = clock;
        this.events = events;
    }

    public Options options() {
        var modes = new EnumMap<Competition, Map<Integer, Boolean>>(Competition.class);
        for (var competition : Competition.values()) {
            var formats = new LinkedHashMap<Integer, Boolean>();
            for (int size : List.of(2, 4, 8, 16)) formats.put(size, availability.poolSize(competition).supports(size));
            modes.put(competition, formats);
        }
        return new Options(Formations.ALL, modes);
    }

    public Guest create(Create data) {
        if (data.competition() == null || data.format() == null ||
                (data.format() == Format.FINAL && data.capacity() != 2) ||
                (data.format() == Format.KNOCKOUT && !List.of(4, 8, 16).contains(data.capacity())) ||
                !List.of(20, 30, 60).contains(data.seconds())) throw GameError.invalid("Choose a valid room format and timer.");
        var pool = availability.poolSize(data.competition());
        if (!pool.supports(data.capacity())) {
            throw GameError.conflict("Dataset availability: %d seats need %d goalkeepers and %d outfield players. The archive has %d goalkeepers, %d outfield players and %d distinct players in total."
                    .formatted(data.capacity(), data.capacity(), 10 * data.capacity(), pool.goalkeepers(), pool.outfield(), pool.total()));
        }
        String token = token();
        var host = participant(token, 1, availability.suggestedFormation(data.competition(), data.capacity(), 0));
        for (int attempt = 0; attempt < 10; attempt++) {
            String code = roomCode();
            var room = new Room(code, 0, data.competition(), data.format(), data.capacity(), data.seconds(),
                    Phase.LOBBY, List.of(host), null, null);
            if (store.insert(room)) {
                events.publishEvent(new Changed(code));
                return new Guest(code, token);
            }
        }
        throw GameError.conflict("Could not reserve a room code. Try again.");
    }

    public Guest join(String code, String existingToken) {
        if (existingToken != null) {
            Room room = room(code);
            requireMember(room, existingToken);
            return new Guest(room.code(), existingToken);
        }
        String newToken = token();
        for (int attempt = 0; attempt < 16; attempt++) {
            Room room = room(code);
            if (room.phase() != Phase.LOBBY) {
                throw GameError.forbidden("This room has already started. Rejoin with your saved guest session.");
            }
            int number = room.participants().size() + 1;
            if (number > room.capacity()) throw GameError.conflict("The room is full.");
            var next = new ArrayList<>(room.participants());
            next.add(participant(newToken, number,
                    availability.suggestedFormation(room.competition(), room.capacity(), number - 1)));
            if (save(room, room.update(Phase.LOBBY, next, null, null))) return new Guest(room.code(), newToken);
        }
        throw GameError.conflict("The room changed while joining. Try again.");
    }

    public String memberId(String code, String token) {
        return requireMember(room(code), token).id();
    }

    public View view(String code, String token, java.util.function.Predicate<String> connected) {
        return view(room(code), token, connected);
    }

    public View view(Room room, String token, java.util.function.Predicate<String> connected) {
        var viewer = requireMember(room, token);
        String memberId = viewer.id();
        var draftView = room.phase() == Phase.DRAFT ? draft.view(room, viewer) : null;
        var host = room.participants().getFirst().id();
        var members = room.participants().stream().map(p -> {
            boolean ownTeam = memberId.equals(p.id());
            boolean showSettings = ownTeam || room.phase() == Phase.LOBBY;
            var picks = !ownTeam ? List.<Pick>of() : room.phase() == Phase.DRAFT ? draft.refreshRatings(p.picks()) : p.picks();
            var ratings = room.phase() == Phase.RESULTS ? TeamRatings.from(p.picks()) : ownTeam ? TeamRatings.from(picks) : null;
            return new Member(p.id(), p.name(), showSettings ? p.formation() : null, showSettings ? p.style() : null,
                    p.configured(), p.ready(), host.equals(p.id()), !room.departed().contains(p.id()) && connected.test(p.id()),
                    p.picks().size(), picks, ratings,
                    ownTeam && draftView != null ? draftView.rearrangements() : Map.of());
        }).toList();
        boolean filled = room.phase() == Phase.LOBBY && room.participants().size() == room.capacity();
        String availabilityError = draftView != null ? draftView.availabilityError()
                : filled ? formationError(room) : null;
        return new View(room.code(), room.revision(), clock.millis(), memberId, room.competition(), room.format(),
                room.capacity(), room.seconds(), room.phase(), members,
                filled && availabilityError == null && room.participants().stream().allMatch(Participant::ready),
                availabilityError, draftView == null ? null : draftView.dice(), room.result(), room.rematchCode(),
                draft.pickPortraits(viewer.picks()));
    }

    public void leaveCompleted(String code, String token) {
        for (int attempt = 0; attempt < 16; attempt++) {
            Room room = room(code);
            Participant member = findMember(room, token);
            if (member == null) throw GameError.forbidden("This guest session is no longer in the room.");
            completed(room);
            if (room.departed().contains(member.id()) || save(room, room.depart(member.id()))) return;
        }
        throw GameError.conflict("The room changed while leaving. Try again.");
    }

    public Guest rematch(String code, String token) {
        for (int attempt = 0; attempt < 16; attempt++) {
            Room completed = room(code);
            Participant member = requireMember(completed, token);
            completed(completed);
            if (completed.rematchCode() == null) {
                host(completed, member);
                String nextCode = roomCode();
                if (store.find(nextCode).isPresent()) continue;
                var reserved = completed.openRematch(nextCode);
                if (!save(completed, reserved)) continue;
                completed = reserved;
            }
            var fresh = completed.freshLobby();
            if (store.find(fresh.code()).isEmpty()) store.insert(fresh);
            Room next = room(fresh.code());
            if (!completed.code().equals(next.rematchOf())) {
                throw GameError.conflict("This rematch room could not be reserved.");
            }
            if (activeMember(next, token) != null) return new Guest(next.code(), token);
            lobby(next);
            if (next.participants().size() >= next.capacity()) throw GameError.conflict("The rematch room is full.");
            var participants = new ArrayList<>(next.participants());
            participants.add(member.resetDraft());
            if (save(next, next.update(Phase.LOBBY, participants, null, null))) return new Guest(next.code(), token);
        }
        throw GameError.conflict("The room changed while joining the rematch. Try again.");
    }

    public void settings(String code, String token, Settings data) {
        if (data.name() == null || data.name().isBlank() || !Formations.ALL.containsKey(data.formation()) || data.style() == null) {
            throw GameError.invalid("Enter a name and choose a valid formation and style.");
        }
        mutate(code, token, data.revision(), (room, me) -> {
            lobby(room);
            return updateMember(room, me, me.settings(data.name().strip(), data.formation(), data.style()));
        });
    }

    public void ready(String code, String token, Ready data) {
        mutate(code, token, data.revision(), (room, me) -> {
            lobby(room);
            if (data.ready() && !me.configured()) throw GameError.conflict("Save your team settings before marking ready.");
            return updateMember(room, me, me.ready(data.ready()));
        });
    }

    public void kick(String code, String token, String target, long revision) {
        mutate(code, token, revision, (room, me) -> {
            lobby(room);
            host(room, me);
            if (me.id().equals(target)) throw GameError.invalid("The host cannot kick themselves.");
            var remaining = room.participants().stream().filter(p -> !p.id().equals(target)).toList();
            if (remaining.size() == room.participants().size()) throw GameError.invalid("That participant has already left.");
            return room.update(Phase.LOBBY, remaining, null, null);
        });
    }

    public void start(String code, String token, long revision) {
        mutate(code, token, revision, (room, me) -> {
            lobby(room);
            host(room, me);
            if (room.participants().size() != room.capacity() || room.participants().stream().anyMatch(p -> !p.ready())) {
                throw GameError.conflict("Fill every seat and wait for all participants to be ready.");
            }
            String error = formationError(room);
            if (error != null) throw GameError.conflict(error);
            return room.update(Phase.DRAFT, room.participants(), draft.start(0, room.seconds()), null);
        });
    }

    public Room dice(String code, String token, Roll data) {
        return mutate(code, token, data.revision(), (room, me) -> {
            active(room, me);
            return room.update(Phase.DRAFT, room.participants(), draft.dice(room, data.action()), null);
        });
    }

    public void recover(String code, String token, long revision) {
        mutate(code, token, revision, (room, me) -> {
            host(room, me);
            if (room.phase() != Phase.DRAFT || draft.recoveryMessage(room) == null) {
                throw GameError.conflict("The current draft can still continue.");
            }
            return room.update(Phase.LOBBY, room.participants().stream().map(Participant::resetDraft).toList(), null, null);
        });
    }

    public Room pick(String code, String token, Confirm data) {
        return mutate(code, token, data.revision(), (room, me) -> {
            active(room, me);
            var next = new ArrayList<>(room.participants());
            next.set(next.indexOf(me), me.picked(draft.pick(room, data.recordId(), data.slot())));
            if (next.stream().allMatch(p -> p.picks().size() == 11)) {
                var teams = next.stream().map(p -> p.withPicks(draft.refreshRatings(p.picks()))).toList();
                return room.update(Phase.RESULTS, teams, null, Tournament.play(teams, new MatchEngine(random)));
            }
            return room.update(Phase.DRAFT, next, draft.start(room.turn().number() + 1, room.seconds()), null);
        });
    }

    public Room rearrange(String code, String token, Rearrange data) {
        return mutate(code, token, data.revision(), (room, me) -> {
            if (room.phase() != Phase.DRAFT) throw GameError.conflict("Positions can only be rearranged during the draft.");
            var next = new ArrayList<>(room.participants());
            next.set(next.indexOf(me), me.withPicks(draft.rearrange(room, me, data.recordId(), data.slot())));
            return room.update(Phase.DRAFT, next, room.turn(), null);
        });
    }

    private String formationError(Room room) {
        var allSlots = room.participants().stream().flatMap(p -> Availability.positions(p.formation()).stream()).toList();
        if (availability.canFill(room.competition(), allSlots, Set.of())) return null;
        var shortages = availability.shortages(room.competition(), allSlots, Set.of());
        String detail = shortages.isEmpty()
                ? "Several slots compete for the same verified footballers."
                : String.join("; ", shortages) + ".";
        return "Dataset availability: " + detail + " Change the selected formations and mark ready again.";
    }

    private Room updateMember(Room room, Participant before, Participant after) {
        var next = new ArrayList<>(room.participants());
        next.set(next.indexOf(before), after);
        return room.update(Phase.LOBBY, next, null, null);
    }

    private Room mutate(String code, String token, long expected, BiFunction<Room, Participant, Room> update) {
        Room before = room(code);
        Participant member = requireMember(before, token);
        if (before.revision() != expected) {
            throw GameError.conflict("The room has changed. Check the latest state and try again.");
        }
        Room after = update.apply(before, member);
        if (!save(before, after)) throw GameError.conflict("The room has changed. Check the latest state and try again.");
        return after;
    }

    private boolean save(Room before, Room after) {
        boolean saved = store.replace(before, after);
        if (saved) {
            boolean newTurn = after.turn() != null &&
                    (before.turn() == null || before.turn().number() != after.turn().number());
            events.publishEvent(new Changed(after.code(), after.revision(), newTurn ? after.turn().deadline() : null));
        }
        return saved;
    }

    private Room room(String code) {
        return store.find(code.toUpperCase(Locale.ROOT))
                .orElseThrow(() -> new GameError(HttpStatus.NOT_FOUND, "Room code not found."));
    }

    private Participant requireMember(Room room, String token) {
        var participant = activeMember(room, token);
        if (participant == null) throw GameError.forbidden("This guest session is no longer in the room.");
        return participant;
    }

    private Participant activeMember(Room room, String token) {
        var participant = findMember(room, token);
        return participant == null || room.departed().contains(participant.id()) ? null : participant;
    }

    private Participant findMember(Room room, String token) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) return null;
        String digest = hash(token);
        return room.participants().stream().filter(p -> p.credentialHash().equals(digest)).findFirst().orElse(null);
    }

    private void lobby(Room room) {
        if (room.phase() != Phase.LOBBY) throw GameError.conflict("Drafting has already started.");
    }

    private void completed(Room room) {
        if (room.phase() != Phase.RESULTS) throw GameError.conflict("This action is available after results.");
    }

    private void host(Room room, Participant me) {
        if (!room.participants().getFirst().id().equals(me.id())) throw GameError.forbidden("Only the host can do that.");
    }

    private void active(Room room, Participant me) {
        if (room.phase() != Phase.DRAFT || !draft.active(room).id().equals(me.id())) {
            throw GameError.forbidden("Only the active participant can take a draft action.");
        }
    }

    private Participant participant(String token, int number, String formation) {
        return new Participant(UUID.randomUUID().toString(), hash(token), "Guest " + number,
                formation, Style.BALANCED, false, false, List.of());
    }

    private String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private String token() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String roomCode() {
        var code = new StringBuilder(8);
        for (int i = 0; i < 8; i++) code.append(CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length())));
        return code.toString();
    }
}
