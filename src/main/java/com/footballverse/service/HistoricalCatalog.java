package com.footballverse.service;

import com.footballverse.model.CatalogData.*;
import java.util.*;
import java.util.function.Function;
import java.util.random.RandomGenerator;
import java.util.stream.Collectors;

public final class HistoricalCatalog {
    private final List<Player> players;
    private final Map<String, Squad> squads;
    private final List<SeasonPlayer> records;
    private final Map<String, SeasonPlayer> byRecord;
    private final Map<String, List<SeasonPlayer>> bySquad;
    private final Map<Competition, List<Squad>> byCompetition;
    private final Map<Competition, Map<Position, List<String>>> eligibleIds = new EnumMap<>(Competition.class);
    private final Map<SquadKey, List<Squad>> byTeam;
    private final Map<SquadKey, List<Squad>> byEdition;
    private final Map<String, Integer> teamOffsets;
    private final Map<String, Integer> editionOffsets;

    public HistoricalCatalog(List<Player> players, List<Squad> squads, List<SeasonPlayer> records) {
        this.players = List.copyOf(players);
        this.squads = squads.stream().collect(Collectors.toUnmodifiableMap(Squad::id, Function.identity()));
        this.records = List.copyOf(records);
        byRecord = records.stream().collect(Collectors.toUnmodifiableMap(SeasonPlayer::id, Function.identity()));
        bySquad = grouping(records, SeasonPlayer::squadId);
        byCompetition = grouping(squads, Squad::competition);
        byTeam = grouping(squads, s -> new SquadKey(s.competition(), s.teamKey()));
        byEdition = grouping(squads, s -> new SquadKey(s.competition(), s.edition()));
        teamOffsets = offsets(byTeam.values());
        editionOffsets = offsets(byEdition.values());
        for (Competition competition : Competition.values()) {
            var positions = new EnumMap<Position, LinkedHashSet<String>>(Position.class);
            records.stream().filter(p -> p.competition() == competition && p.eligible()).forEach(p ->
                p.positions().forEach(position -> positions.computeIfAbsent(position, unused -> new LinkedHashSet<>()).add(p.playerId())));
            var ids = new EnumMap<Position, List<String>>(Position.class);
            positions.forEach((position, values) -> ids.put(position, List.copyOf(values)));
            eligibleIds.put(competition, Collections.unmodifiableMap(ids));
        }
    }

    private static <K, V> Map<K, List<V>> grouping(List<V> rows, Function<V, K> key) {
        return rows.stream().collect(Collectors.groupingBy(key, Collectors.toUnmodifiableList()));
    }

    private static Map<String, Integer> offsets(Collection<List<Squad>> groups) {
        var offsets = new HashMap<String, Integer>();
        for (var group : groups) {
            for (int index = 0; index < group.size(); index++) offsets.put(group.get(index).id(), index);
        }
        return Map.copyOf(offsets);
    }

    private record SquadKey(Competition competition, String key) {}

    public List<Player> players() { return players; }
    public List<SeasonPlayer> records() { return records; }
    public SeasonPlayer seasonRecord(String recordId) { return byRecord.get(recordId); }
    public Set<Position> seasonPositions(String recordId, Competition competition) {
        var record = byRecord.get(recordId);
        return record != null && record.competition() == competition ? record.positions() : Set.of();
    }
    public int seasonRating(String recordId, int savedRating) {
        var current = byRecord.get(recordId);
        return current == null ? savedRating : current.rating();
    }
    public String canonicalPlayerId(String recordId, String savedId) {
        var current = byRecord.get(recordId);
        return current == null ? savedId : current.playerId();
    }
    public Squad squad(String id) { return id == null ? null : squads.get(id); }
    public List<SeasonPlayer> roster(String id) { return id == null ? List.of() : bySquad.getOrDefault(id, List.of()); }
    public List<Squad> squads(Competition competition) { return byCompetition.getOrDefault(competition, List.of()); }
    public Map<Position, List<String>> eligibleIds(Competition competition) { return eligibleIds.get(competition); }
    private List<Squad> group(Squad squad, boolean changeTeam) {
        var key = new SquadKey(squad.competition(), changeTeam ? squad.edition() : squad.teamKey());
        return (changeTeam ? byEdition : byTeam).getOrDefault(key, List.of());
    }
    public boolean hasAlternative(Squad squad, boolean changeTeam) {
        return group(squad, changeTeam).size() > 1;
    }
    public Squad randomAlternative(Squad squad, boolean changeTeam, RandomGenerator random) {
        var group = group(squad, changeTeam);
        if (group.size() <= 1) return null;
        int index = random.nextInt(group.size() - 1);
        int current = (changeTeam ? editionOffsets : teamOffsets).get(squad.id());
        return group.get(index >= current ? index + 1 : index);
    }
}
