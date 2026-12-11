package com.footballverse.importer;

import com.footballverse.model.CatalogData.*;
import com.footballverse.service.HistoricalCatalog;
import org.bson.Document;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import java.nio.file.Path;
import java.util.*;

public final class DatasetImporter {
    private static final String WORLD_CUP = "FootballVerse_WorldCup_1970-2026.json";
    private static final String UCL = "FootballVerse_UCL_EuropeanCup_1970-2026.json";
    private static final String COVERAGE = "FootballVerse_UCL_SquadCoverage.json";
    private static final String POSITIONS = "FootballVerse_PositionEnrichment.json";
    private final JsonMapper json = JsonMapper.builder().build();

    public HistoricalCatalog read(Path directory) {
        var squads = new LinkedHashMap<String, Squad>();
        var players = new LinkedHashMap<String, Identity>();
        var records = new ArrayList<SeasonPlayer>();
        var recordIds = new HashSet<String>();
        var coverage = new HashMap<String, Document>();
        for (JsonNode row : array(directory.resolve(COVERAGE))) {
            String key = squadId(Competition.UCL, required(row, "season"), required(row, "teamId"));
            if (coverage.putIfAbsent(key, Document.parse(row.toString())) != null) {
                throw new IllegalStateException("Duplicate squad coverage " + key);
            }
        }
        var world = array(directory.resolve(WORLD_CUP));
        var club = array(directory.resolve(UCL));
        var enrichment = readEnrichment(directory.resolve(POSITIONS));
        var aliases = wikidataAliases(world);
        for (var source : List.of(world, club)) {
            for (JsonNode row : source) {
                Competition competition = Competition.valueOf(required(row, "competition"));
                String edition = required(row, competition == Competition.WORLD_CUP ? "year" : "season");
                String teamCode = required(row, "teamCode");
                String key = competition == Competition.WORLD_CUP ? teamCode : required(row, "teamId");
                String id = squadId(competition, edition, key);
                String team = required(row, competition == Competition.WORLD_CUP ? "nation" : "club");
                squads.putIfAbsent(id, new Squad(id, competition, key, team, teamCode, edition, coverage.get(id)));
                String original = required(row, "playerId");
                String playerId = aliases.getOrDefault(original, original);
                String name = value(row, "name");
                String uefa = value(row, "uefaPlayerId");
                var identity = players.computeIfAbsent(playerId, unused -> new Identity());
                identity.ids.add(original);
                if (uefa != null) identity.ids.add("UEFA-" + uefa);
                if (name != null) identity.names.add(name);

                var positions = EnumSet.noneOf(Position.class);
                var originalPositions = new ArrayList<String>();
                for (JsonNode label : row.path("naturalPositions")) {
                    originalPositions.add(label.asString());
                    Position mapped = Position.normalize(label.asString());
                    if (mapped != null) positions.add(mapped);
                }
                boolean exact = switch (row.path("positionStatus").asString()) {
                    case "source_exact", "source_exact_goalkeeper", "secondary_source_exact" -> true;
                    default -> false;
                };
                boolean resolved = name != null && !name.isBlank() && !original.startsWith("WC26-");
                boolean originalVerified = resolved && exact && !positions.isEmpty() && row.path("draftReady").asBoolean();
                var ratingNode = row.get("rating");
                if (ratingNode == null || !ratingNode.isIntegralNumber() || ratingNode.asInt() < 1 || ratingNode.asInt() > 99) {
                    throw new IllegalStateException("Invalid 1–99 rating in " + required(row, "_id"));
                }
                String recordId = required(row, "_id");
                if (!recordIds.add(recordId)) throw new IllegalStateException("Duplicate season record " + recordId);
                JsonNode overlay = enrichment.remove(recordId);
                if (overlay != null) {
                    if (!resolved || !original.equals(required(overlay, "playerId")) ||
                            !required(row, "birthDate").equals(required(overlay, "birthDate"))) {
                        throw new IllegalStateException("Position enrichment identity mismatch for " + recordId);
                    }
                    if (!originalVerified) positions.clear();
                    for (JsonNode label : overlay.path("positions")) {
                        var position = Position.normalize(label.asString());
                        if (position == null) throw new IllegalStateException("Unrecognized enriched position for " + recordId);
                        positions.add(position);
                    }
                    if (positions.contains(Position.GK) && positions.size() > 1) {
                        throw new IllegalStateException("Conflicting goalkeeper evidence for " + recordId);
                    }
                }
                records.add(new SeasonPlayer(recordId, id, competition, playerId, original, name,
                        row.path("jerseyNumber").isIntegralNumber() ? row.get("jerseyNumber").asInt() : null,
                        ratingNode.asInt(), Set.copyOf(positions), List.copyOf(originalPositions),
                        originalVerified || overlay != null, Document.parse(row.toString()),
                        overlay == null ? null : Document.parse(overlay.toString())));
            }
        }
        if (!enrichment.isEmpty()) throw new IllegalStateException("Enrichment contains an unknown archive record");
        if (coverage.keySet().stream().anyMatch(id -> !squads.containsKey(id)) ||
                squads.values().stream().anyMatch(s -> s.competition() == Competition.UCL && s.coverage() == null)) {
            throw new IllegalStateException("UCL coverage keys do not match the imported squads");
        }
        var canonical = players.entrySet().stream()
                .map(e -> new Player(e.getKey(), Set.copyOf(e.getValue().ids), Set.copyOf(e.getValue().names))).toList();
        return new HistoricalCatalog(canonical, List.copyOf(squads.values()), records);
    }

    private Map<String, JsonNode> readEnrichment(Path path) {
        var data = json.readTree(path.toFile());
        if (data.path("version").asInt() != 1 || !data.path("records").isArray()) {
            throw new IllegalStateException("Unsupported position enrichment format");
        }
        var result = new HashMap<String, JsonNode>();
        for (var row : data.path("records")) {
            String id = required(row, "recordId");
            if (!row.path("positions").isArray() || row.path("positions").isEmpty()
                    || !row.path("evidence").isArray() || row.path("evidence").isEmpty()) {
                throw new IllegalStateException("Position enrichment requires roles and evidence for " + id);
            }
            for (var evidence : row.path("evidence")) {
                required(evidence, "scope");
                if (!required(evidence, "url").startsWith("https://")) {
                    throw new IllegalStateException("Missing source URL for position enrichment " + id);
                }
            }
            if (result.putIfAbsent(id, row) != null) {
                throw new IllegalStateException("Duplicate position enrichment for " + id);
            }
        }
        return result;
    }

    private Map<String, String> wikidataAliases(JsonNode world) {
        var byClaim = new TreeMap<String, TreeSet<String>>();
        var claimsById = new HashMap<String, Set<String>>();
        for (JsonNode row : world) {
            String claim = value(row, "wikidataId");
            String id = required(row, "playerId");
            if (claim == null || !id.startsWith("P-")) continue;
            byClaim.computeIfAbsent(claim, unused -> new TreeSet<>()).add(id);
            claimsById.computeIfAbsent(id, unused -> new HashSet<>()).add(claim);
        }
        var aliases = new HashMap<String, String>();
        for (var ids : byClaim.values()) {
            if (ids.stream().allMatch(id -> claimsById.get(id).size() == 1)) {
                ids.forEach(id -> aliases.put(id, ids.first()));
            }
        }
        return aliases;
    }

    private JsonNode array(Path path) {
        JsonNode node = json.readTree(path.toFile());
        if (!node.isArray()) throw new IllegalStateException("Expected a JSON array in " + path);
        return node;
    }

    private static String squadId(Competition competition, String edition, String key) {
        return competition + ":" + edition + ":" + key;
    }

    private static String value(JsonNode row, String field) {
        var value = row.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }

    private static String required(JsonNode row, String field) {
        String value = value(row, field);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing dataset field " + field);
        return value;
    }

    private static class Identity {
        final Set<String> ids = new LinkedHashSet<>();
        final Set<String> names = new LinkedHashSet<>();
    }
}
