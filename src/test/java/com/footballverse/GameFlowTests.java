package com.footballverse;

import com.footballverse.draft.Availability;
import com.footballverse.draft.DraftEngine;
import com.footballverse.draft.DraftEngine.*;
import com.footballverse.dto.RoomDtos.*;
import com.footballverse.exception.GameError;
import com.footballverse.game.Formations;
import com.footballverse.model.CatalogData.*;
import com.footballverse.model.Room;
import com.footballverse.model.Room.*;
import com.footballverse.repository.MemoryRoomStore;
import com.footballverse.service.HistoricalCatalog;
import com.footballverse.service.RoomService;
import com.footballverse.websocket.RoomPresence;
import org.bson.Document;
import org.springframework.http.HttpStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class GameFlowTests {
    private TestClock clock;
    private RoomService service;
    private DraftEngine draft;
    private HistoricalCatalog catalog;
    private MemoryRoomStore store;

    @BeforeEach
    void setUp() {
        setUp(Competition.WORLD_CUP);
    }

    private void setUp(Competition competition) {
        clock = new TestClock();
        store = new MemoryRoomStore();
        catalog = fixture(competition);
        var availability = new Availability(catalog);
        draft = new DraftEngine(catalog, availability, clock, new Random(21));
        service = new RoomService(store, availability, draft, clock, event -> {});
    }

    @ParameterizedTest(name = "{0}: {1}s remaining after {2} skips")
    @CsvSource({
            "WORLD_CUP, 18, 0", "WORLD_CUP, 12, 1", "WORLD_CUP, 5, 2", "WORLD_CUP, 0, 0",
            "UCL, 18, 0", "UCL, 12, 1", "UCL, 5, 2", "UCL, 0, 0"
    })
    void confirmsAPickAtEachRequiredTiming(Competition competition, int secondsRemaining, int usedSkips) {
        setUp(competition);
        var guests = started(2, competition);
        var host = guests.getFirst();
        var next = guests.getLast();
        long deadline = view(host).dice().deadline();
        assertFalse(view(host).dice().picksOpen());
        clock.now = deadline - 18_000;
        roll(host, Dice.ROLL);
        if (view(host).dice().emergency()) roll(host, Dice.EMERGENCY);
        assertTrue(view(host).dice().picksOpen());
        for (int i = 0; i < usedSkips; i++) {
            clock.now = deadline - (i == 0 ? 13_000 : 6_000);
            roll(host, i == 0 ? Dice.TEAM : Dice.EDITION);
            assertTrue(view(host).dice().picksOpen());
            assertEquals(deadline, view(host).dice().deadline());
        }
        clock.now = secondsRemaining == 0 ? deadline + 60_000 : deadline - secondsRemaining * 1000L;
        var state = view(host);
        assertTrue(state.dice().picksOpen());
        assertEquals(secondsRemaining == 0 ? 0 : 3 - usedSkips, state.dice().skips());
        assertEquals(secondsRemaining > 0, state.dice().anotherTeam());
        assertEquals(secondsRemaining > 0, state.dice().anotherEdition());
        if (secondsRemaining == 0) {
            assertThrows(GameError.class, () -> roll(host, Dice.TEAM));
        }
        if (state.dice().emergency()) {
            roll(host, Dice.EMERGENCY);
            state = view(host);
        }
        var choice = state.dice().draw().players().stream()
                .filter(card -> !card.slots().isEmpty()).findFirst().orElseThrow();
        var committed = service.pick(host.code(), host.token(),
                new Confirm(choice.id(), choice.slots().getFirst(), state.revision()));
        assertEquals(choice.id(), committed.participants().getFirst().picks().getFirst().recordId());
        var following = view(next);
        assertEquals(following.you(), following.dice().activeId());
        assertEquals(1, following.dice().turn());
        assertEquals(3, following.dice().skips());
        assertEquals(clock.now + 20_000, following.dice().deadline());
        assertFalse(following.dice().picksOpen());
        assertNull(following.dice().draw());
    }

    @Test
    void hostCapacityAndReadyRules() {
        assertThrows(GameError.class, () -> service.create(new Create(Competition.WORLD_CUP, Format.FINAL, 4, 30)));
        assertThrows(GameError.class, () -> service.create(new Create(Competition.WORLD_CUP, Format.KNOCKOUT, 6, 30)));
        assertThrows(GameError.class, () -> service.create(new Create(Competition.WORLD_CUP, Format.FINAL, 2, 22)));
        assertThrows(GameError.class, () -> service.create(new Create(Competition.UCL, Format.FINAL, 2, 30)));
        Guest host = create(2);
        assertThrows(GameError.class, () -> service.ready(host.code(), host.token(), new Ready(true, rev(host))));
        assertThrows(GameError.class, () -> service.start(host.code(), host.token(), rev(host)));
        Guest guest = service.join(host.code(), null);
        assertEquals(guest, service.join(host.code(), guest.token()));
        assertThrows(GameError.class, () -> service.join(host.code(), null));
        configure(host, "Host");
        configure(guest, "Guest");
        assertTrue(view(host).canStart());
        assertThrows(GameError.class, () -> service.start(host.code(), guest.token(), rev(host)));
        assertThrows(GameError.class, () -> service.kick(host.code(), guest.token(), view(host).you(), rev(host)));
        service.ready(host.code(), guest.token(), new Ready(false, rev(host)));
        assertFalse(view(host).canStart());
        configure(guest, "Guest");
        service.settings(host.code(), guest.token(), new Settings("Updated", "4-3-3", Style.ATTACKING, rev(host)));
        assertFalse(view(host).participants().getLast().ready());
        service.ready(host.code(), guest.token(), new Ready(true, rev(host)));
        service.kick(host.code(), host.token(), view(guest).you(), rev(host));
        assertThrows(GameError.class, () -> view(guest));
        assertEquals(1, view(host).participants().size());
    }

    @Test
    void rejoinsTheSameDraftSeatAndRejectsUntrustedSessionsAndStaleActions() {
        var host = started(2).getFirst();
        var initial = view(host);
        var presence = new RoomPresence();
        var memberId = initial.you();
        presence.add("first-connection", host.code(), memberId);

        var roll = new Roll(Dice.ROLL, initial.revision());
        service.dice(host.code(), host.token(), roll);
        var drawn = view(host);
        presence.remove("first-connection");
        var disconnected = service.view(host.code(), host.token(), id -> presence.connected(host.code(), id));
        assertFalse(disconnected.participants().getFirst().connected());
        assertEquals(2, disconnected.participants().size());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(GameError.class, () -> service.join(host.code(), null)).status());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(GameError.class,
                () -> service.join(host.code(), "A".repeat(43))).status());

        var resumed = service.join(host.code(), host.token());
        assertEquals(host, resumed);
        presence.add("second-connection", resumed.code(), service.memberId(resumed.code(), resumed.token()));
        var restored = service.view(resumed.code(), resumed.token(), id -> presence.connected(resumed.code(), id));
        assertEquals(memberId, restored.you());
        assertEquals(drawn.revision(), restored.revision());
        assertEquals(drawn.dice(), restored.dice());
        var member = restored.participants().getFirst();
        assertTrue(member.connected());
        assertTrue(member.host());
        assertEquals(drawn.participants().getFirst().formation(), member.formation());
        assertEquals(drawn.participants().getFirst().style(), member.style());
        assertEquals(HttpStatus.CONFLICT, assertThrows(GameError.class,
                () -> service.dice(resumed.code(), resumed.token(), roll)).status());

        var card = restored.dice().draw().players().stream().filter(c -> !c.slots().isEmpty()).findFirst().orElseThrow();
        var pick = new Confirm(card.id(), card.slots().getFirst(), restored.revision());
        service.pick(resumed.code(), resumed.token(), pick);
        var afterPick = view(service.join(resumed.code(), resumed.token()));
        assertEquals(card.id(), afterPick.participants().getFirst().picks().getFirst().recordId());
        assertEquals(1, afterPick.dice().turn());
        assertEquals(HttpStatus.CONFLICT, assertThrows(GameError.class,
                () -> service.pick(resumed.code(), resumed.token(), pick)).status());
    }

    @Test
    void initialRollsVaryAndTimedSkipsShareOneBudget() {
        var guests = started(2);
        var host = guests.getFirst();
        var room = store.find(host.code()).orElseThrow();
        var seen = new HashSet<String>();
        for (int i = 0; i < 60; i++) seen.add(draft.dice(room, Dice.ROLL).squadId());
        assertEquals(4, seen.size());
        var first = new Turn(0, room.turn().deadline(), "A70", 3, false);
        var a = room.update(Phase.DRAFT, room.participants(), first, null);
        var team = draft.dice(a, Dice.TEAM);
        assertEquals("B70", team.squadId());
        assertEquals(2, team.skips());
        var edition = draft.dice(a.update(Phase.DRAFT, a.participants(), team, null), Dice.EDITION);
        assertEquals("B74", edition.squadId());
        assertEquals(1, edition.skips());
        assertEquals(first.deadline(), edition.deadline());
        var locked = draft.dice(a.update(Phase.DRAFT, a.participants(), edition, null), Dice.TEAM);
        assertTrue(locked.locked());
        assertEquals(0, locked.skips());
        assertThrows(GameError.class, () -> draft.dice(a.update(Phase.DRAFT, a.participants(), locked, null), Dice.TEAM));
        var isolated = new HistoricalCatalog(List.of(), List.of(catalog.squad("A70")), catalog.roster("A70"));
        var restricted = new DraftEngine(isolated, new Availability(isolated), clock);
        assertThrows(GameError.class, () -> restricted.dice(a, Dice.TEAM));
        assertThrows(GameError.class, () -> restricted.dice(a, Dice.EDITION));
        assertEquals(3, a.turn().skips());
    }

    @Test
    void expiredDiceAllowOneDefaultRollWithoutAutomaticPick() {
        var guests = started(2);
        Guest host = guests.getFirst(), away = guests.getLast();
        assertThrows(GameError.class, () -> service.kick(host.code(), host.token(), view(away).you(), rev(host)));
        assertThrows(GameError.class, () -> service.join(host.code(), null));
        assertThrows(GameError.class, () -> roll(away, Dice.ROLL));
        long deadline = view(host).dice().deadline();
        clock.now = deadline;
        assertNull(view(host).dice().draw());
        assertEquals(view(host).you(), view(host).dice().activeId());
        roll(host, Dice.ROLL);
        assertTrue(view(host).dice().locked());
        assertEquals(0, view(host).dice().skips());
        assertThrows(GameError.class, () -> roll(host, Dice.ROLL));
        assertThrows(GameError.class, () -> roll(host, Dice.TEAM));
        assertEquals(0, view(host).participants().getFirst().picks().size());
        assertEquals(host, service.join(host.code(), host.token()));
        assertEquals(deadline, view(host).dice().deadline());
    }

    @Test
    void expiresAfterRollAndEmergencyUsesVerifiedCoverage() {
        Guest host = started(2).getFirst();
        roll(host, Dice.ROLL);
        var state = view(host);
        assertFalse(state.dice().locked());
        clock.now = state.dice().deadline() + 1;
        assertTrue(view(host).dice().locked());
        assertThrows(GameError.class, () -> roll(host, Dice.EDITION));
        assertEquals(state.dice().draw().team(), view(host).dice().draw().team());
        var room = store.find(host.code()).orElseThrow();
        var empty = room.update(Phase.DRAFT, room.participants(), new Turn(0, clock.now - 1, "B74", 0, true), null);
        assertTrue(draft.view(empty, draft.active(empty).id()).emergency());
        var next = draft.dice(empty, Dice.EMERGENCY);
        assertNotEquals("B74", next.squadId());
        assertTrue(next.locked());
        assertFalse(draft.view(empty.update(Phase.DRAFT, empty.participants(), next, null), draft.active(empty).id()).emergency());

        var noPlayers = new HistoricalCatalog(List.of(), List.of(catalog.squad("B74")), List.of());
        var invalidDraft = new DraftEngine(noPlayers, new Availability(noPlayers), clock);
        assertTrue(assertThrows(GameError.class, () -> invalidDraft.dice(empty, Dice.EMERGENCY))
                .getMessage().contains("Dataset availability"));
    }

    @Test
    void confirmsOnlyNaturalSlotsAndOnlyOneConcurrentPick() throws Exception {
        var guests = started(2);
        var host = guests.getFirst();
        var room = store.find(host.code()).orElseThrow();
        var a = room.update(Phase.DRAFT, room.participants(), new Turn(0, 0, "A70", 0, true), null);
        assertTrue(store.replace(room, a));
        var dual = draft.view(a, draft.active(a).id()).draw().players().stream().filter(p -> p.id().equals("A70-multi")).findFirst().orElseThrow();
        assertEquals(List.of(0, 2), dual.slots());
        assertThrows(GameError.class, () -> draft.pick(a, dual.id(), 10));
        assertThrows(GameError.class, () -> draft.pick(a, "B70-multi", 0));

        var gate = new CountDownLatch(1);
        try (var threads = Executors.newFixedThreadPool(2)) {
            Callable<Boolean> action = () -> {
                gate.await();
                try {
                    service.pick(host.code(), host.token(), new Confirm(dual.id(), 2, a.revision()));
                    return true;
                } catch (GameError stale) { return false; }
            };
            var one = threads.submit(action);
            var two = threads.submit(action);
            gate.countDown();
            assertNotEquals(one.get(3, TimeUnit.SECONDS), two.get(3, TimeUnit.SECONDS));
        }
        var after = store.find(host.code()).orElseThrow();
        assertEquals(Position.RW, after.participants().getFirst().picks().getFirst().position());
        var otherSeason = after.update(Phase.DRAFT, after.participants(), new Turn(1, 0, "A74", 0, true), null);
        assertEquals(CardStatus.PICKED, draft.view(otherSeason, draft.active(otherSeason).id()).draw().players().stream()
                .filter(p -> p.id().equals("A74-multi")).findFirst().orElseThrow().status());
        assertThrows(GameError.class, () -> draft.pick(otherSeason, "A74-multi", 2));
    }

    @Test
    void confirmsDuringTheCountdownAndRejectsACompetingSkip() throws Exception {
        var guests = started(2);
        var host = guests.getFirst();
        var beforeRoll = store.find(host.code()).orElseThrow();
        long deadline = beforeRoll.turn().deadline();
        var rolled = beforeRoll.update(Phase.DRAFT, beforeRoll.participants(),
                new Turn(0, deadline, "A70", 3, false), null);
        assertTrue(store.replace(beforeRoll, rolled));
        assertFalse(view(host).dice().locked());
        assertTrue(clock.now < deadline);
        assertEquals(Position.RW, draft.pick(rolled, "A70-multi", 2).position());

        var gate = new CountDownLatch(1);
        try (var threads = Executors.newFixedThreadPool(2)) {
            var pick = threads.submit(() -> {
                gate.await();
                try { service.pick(host.code(), host.token(), new Confirm("A70-multi", 2, rolled.revision())); return true; }
                catch (GameError stale) { return false; }
            });
            var skip = threads.submit(() -> {
                gate.await();
                try { service.dice(host.code(), host.token(), new Roll(Dice.TEAM, rolled.revision())); return true; }
                catch (GameError stale) { return false; }
            });
            gate.countDown();
            boolean picked = pick.get(3, TimeUnit.SECONDS);
            assertNotEquals(picked, skip.get(3, TimeUnit.SECONDS));
            var current = view(host);
            if (picked) {
                assertEquals(view(guests.getLast()).you(), current.dice().activeId());
                assertEquals(1, current.dice().turn());
                assertNull(current.dice().draw());
            } else {
                assertEquals("B", current.dice().draw().team());
                assertEquals(2, current.dice().skips());
                assertEquals(deadline, current.dice().deadline());
                assertThrows(GameError.class, () -> service.pick(host.code(), host.token(),
                        new Confirm("A70-multi", 2, current.revision())));
                clock.now = deadline;
                assertTrue(view(host).dice().locked());
                assertThrows(GameError.class, () -> roll(host, Dice.TEAM));
                service.pick(host.code(), host.token(), new Confirm("B70-multi", 2, current.revision()));
                assertEquals(1, view(host).dice().turn());
            }
        }
    }

    @Test
    void roomCreationUsesCompetitionPoolAndKickoffDetectsFormationShortage() {
        var host = create(2);
        var guest = service.join(host.code(), null);
        configure(host, "Host");
        service.settings(guest.code(), guest.token(), new Settings("Guest", "4-4-2", Style.BALANCED, rev(guest)));
        service.ready(guest.code(), guest.token(), new Ready(true, rev(guest)));
        assertTrue(service.options().availability().get(Competition.WORLD_CUP).get(2));
        assertFalse(view(host).canStart());
        assertTrue(view(host).availabilityError().contains("LM needs 1, has 0"));
        assertThrows(GameError.class, () -> service.start(host.code(), host.token(), rev(host)));
        configure(guest, "Guest");
        assertTrue(view(host).canStart());
        service.start(host.code(), host.token(), rev(host));
        assertThrows(GameError.class, () -> service.recover(host.code(), host.token(), rev(host)));
    }

    @ParameterizedTest
    @ValueSource(ints = {2, 4, 8, 16})
    void draftsEveryRoundInJoinOrderAndPersistsResults(int capacity) {
        var guests = started(capacity);
        var ids = guests.stream().map(guest -> view(guest).you()).toList();
        completeDraft(guests, ids);
        var results = view(guests.getFirst());
        assertEquals(Phase.RESULTS, results.phase());
        assertTrue(results.participants().stream().allMatch(p -> p.pickCount() == 11));
        assertTrue(results.participants().stream().allMatch(p -> p.ratings() != null && p.ratings().overall() != null));
        assertTrue(results.participants().stream().filter(p -> !p.id().equals(results.you())).allMatch(p -> p.picks().isEmpty()));
        assertEquals(capacity * 11L, store.find(results.code()).orElseThrow().participants().stream().flatMap(p -> p.picks().stream())
                .map(Pick::playerId).distinct().count());
        var first = results.result().rounds().getFirst().matches();
        for (int i = 0; i < capacity; i += 2) {
            assertEquals(ids.get(i), first.get(i / 2).home().id());
            assertEquals(ids.get(i + 1), first.get(i / 2).away().id());
        }
        assertEquals(capacity - 1, results.result().rounds().stream().mapToInt(round -> round.matches().size()).sum());
        Guest host = guests.getFirst();
        assertEquals(results.result(), view(service.join(host.code(), host.token())).result());
    }

    @ParameterizedTest
    @CsvSource({"WORLD_CUP,2", "WORLD_CUP,4", "WORLD_CUP,8", "WORLD_CUP,16",
            "UCL,2", "UCL,4", "UCL,8", "UCL,16"})
    void draftViewsKeepDrawAndLineupPrivate(Competition competition, int capacity) {
        setUp(competition);
        var guests = started(capacity, competition);
        var active = guests.getFirst();
        roll(active, Dice.ROLL);
        if (view(active).dice().emergency()) roll(active, Dice.EMERGENCY);
        var activeView = view(active);
        var observerView = view(guests.get(1));
        var ownDraw = activeView.dice().draw();
        var publicDraw = observerView.dice().draw();
        assertEquals(ownDraw.team(), publicDraw.team());
        assertEquals(ownDraw.edition(), publicDraw.edition());
        assertEquals(activeView.dice().deadline(), observerView.dice().deadline());
        assertTrue(publicDraw.players().isEmpty());
        assertFalse(observerView.dice().picksOpen());
        assertFalse(observerView.dice().anotherTeam());
        var card = ownDraw.players().stream().filter(p -> !p.slots().isEmpty()).findFirst().orElseThrow();
        service.pick(active.code(), active.token(), new Confirm(card.id(), card.slots().getFirst(), activeView.revision()));

        var other = view(guests.get(1)).participants().getFirst();
        assertEquals(1, other.pickCount());
        assertTrue(other.picks().isEmpty());
        assertNull(other.ratings());
        assertNull(other.formation());
        assertNull(other.style());
        var own = view(active).participants().getFirst();
        assertEquals(card.id(), own.picks().getFirst().recordId());
        assertNotNull(own.ratings().overall());

        var next = guests.get(1);
        roll(next, Dice.ROLL);
        if (view(next).dice().emergency()) roll(next, Dice.EMERGENCY);
        assertFalse(view(next).dice().draw().players().isEmpty());
        assertTrue(view(active).dice().draw().players().isEmpty());
    }

    @ParameterizedTest
    @CsvSource({"WORLD_CUP", "UCL"})
    void rearrangesOwnSeasonPicksDuringEitherTurnAndRefreshesEligibility(Competition competition) {
        setUp(competition);
        var guests = started(2, competition);
        var host = guests.getFirst();
        var away = guests.getLast();
        var before = store.find(host.code()).orElseThrow();
        var flexible = new Pick("multi", "A70-multi", "Flexible", 9, 82, 0, Position.LW);
        var opponentTurn = new Turn(1, before.turn().deadline(), "A70", 2, false);
        var seeded = before.update(Phase.DRAFT, List.of(before.participants().getFirst().picked(flexible),
                before.participants().getLast()), opponentTurn, null);
        assertTrue(store.replace(before, seeded));

        var hostView = view(host);
        assertEquals(List.of(2), hostView.participants().getFirst().rearrangements().get(flexible.recordId()));
        assertTrue(view(away).participants().getFirst().rearrangements().isEmpty());
        assertThrows(GameError.class, () -> service.rearrange(away.code(), away.token(),
                new Rearrange(flexible.recordId(), 2, seeded.revision())));
        assertThrows(GameError.class, () -> service.rearrange(host.code(), host.token(),
                new Rearrange(flexible.recordId(), 10, seeded.revision())));
        var moved = service.rearrange(host.code(), host.token(), new Rearrange(flexible.recordId(), 2, seeded.revision()));
        var expected = new Pick("multi", "A70-multi", "Flexible", 9, 82, 2, Position.RW);
        assertEquals(opponentTurn, moved.turn());
        assertEquals(List.of(expected), moved.participants().getFirst().picks());
        assertEquals(List.of(expected), view(service.join(host.code(), host.token())).participants().getFirst().picks());
        assertThrows(GameError.class, () -> service.rearrange(host.code(), host.token(),
                new Rearrange(flexible.recordId(), 0, seeded.revision())));

        var hostTurn = new Turn(2, opponentTurn.deadline(), "A70", 1, false);
        var following = moved.update(Phase.DRAFT, moved.participants(), hostTurn, null);
        assertTrue(store.replace(moved, following));
        assertEquals(CardStatus.NO_OPEN_SLOT, statusOf(view(host), "A70-RW-0"));
        var movedBack = service.rearrange(host.code(), host.token(), new Rearrange(flexible.recordId(), 0, following.revision()));
        assertEquals(hostTurn, movedBack.turn());
        assertEquals(CardStatus.AVAILABLE, statusOf(view(host), "A70-RW-0"));
        assertEquals(CardStatus.NO_OPEN_SLOT, statusOf(view(host), "A70-LW-0"));
        assertEquals(CardStatus.PICKED, statusOf(view(host), flexible.recordId()));

        var oneWay = new Pick("LW-0", "A70-LW-0", "Left only", 7, 78, 0, Position.LW);
        var first = movedBack.participants().getFirst();
        var incompatible = movedBack.update(Phase.DRAFT,
                List.of(first.withPicks(List.of(expected, oneWay)), movedBack.participants().getLast()), hostTurn, null);
        assertTrue(store.replace(movedBack, incompatible));
        assertThrows(GameError.class, () -> service.rearrange(host.code(), host.token(),
                new Rearrange(expected.recordId(), 0, incompatible.revision())));

        var other = new Pick("multi-swap", "A70-multi-swap", "Second flexible", 7, 78, 0, Position.LW);
        var compatible = incompatible.update(Phase.DRAFT,
                List.of(first.withPicks(List.of(expected, other)), incompatible.participants().getLast()), hostTurn, null);
        assertTrue(store.replace(incompatible, compatible));
        var swapped = service.rearrange(host.code(), host.token(), new Rearrange(expected.recordId(), 0, compatible.revision()));
        assertEquals(hostTurn, swapped.turn());
        assertEquals(List.of(flexible, new Pick("multi-swap", "A70-multi-swap", "Second flexible", 7, 78, 2, Position.RW)),
                swapped.participants().getFirst().picks());
        assertTrue(view(away).participants().getFirst().picks().isEmpty());
    }

    private CardStatus statusOf(View state, String recordId) {
        return state.dice().draw().players().stream().filter(card -> card.id().equals(recordId)).findFirst().orElseThrow().status();
    }

    @ParameterizedTest
    @ValueSource(ints = {2, 4})
    void leavesCompletedRoomsAndJoinsRematchesWithoutChangingResults(int capacity) throws Exception {
        var guests = started(capacity);
        var ids = guests.stream().map(guest -> view(guest).you()).toList();
        var host = guests.getFirst();
        var guest = guests.get(1);
        assertThrows(GameError.class, () -> service.leaveCompleted(host.code(), host.token()));
        completeDraft(guests, ids);
        var original = view(host);
        var completedPick = original.participants().getFirst().picks().getFirst();
        assertThrows(GameError.class, () -> service.rearrange(host.code(), host.token(),
                new Rearrange(completedPick.recordId(), 0, original.revision())));
        assertThrows(GameError.class, () -> service.rematch(guest.code(), guest.token()));

        Guest rematch;
        try (var threads = Executors.newFixedThreadPool(2)) {
            var create = threads.submit(() -> service.rematch(host.code(), host.token()));
            var retry = threads.submit(() -> service.rematch(host.code(), host.token()));
            rematch = create.get();
            assertEquals(rematch, retry.get());
        }
        assertNotEquals(host.code(), rematch.code());
        assertEquals(host.token(), rematch.token());
        var lobby = view(rematch);
        assertEquals(Phase.LOBBY, lobby.phase());
        assertEquals(original.you(), lobby.you());
        assertEquals(original.competition(), lobby.competition());
        assertEquals(original.format(), lobby.format());
        assertEquals(original.capacity(), lobby.capacity());
        assertEquals(original.seconds(), lobby.seconds());
        assertEquals(1, lobby.participants().size());
        assertNull(lobby.dice());
        assertNull(lobby.result());
        assertEquals(original.result(), view(guest).result());
        assertEquals(rematch.code(), view(guest).rematchCode());

        var joined = service.rematch(guest.code(), guest.token());
        assertEquals(rematch.code(), joined.code());
        assertEquals(ids.get(1), view(joined).you());
        assertTrue(view(rematch).participants().stream().allMatch(p -> p.picks().isEmpty() && !p.ready()));
        service.leaveCompleted(host.code(), host.token());
        service.leaveCompleted(host.code(), host.token());
        assertThrows(GameError.class, () -> view(host));
        assertThrows(GameError.class, () -> service.memberId(host.code(), host.token()));
        assertTrue(view(rematch).participants().getFirst().host());
        assertEquals(original.result(), view(guest).result());
        service.leaveCompleted(guest.code(), guest.token());
        assertThrows(GameError.class, () -> view(guest));
        assertEquals(2, view(rematch).participants().size());
        var saved = store.find(host.code()).orElseThrow();
        assertEquals(original.result(), saved.result());
        assertEquals(capacity, saved.participants().size());
        assertEquals(Set.of(ids.get(0), ids.get(1)), saved.departed());
    }

    private void completeDraft(List<Guest> guests, List<String> ids) {
        int capacity = guests.size();
        for (int i = 0; i < 11 * capacity; i++) {
            Guest active = guests.get(i % capacity);
            var state = view(active);
            assertEquals(i, state.dice().turn());
            assertEquals(ids.get(i % capacity), state.dice().activeId());
            clock.now = state.dice().deadline() + 1;
            roll(active, Dice.ROLL);
            if (view(active).dice().emergency()) roll(active, Dice.EMERGENCY);
            var drawn = view(active);
            var card = drawn.dice().draw().players().stream().filter(p -> !p.slots().isEmpty()).findFirst().orElseThrow();
            service.pick(active.code(), active.token(), new Confirm(card.id(), card.slots().getFirst(), drawn.revision()));
        }
    }

    private Guest create(int size) {
        return create(size, Competition.WORLD_CUP);
    }

    private Guest create(int size, Competition competition) {
        return service.create(new Create(competition, size == 2 ? Format.FINAL : Format.KNOCKOUT, size, 20));
    }

    private List<Guest> started(int size) {
        return started(size, Competition.WORLD_CUP);
    }

    private List<Guest> started(int size, Competition competition) {
        var guests = new ArrayList<Guest>();
        guests.add(create(size, competition));
        for (int i = 1; i < size; i++) guests.add(service.join(guests.getFirst().code(), null));
        for (int i = 0; i < size; i++) configure(guests.get(i), "Player " + (i + 1));
        var host = guests.getFirst();
        service.start(host.code(), host.token(), rev(host));
        return guests;
    }

    private void configure(Guest guest, String name) {
        service.settings(guest.code(), guest.token(), new Settings(name, "4-3-3", Style.BALANCED, rev(guest)));
        service.ready(guest.code(), guest.token(), new Ready(true, rev(guest)));
    }
    private View view(Guest guest) { return service.view(guest.code(), guest.token(), unused -> false); }
    private long rev(Guest guest) { return store.find(guest.code()).orElseThrow().revision(); }
    private void roll(Guest guest, Dice action) {
        service.dice(guest.code(), guest.token(), new Roll(action, rev(guest)));
    }

    private static HistoricalCatalog fixture(Competition competition) {
        var squads = List.of(squad("A70", "A", "1970", competition), squad("A74", "A", "1974", competition),
                squad("B70", "B", "1970", competition), squad("B74", "B", "1974", competition));
        var players = new ArrayList<SeasonPlayer>();
        var positions = new LinkedHashSet<>(Availability.positions("4-3-3"));
        for (var squad : squads.subList(0, 3)) {
            for (var position : positions) {
                int count = Collections.frequency(Availability.positions("4-3-3"), position) * 16;
                for (int i = 0; i < count; i++) players.add(player(squad, position + "-" + i, Set.of(position)));
            }
            players.add(player(squad, "multi", Set.of(Position.LW, Position.RW)));
            players.add(player(squad, "multi-swap", Set.of(Position.LW, Position.RW)));
        }
        return new HistoricalCatalog(List.of(), squads, players);
    }
    private static Squad squad(String id, String team, String edition, Competition competition) {
        return new Squad(id, competition, team, team, team, edition, null);
    }
    private static SeasonPlayer player(Squad squad, String id, Set<Position> positions) {
        return new SeasonPlayer(squad.id() + "-" + id, squad.id(), squad.competition(), id, id,
                id, 9, 82, positions, positions.stream().map(Enum::name).toList(), true, new Document());
    }

    @Test
    void indexedEligibilityAgreesWithExhaustiveAssignments() {
        var random = new Random(109);
        var roles = List.of(Position.LW, Position.ST, Position.RW, Position.AM);
        var squad = squad("TEST", "A", "1970", Competition.WORLD_CUP);
        for (int sample = 0; sample < 120; sample++) {
            var players = new ArrayList<SeasonPlayer>();
            var picked = new HashSet<String>();
            for (int i = 0; i < 7; i++) {
                var positions = EnumSet.noneOf(Position.class);
                roles.forEach(role -> { if (random.nextBoolean()) positions.add(role); });
                var player = player(squad, "player-" + i, positions);
                players.add(player);
                if (random.nextInt(4) == 0) picked.add(player.playerId());
            }
            var needs = random.ints(random.nextInt(1, 7), 0, roles.size()).mapToObj(roles::get).toList();
            var availability = new Availability(new HistoricalCatalog(List.of(), List.of(squad), players));
            assertEquals(exhaustiveMatch(needs, players, picked, 0),
                    availability.canFill(Competition.WORLD_CUP, needs, picked), "case " + sample);
        }
    }

    private boolean exhaustiveMatch(List<Position> needs, List<SeasonPlayer> players, Set<String> used, int slot) {
        if (slot == needs.size()) return true;
        for (var player : players) {
            if (!player.positions().contains(needs.get(slot)) || !used.add(player.playerId())) continue;
            boolean possible = exhaustiveMatch(needs, players, used, slot + 1);
            used.remove(player.playerId());
            if (possible) return true;
        }
        return false;
    }

    static class TestClock extends Clock {
        long now = 1_000_000;
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return Instant.ofEpochMilli(now); }
    }
}
