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
    private static final Position[] POSITIONS = Position.values();
    private final HistoricalCatalog catalog;
    private final Map<Competition, Map<Integer, List<String>>> plans = new ConcurrentHashMap<>();
    private final Map<Competition, Pool> pools = new EnumMap<>(Competition.class);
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
            var eligible = catalog.eligibleIds(competition);
            pools.put(competition, Pool.index(eligible));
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
        return prepare(competition, picked).canFill(counts(needs), null);
    }

    static int[] counts(List<Position> needs) {
        var counts = new int[POSITIONS.length];
        for (var position : needs) counts[position.ordinal()]++;
        return counts;
    }

    Prepared prepare(Competition competition, Set<String> picked) {
        return new Prepared(pools.get(competition), picked);
    }

    private record Pool(Map<String, Integer> ids, int[][] candidates, int[] masks, int[] order, int[] singles) {
        static Pool index(Map<Position, List<String>> eligible) {
            var ids = new HashMap<String, Integer>();
            var candidates = new int[POSITIONS.length][];
            for (var position : POSITIONS) {
                candidates[position.ordinal()] = eligible.getOrDefault(position, List.of()).stream()
                        .mapToInt(id -> ids.computeIfAbsent(id, unused -> ids.size())).toArray();
            }
            var masks = new int[ids.size()];
            var singles = new int[POSITIONS.length];
            for (int i = 0; i < candidates.length; i++) {
                for (int id : candidates[i]) masks[id] |= 1 << i;
            }
            for (int mask : masks) {
                if (Integer.bitCount(mask) == 1) singles[Integer.numberOfTrailingZeros(mask)]++;
            }
            var order = Arrays.stream(POSITIONS).sorted(Comparator.comparingInt(p -> candidates[p.ordinal()].length))
                    .mapToInt(Position::ordinal).toArray();
            return new Pool(Map.copyOf(ids), candidates, masks, order, singles);
        }
    }

    // Request-local workspace. Only the indexed pools are shared between rooms.
    static final class Prepared {
        private final Pool pool;
        private final boolean[] blocked;
        private final int[] available;
        private final int[] singles;
        private int[] assignments;
        private int[] visited;

        private Prepared(Pool pool, Set<String> picked) {
            this.pool = pool;
            blocked = new boolean[pool.masks.length];
            available = Arrays.stream(pool.candidates).mapToInt(values -> values.length).toArray();
            singles = pool.singles.clone();
            for (String id : picked) {
                Integer index = pool.ids.get(id);
                if (index == null) continue;
                blocked[index] = true;
                int mask = pool.masks[index];
                if (Integer.bitCount(mask) == 1) singles[Integer.numberOfTrailingZeros(mask)]--;
                for (int positions = mask; positions != 0; positions &= positions - 1) {
                    available[Integer.numberOfTrailingZeros(positions)]--;
                }
            }
        }

        boolean canFill(int[] needs, String extraPlayer) {
            int extra = extraPlayer == null ? -1 : pool.ids.getOrDefault(extraPlayer, -1);
            if (extra >= 0 && blocked[extra]) extra = -1;
            int mask = extra < 0 ? 0 : pool.masks[extra];
            boolean singlesSuffice = true;
            for (int i = 0; i < needs.length; i++) {
                int bit = 1 << i;
                if (needs[i] > available[i] - ((mask & bit) == 0 ? 0 : 1)) return false;
                if (needs[i] > singles[i] - (mask == bit ? 1 : 0)) singlesSuffice = false;
            }
            if (singlesSuffice) return true;
            if (assignments == null) {
                assignments = new int[blocked.length];
                visited = new int[blocked.length];
            } else {
                Arrays.fill(assignments, 0);
                Arrays.fill(visited, 0);
            }
            int attempt = 0;
            for (int position : pool.order) {
                for (int remaining = needs[position]; remaining > 0; remaining--) {
                    if (!match(position, extra, ++attempt)) return false;
                }
            }
            return true;
        }

        private boolean match(int position, int extra, int attempt) {
            for (int candidate : pool.candidates[position]) {
                if (candidate != extra && !blocked[candidate] && assignments[candidate] == 0) {
                    assignments[candidate] = position + 1;
                    return true;
                }
            }
            for (int candidate : pool.candidates[position]) {
                if (candidate == extra || blocked[candidate] || visited[candidate] == attempt) continue;
                visited[candidate] = attempt;
                if (match(assignments[candidate] - 1, extra, attempt)) {
                    assignments[candidate] = position + 1;
                    return true;
                }
            }
            return false;
        }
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

}
