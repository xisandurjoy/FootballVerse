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
    public record DraftView(DiceView dice, Map<String, List<Integer>> rearrangements, String availabilityError) {}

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
        return recoveryMessage(room, context(room));
    }

    private String recoveryMessage(Room room, PickContext context) {
        if (context.eligibility.canFill(context.remaining, null)) return null;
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
                Squad squad = catalog.randomAlternative(current, action == Dice.TEAM, random);
                if (squad == null) throw GameError.conflict("No alternative historical squad is available.");
                int remaining = turn.skips() - 1;
                yield new Turn(turn.number(), turn.deadline(), squad.id(), remaining, remaining == 0);
            }
            case EMERGENCY -> {
                if (current == null) throw GameError.conflict("Roll the initial dice first.");
                var context = context(room);
                if (catalog.roster(current.id()).stream().anyMatch(context::selectable)) {
                    throw GameError.conflict("The current squad already contains a selectable footballer.");
                }
                String unavailable = recoveryMessage(room, context);
                if (unavailable != null) throw GameError.conflict(unavailable);
                var playable = catalog.squads(room.competition()).stream()
                        .filter(s -> !s.id().equals(current.id()))
                        .filter(s -> catalog.roster(s.id()).stream().anyMatch(context::selectable)).toList();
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
        var record = catalog.seasonRecord(recordId);
        if (record == null || !record.squadId().equals(turn.squadId())) {
            throw GameError.invalid("That footballer is outside the drawn squad.");
        }
        if (!context(room).slots(record).contains(slotId)) {
            throw GameError.conflict("That footballer cannot occupy this slot. Check the current squad and available positions.");
        }
        Position position = Formations.ALL.get(active(room).formation()).get(slotId).position();
        return new Pick(record.playerId(), record.id(), record.name(), record.number(), record.rating(), slotId, position);
    }

    public Map<String, List<String>> pickPortraits(List<Pick> picks) {
        var images = new HashMap<String, List<String>>();
        for (var pick : picks) {
            var sources = portraits.images(pick.playerId());
            if (!sources.isEmpty()) images.put(pick.playerId(), sources);
        }
        return images;
    }

    public List<Pick> refreshRatings(List<Pick> picks) {
        return picks.stream().map(pick -> {
            var rating = catalog.seasonRating(pick.recordId(), pick.rating());
            return rating == pick.rating() ? pick : new Pick(pick.playerId(), pick.recordId(), pick.name(),
                    pick.number(), rating, pick.slot(), pick.position());
        }).toList();
    }

    public Map<String, List<Integer>> rearrangements(Room room, Participant participant) {
        return rearrangements(room, participant, context(room));
    }

    private Map<String, List<Integer>> rearrangements(Room room, Participant participant, PickContext context) {
        if (participant.picks().isEmpty()) return Map.of();
        var formation = Formations.ALL.get(participant.formation());
        var occupied = participant.picks().stream().collect(Collectors.toMap(Pick::slot, pick -> pick));
        var options = new HashMap<String, List<Integer>>();
        for (var pick : participant.picks()) {
            var positions = catalog.seasonPositions(pick.recordId(), room.competition());
            var source = formation.get(pick.slot()).position();
            var targets = formation.stream().filter(slot -> slot.id() != pick.slot() && positions.contains(slot.position()))
                    .filter(slot -> canMove(room.competition(), context, source, slot.position(), occupied.get(slot.id())))
                    .map(Formations.Slot::id).toList();
            if (!targets.isEmpty()) options.put(pick.recordId(), targets);
        }
        return options;
    }

    public List<Pick> rearrange(Room room, Participant participant, String recordId, int targetSlot) {
        var formation = Formations.ALL.get(participant.formation());
        var source = participant.picks().stream().filter(pick -> pick.recordId().equals(recordId)).findFirst().orElse(null);
        var target = targetSlot >= 0 && targetSlot < formation.size() ? formation.get(targetSlot) : null;
        var other = participant.picks().stream().filter(pick -> pick.slot() == targetSlot).findFirst().orElse(null);
        if (source == null || target == null || source.slot() == targetSlot
                || !catalog.seasonPositions(recordId, room.competition()).contains(target.position())
                || !canMove(room.competition(), other == null ? context(room) : null,
                        formation.get(source.slot()).position(), target.position(), other)) {
            throw GameError.conflict("Those players cannot move to these positions. Choose a highlighted slot.");
        }
        return participant.picks().stream().map(pick -> {
            if (pick.slot() == source.slot()) return move(pick, target);
            if (pick.slot() == targetSlot) return move(pick, formation.get(source.slot()));
            return pick;
        }).toList();
    }

    private boolean canMove(Competition competition, PickContext context, Position from, Position to, Pick other) {
        return other == null ? context.preservesMove(from, to)
                : catalog.seasonPositions(other.recordId(), competition).contains(from);
    }

    private Pick move(Pick pick, Formations.Slot slot) {
        return new Pick(pick.playerId(), pick.recordId(), pick.name(), pick.number(), pick.rating(), slot.id(), slot.position());
    }

    public DiceView view(Room room, String memberId) {
        return view(room, memberId, context(room));
    }

    public DraftView view(Room room, Participant participant) {
        var context = context(room);
        return new DraftView(view(room, participant.id(), context), rearrangements(room, participant, context),
                recoveryMessage(room, context));
    }

    private DiceView view(Room room, String memberId, PickContext context) {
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
                cards = catalog.roster(current.id()).stream().map(context::card).toList();
                emergency = cards.stream().noneMatch(card -> card.status() == CardStatus.AVAILABLE);
            }
            draw = new Draw(current.team(), current.teamCode(), current.edition(), cards);
        }
        return new DiceView(turn.number(), activeId, turn.deadline(), !activeViewer || expired ? 0 : turn.skips(),
                locked, activeViewer && picksOpen(turn), skipsOpen && catalog.hasAlternative(current, true),
                skipsOpen && catalog.hasAlternative(current, false), emergency, draw);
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
        final Set<String> picked;
        final List<Formations.Slot> open;
        final List<Position> needs;
        final int[] remaining;
        final Availability.Prepared eligibility;
        final Map<String, Map<Position, Boolean>> safe = new HashMap<>();
        final Map<Position, Map<Position, Boolean>> safeMoves = new EnumMap<>(Position.class);

        PickContext(Competition competition, Set<String> picked, List<Formations.Slot> open, List<Position> needs) {
            this.picked = picked;
            this.open = open;
            this.needs = needs;
            remaining = Availability.counts(needs);
            eligibility = availability.prepare(competition, picked);
        }

        List<Integer> slots(SeasonPlayer player) {
            if (!player.eligible() || picked.contains(player.playerId())) return List.of();
            return open.stream().filter(s -> player.positions().contains(s.position()))
                    .filter(s -> safePick(player.playerId(), s.position()))
                    .map(Formations.Slot::id).toList();
        }

        private boolean selectable(SeasonPlayer player) {
            return player.eligible() && !picked.contains(player.playerId()) && open.stream()
                    .anyMatch(slot -> player.positions().contains(slot.position()) && safePick(player.playerId(), slot.position()));
        }

        private boolean safePick(String playerId, Position position) {
            return safe.computeIfAbsent(playerId, unused -> new EnumMap<>(Position.class))
                    .computeIfAbsent(position, target -> preservesDraft(playerId, target));
        }

        private boolean preservesDraft(String playerId, Position position) {
            remaining[position.ordinal()]--;
            boolean possible = eligibility.canFill(remaining, playerId);
            remaining[position.ordinal()]++;
            return possible;
        }

        private boolean preservesMove(Position from, Position to) {
            if (from == to) return true;
            return safeMoves.computeIfAbsent(from, unused -> new EnumMap<>(Position.class)).computeIfAbsent(to, target -> {
                remaining[target.ordinal()]--;
                remaining[from.ordinal()]++;
                boolean possible = eligibility.canFill(remaining, null);
                remaining[from.ordinal()]--;
                remaining[target.ordinal()]++;
                return possible;
            });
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
