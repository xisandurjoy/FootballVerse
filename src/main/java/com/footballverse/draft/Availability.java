package com.footballverse.draft;

import com.footballverse.game.Formations;
import com.footballverse.model.CatalogData.*;
import com.footballverse.service.HistoricalCatalog;
import org.springframework.stereotype.Component;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Component
public class Availability {
    private final HistoricalCatalog catalog;
    private final Map<Competition, Map<Integer, List<String>>> plans = new ConcurrentHashMap<>();
    private final Map<Competition, Set<String>> multiPosition = new EnumMap<>(Competition.class);
    private final Map<Competition, PoolSize> poolSizes = new EnumMap<>(Competition.class);
    public record PoolSize(int goalkeepers, int outfield, int total) {
        public boolean supports(int capacity) {
            return goalkeepers >= capacity && outfield >= 10 * capacity && total >= 11 * capacity;
        }
    }

    public Availability(HistoricalCatalog catalog) {
        this.catalog = catalog;
        var usedPositions = Formations.ALL.values().stream().flatMap(List::stream)
                .map(Formations.Slot::position).collect(Collectors.toSet());
        for (var competition : Competition.values()) {
            var seen = new HashSet<String>();
            var multiple = new HashSet<String>();
            catalog.eligibleIds(competition).values().forEach(ids -> ids.forEach(id -> {
                if (!seen.add(id)) multiple.add(id);
            }));
            multiPosition.put(competition, Set.copyOf(multiple));
            var eligible = catalog.eligibleIds(competition);
            var goalkeepers = eligible.getOrDefault(Position.GK, List.of());
            var outfield = usedPositions.stream().filter(position -> position != Position.GK)
                    .flatMap(position -> eligible.getOrDefault(position, List.of()).stream())
                    .collect(Collectors.toSet());
            var distinct = new HashSet<>(outfield);
            distinct.addAll(goalkeepers);
            poolSizes.put(competition, new PoolSize(goalkeepers.size(), outfield.size(), distinct.size()));
        }
    }

    public PoolSize poolSize(Competition competition) {
        return poolSizes.get(competition);
    }

    public String suggestedFormation(Competition competition, int capacity, int seat) {
        var suggested = plan(competition, capacity);
        if (!suggested.isEmpty()) return suggested.get(seat);
        return Formations.ALL.keySet().stream().filter(f -> canFill(competition, positions(f), Set.of()))
                .findFirst().orElse(Formations.ALL.keySet().iterator().next());
    }

    public List<String> plan(Competition competition, int capacity) {
        return plans.computeIfAbsent(competition, unused -> new ConcurrentHashMap<>())
                .computeIfAbsent(capacity, size -> findPlan(competition, size));
    }

    private List<String> findPlan(Competition competition, int capacity) {
        if (!poolSize(competition).supports(capacity)) return List.of();
        var formations = Formations.ALL.keySet().stream()
                .filter(f -> canFill(competition, positions(f), Set.of())).toList();
        var result = new ArrayList<String>();
        return findCombination(competition, formations, capacity, 0, result) ? List.copyOf(result) : List.of();
    }

    private boolean findCombination(Competition competition, List<String> formations, int size,
                                    int start, List<String> chosen) {
        if (chosen.size() == size) return true;
        for (int i = start; i < formations.size(); i++) {
            chosen.add(formations.get(i));
            var positions = chosen.stream().flatMap(f -> positions(f).stream()).toList();
            if (canFill(competition, positions, Set.of()) && findCombination(competition, formations, size, i, chosen)) return true;
            chosen.removeLast();
        }
        return false;
    }

    public static List<Position> positions(String formation) {
        return Formations.ALL.get(formation).stream().map(Formations.Slot::position).toList();
    }

    public boolean canFill(Competition competition, List<Position> needs, Set<String> picked) {
        var pool = catalog.eligibleIds(competition);
        var ordered = needs.stream().sorted(Comparator.comparingInt(p -> pool.getOrDefault(p, List.of()).size())).toList();
        var remainingByPosition = ordered.stream().collect(Collectors.groupingBy(p -> p, Collectors.counting()));
        var multiple = multiPosition.get(competition);
        boolean singlesSuffice = true;
        for (var need : remainingByPosition.entrySet()) {
            int available = 0;
            int singles = 0;
            for (String id : pool.getOrDefault(need.getKey(), List.of())) {
                if (!picked.contains(id)) {
                    available++;
                    if (!multiple.contains(id)) singles++;
                    if (singles >= need.getValue()) break;
                }
            }
            if (available < need.getValue()) return false;
            if (singles < need.getValue()) singlesSuffice = false;
        }
        if (singlesSuffice) return true;
        var assignments = new HashMap<String, Position>();
        for (Position position : ordered) {
            if (!match(position, pool, assignments, picked, new HashSet<>())) return false;
        }
        return true;
    }

    public List<String> shortages(Competition competition, List<Position> needs, Set<String> picked) {
        var totals = new EnumMap<Position, Integer>(Position.class);
        needs.forEach(position -> totals.merge(position, 1, Integer::sum));
        var pool = catalog.eligibleIds(competition);
        var details = new ArrayList<String>();
        totals.forEach((position, needed) -> {
            long available = pool.getOrDefault(position, List.of()).stream().filter(id -> !picked.contains(id)).count();
            if (available < needed) details.add("%s needs %d, has %d".formatted(position, needed, available));
        });
        return details;
    }

    private boolean match(Position position, Map<Position, List<String>> pool, Map<String, Position> assignments,
                          Set<String> picked, Set<String> visited) {
        var candidates = pool.getOrDefault(position, List.of());
        for (String candidate : candidates) {
            if (!picked.contains(candidate) && !assignments.containsKey(candidate) && visited.add(candidate)) {
                assignments.put(candidate, position);
                return true;
            }
        }
        for (String candidate : candidates) {
            if (picked.contains(candidate) || !visited.add(candidate)) continue;
            var assigned = assignments.get(candidate);
            if (assigned == null || match(assigned, pool, assignments, picked, visited)) {
                assignments.put(candidate, position);
                return true;
            }
        }
        return false;
    }
}
