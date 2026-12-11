package com.footballverse.draft;

import com.footballverse.exception.GameError;
import com.footballverse.game.Formations;
import com.footballverse.model.CatalogData.*;
import com.footballverse.model.Room;
import com.footballverse.model.Room.*;
import com.footballverse.service.HistoricalCatalog;
import com.footballverse.service.PortraitCatalog;
import org.springframework.stereotype.Component;
import java.time.Clock;
import java.security.SecureRandom;
import java.util.*;
import java.util.random.RandomGenerator;
import java.util.stream.Collectors;

@Component
public class DraftEngine {
    public enum Dice { ROLL, TEAM, EDITION, EMERGENCY }
    public enum CardStatus { AVAILABLE, PICKED, NO_OPEN_SLOT, UNVERIFIED, NEEDED_ELSEWHERE }
    public record Card(String id, String name, Integer number, int rating, List<String> positions,
                       CardStatus status, List<Integer> slots, List<String> portraits) {}
    public record Draw(String team, String teamCode, String edition, List<Card> players) {}
    public record DiceView(int turn, String activeId, long deadline, int skips, boolean locked,
                           boolean picksOpen, boolean anotherTeam, boolean anotherEdition, boolean emergency, Draw draw) {}

    private final HistoricalCatalog catalog;
    private final PortraitCatalog portraits;
    private final Availability availability;
    private final Clock clock;
    private final RandomGenerator random;

    @org.springframework.beans.factory.annotation.Autowired
    public DraftEngine(HistoricalCatalog catalog, Availability availability, Clock clock, PortraitCatalog portraits) {
        this(catalog, availability, clock, new SecureRandom(), portraits);
    }

    public DraftEngine(HistoricalCatalog catalog, Availability availability, Clock clock) {
        this(catalog, availability, clock, new PortraitCatalog());
    }

    public DraftEngine(HistoricalCatalog catalog, Availability availability, Clock clock, RandomGenerator random) {
        this(catalog, availability, clock, random, new PortraitCatalog());
    }

    private DraftEngine(HistoricalCatalog catalog, Availability availability, Clock clock, RandomGenerator random,
                        PortraitCatalog portraits) {
        this.catalog = catalog;
        this.portraits = portraits;
        this.availability = availability;
        this.clock = clock;
        this.random = random;
    }

    public Turn start(int number, int seconds) {
        return new Turn(number, clock.millis() + seconds * 1000L, null, 3, false);
    }

    public Participant active(Room room) {
        return room.participants().get(room.turn().number() % room.participants().size());
    }

    public String recoveryMessage(Room room) {
        var context = context(room);
        if (availability.canFill(room.competition(), context.needs, context.picked)) return null;
        var missing = availability.shortages(room.competition(), context.needs, context.picked);
        String detail = missing.isEmpty() ? "Remaining positions share too few distinct players." : String.join("; ", missing) + ".";
        return "Dataset availability: " + detail + " The host can return the room to the lobby and change formations.";
    }

    private boolean timedOut(Turn turn) { return clock.millis() >= turn.deadline(); }

    public Turn dice(Room room, Dice action) {
        Turn turn = room.turn();
        Squad current = catalog.squad(turn.squadId());
        boolean timedOut = timedOut(turn);
        return switch (action) {
            case ROLL -> {
                if (current != null) throw GameError.conflict("The initial dice have already been rolled.");
                Squad squad = choose(catalog.squads(room.competition()));
                yield new Turn(turn.number(), turn.deadline(), squad.id(), timedOut ? 0 : 3, timedOut);
            }
            case TEAM, EDITION -> {
                if (current == null || turn.locked() || timedOut || turn.skips() == 0) {
                    throw GameError.conflict("Normal skips are closed for this turn.");
                }
                Squad squad = choose(catalog.alternatives(current, action == Dice.TEAM));
                int remaining = turn.skips() - 1;
                yield new Turn(turn.number(), turn.deadline(), squad.id(), remaining, remaining == 0);
            }
            case EMERGENCY -> {
                if (current == null) throw GameError.conflict("Roll the initial dice first.");
                var context = context(room);
                if (catalog.roster(current.id()).stream().anyMatch(p -> !context.slots(p).isEmpty())) {
                    throw GameError.conflict("The current squad already contains a selectable footballer.");
                }
                String unavailable = recoveryMessage(room);
                if (unavailable != null) throw GameError.conflict(unavailable);
                var playable = catalog.squads(room.competition()).stream()
                        .filter(s -> !s.id().equals(current.id()))
                        .filter(s -> catalog.roster(s.id()).stream().anyMatch(p -> !context.slots(p).isEmpty()))
                        .toList();
                Squad squad = choose(playable);
                yield new Turn(turn.number(), turn.deadline(), squad.id(), timedOut ? 0 : turn.skips(),
                        turn.locked() || timedOut);
            }
        };
    }

    private Squad choose(List<Squad> squads) {
        if (squads.isEmpty()) throw GameError.conflict("No alternative historical squad is available.");
        return squads.get(random.nextInt(squads.size()));
    }

    public Pick pick(Room room, String recordId, int slotId) {
        var turn = room.turn();
        if (!picksOpen(turn)) {
            throw GameError.conflict("Roll the dice before selecting a footballer.");
        }
        var record = catalog.roster(turn.squadId()).stream().filter(p -> p.id().equals(recordId)).findFirst()
                .orElseThrow(() -> GameError.invalid("That footballer is outside the drawn squad."));
        if (!context(room).slots(record).contains(slotId)) {
            throw GameError.conflict("That footballer cannot occupy this slot. Check the current squad and available positions.");
        }
        Position position = Formations.ALL.get(active(room).formation()).get(slotId).position();
        return new Pick(record.playerId(), record.id(), record.name(), record.number(), record.rating(), slotId, position);
    }

    public List<Pick> refreshRatings(List<Pick> picks) {
        return picks.stream().map(pick -> {
            var rating = catalog.seasonRating(pick.recordId(), pick.rating());
            return rating == pick.rating() ? pick : new Pick(pick.playerId(), pick.recordId(), pick.name(),
                    pick.number(), rating, pick.slot(), pick.position());
        }).toList();
    }

    public Map<String, List<Integer>> rearrangements(Room room, Participant participant) {
        if (participant.picks().isEmpty()) return Map.of();
        var formation = Formations.ALL.get(participant.formation());
        var occupied = participant.picks().stream().collect(Collectors.toMap(Pick::slot, pick -> pick));
        var context = context(room);
        var options = new HashMap<String, List<Integer>>();
        for (var pick : participant.picks()) {
            var positions = catalog.seasonPositions(pick.recordId(), room.competition());
            var source = formation.get(pick.slot()).position();
            var targets = formation.stream().filter(slot -> slot.id() != pick.slot() && positions.contains(slot.position()))
                    .filter(slot -> {
                        var other = occupied.get(slot.id());
                        return other != null
                                ? catalog.seasonPositions(other.recordId(), room.competition()).contains(source)
                                : context.preservesMove(source, slot.position());
                    }).map(Formations.Slot::id).toList();
            if (!targets.isEmpty()) options.put(pick.recordId(), targets);
        }
        return options;
    }

    public List<Pick> rearrange(Room room, Participant participant, String recordId, int targetSlot) {
        if (!rearrangements(room, participant).getOrDefault(recordId, List.of()).contains(targetSlot)) {
            throw GameError.conflict("Those players cannot move to these positions. Choose a highlighted slot.");
        }
        var formation = Formations.ALL.get(participant.formation());
        var source = participant.picks().stream().filter(pick -> pick.recordId().equals(recordId)).findFirst().orElseThrow();
        return participant.picks().stream().map(pick -> {
            if (pick.slot() == source.slot()) return move(pick, formation.get(targetSlot));
            if (pick.slot() == targetSlot) return move(pick, formation.get(source.slot()));
            return pick;
        }).toList();
    }

    private Pick move(Pick pick, Formations.Slot slot) {
        return new Pick(pick.playerId(), pick.recordId(), pick.name(), pick.number(), pick.rating(), slot.id(), slot.position());
    }

    public DiceView view(Room room, String memberId) {
        var turn = room.turn();
        var current = catalog.squad(turn.squadId());
        String activeId = active(room).id();
        boolean activeViewer = activeId.equals(memberId);
        boolean expired = timedOut(turn);
        boolean locked = activeViewer && (turn.locked() || (expired && current != null));
        boolean skipsOpen = activeViewer && current != null && !locked && !expired && turn.skips() > 0;
        Draw draw = null;
        boolean emergency = false;
        if (current != null) {
            List<Card> cards = List.of();
            if (activeViewer) {
                var context = context(room);
                cards = catalog.roster(current.id()).stream().map(context::card).toList();
                emergency = cards.stream().noneMatch(card -> card.status() == CardStatus.AVAILABLE);
            }
            draw = new Draw(current.team(), current.teamCode(), current.edition(), cards);
        }
        return new DiceView(turn.number(), activeId, turn.deadline(), !activeViewer || expired ? 0 : turn.skips(),
                locked, activeViewer && picksOpen(turn), skipsOpen && !catalog.alternatives(current, true).isEmpty(),
                skipsOpen && !catalog.alternatives(current, false).isEmpty(), emergency, draw);
    }

    private boolean picksOpen(Turn turn) {
        return turn.squadId() != null;
    }

    private PickContext context(Room room) {
        var picked = room.participants().stream().flatMap(p -> p.picks().stream())
                .map(p -> catalog.canonicalPlayerId(p.recordId(), p.playerId()))
                .collect(Collectors.toSet());
        var participant = active(room);
        var open = openSlots(participant);
        var needs = room.participants().stream().flatMap(p -> openSlots(p).stream()).map(Formations.Slot::position).toList();
        return new PickContext(room.competition(), picked, open, needs);
    }

    private List<Formations.Slot> openSlots(Participant participant) {
        var occupied = participant.picks().stream().map(Pick::slot).collect(Collectors.toSet());
        return Formations.ALL.get(participant.formation()).stream().filter(s -> !occupied.contains(s.id())).toList();
    }

    private final class PickContext {
        final Competition competition;
        final Set<String> picked;
        final List<Formations.Slot> open;
        final List<Position> needs;
        final Map<String, Map<Position, Boolean>> safe = new HashMap<>();

        PickContext(Competition competition, Set<String> picked, List<Formations.Slot> open, List<Position> needs) {
            this.competition = competition;
            this.picked = picked;
            this.open = open;
            this.needs = needs;
        }

        List<Integer> slots(SeasonPlayer player) {
            if (!player.eligible() || picked.contains(player.playerId())) return List.of();
            return open.stream().filter(s -> player.positions().contains(s.position()))
                    .filter(s -> safe.computeIfAbsent(player.playerId(), unused -> new EnumMap<>(Position.class))
                            .computeIfAbsent(s.position(), position -> preservesDraft(player.playerId(), position)))
                    .map(Formations.Slot::id).toList();
        }

        private boolean preservesDraft(String playerId, Position position) {
            var remaining = new ArrayList<>(needs);
            remaining.remove(position);
            var used = new HashSet<>(picked);
            used.add(playerId);
            return availability.canFill(competition, remaining, used);
        }

        private boolean preservesMove(Position from, Position to) {
            if (from == to) return true;
            var remaining = new ArrayList<>(needs);
            remaining.remove(to);
            remaining.add(from);
            return availability.canFill(competition, remaining, picked);
        }

        Card card(SeasonPlayer player) {
            var slots = slots(player);
            CardStatus status;
            if (picked.contains(player.playerId())) status = CardStatus.PICKED;
            else if (!player.eligible()) status = CardStatus.UNVERIFIED;
            else if (open.stream().noneMatch(s -> player.positions().contains(s.position()))) status = CardStatus.NO_OPEN_SLOT;
            else if (slots.isEmpty()) status = CardStatus.NEEDED_ELSEWHERE;
            else status = CardStatus.AVAILABLE;
            var positions = player.eligible() ? player.positions().stream().map(Enum::name).toList()
                    : player.sourcePositions();
            return new Card(player.id(), player.name(), player.number(), player.rating(), positions, status, slots,
                    portraits.images(player.playerId()));
        }
    }
}
