package com.footballverse.importer;

import com.footballverse.model.CatalogData.*;
import com.footballverse.service.HistoricalCatalog;
import org.bson.Document;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public final class PositionV2 {
    public static final String FILE = "FootballVerse_AllPlayerPositions_v2.json";
    public static final String SECONDARY_FILE = "FootballVerse_SecondaryPositions.json";

    private PositionV2() {}

    private record Evidence(JsonNode claims, Map<Integer, Document> parsed) {
        Document get(int index) {
            return parsed.computeIfAbsent(index, key -> {
                var claim = claims.get(key);
                if (claim == null || !claim.isObject()) throw new IllegalStateException("Missing v2 position evidence");
                return ArchiveDocument.from(claim);
            });
        }
    }
    private record Override(String originalId, String canonicalId, JsonNode record, Evidence evidence) {}

    public static HistoricalCatalog apply(Path directory, HistoricalCatalog archive) {
        Path path = directory.resolve(FILE);
        if (!Files.exists(path)) return archive;
        var json = JsonMapper.builder().build();
        var mapping = json.readTree(path.toFile());
        if (!mapping.isArray()) throw new IllegalStateException("Position v2 must contain player entries");
        Path policyPath = directory.resolve(SECONDARY_FILE);
        var policy = Files.exists(policyPath) ? json.readTree(policyPath.toFile()) : null;
        if (policy != null && policy.path("version").asInt() != 1) {
            throw new IllegalStateException("Unsupported secondary position mapping version");
        }
        var careerPositions = new HashMap<String, Set<Position>>();
        var byRecord = new HashMap<String, Override>();
        for (var player : mapping) {
            String original = player.path("playerId").asString();
            String canonical = player.path("canonicalPlayerId").asString();
            var evidence = new Evidence(player.path("evidence"), new HashMap<>());
            if (original.isBlank() || canonical.isBlank() || !player.path("recordOverrides").isArray()) {
                throw new IllegalStateException("Missing player identity or record overrides in position v2");
            }
            for (var record : player.path("recordOverrides")) {
                String id = record.path("recordId").asString();
                if (id.isBlank() || byRecord.putIfAbsent(id,
                        new Override(original, canonical, record, evidence)) != null) {
                    throw new IllegalStateException("Missing or duplicate record ID in position v2");
                }
                if (record.path("positionVerified").asBoolean()) {
                    careerPositions.computeIfAbsent(canonical, unused -> new LinkedHashSet<>())
                            .addAll(readPositions(record.path("naturalPositions")));
                }
            }
        }
        var records = new ArrayList<SeasonPlayer>();
        var canonicalIds = new LinkedHashMap<String, Set<String>>();
        var names = new HashMap<String, Set<String>>();
        for (var source : archive.records()) {
            var match = byRecord.remove(source.id());
            if (match == null || !source.originalPlayerId().equals(match.originalId())
                    || !source.competition().name().equals(match.record().path("competition").asString())
                    || source.provenance().getInteger("year") != match.record().path("year").asInt()) {
                throw new IllegalStateException("Position v2 archive identity mismatch for " + source.id());
            }
            var record = match.record();
            var positions = readPositions(record.path("naturalPositions"));
            if (!record.path("draftReady").isBoolean() || !record.path("positionVerified").isBoolean()
                    || record.path("positionStatus").asString().isBlank() || positions.isEmpty()) {
                throw new IllegalStateException("Incomplete position v2 metadata for " + source.id());
            }
            var metadata = ArchiveDocument.from(record)
                    .append("catalogVersion", 2).append("canonicalPlayerId", match.canonicalId());
            var evidence = new ArrayList<Document>();
            for (var index : record.path("evidenceIndexes")) {
                evidence.add(match.evidence().get(index.asInt()));
            }
            metadata.append("evidence", evidence);
            if (source.positionEnrichment() != null) metadata.append("previousEnrichment", source.positionEnrichment());
            if (policy != null) {
                var primary = positions.getFirst();
                var secondaryEvidence = new Document();
                positions.stream().skip(1).forEach(p -> secondaryEvidence.put(p.name(),
                        metadata.getBoolean("positionVerified") ? "source_supported" : "original_estimate"));
                if (source.eligible()) addSecondary(positions, secondaryEvidence, source.positions(), "archive_position");
                addSecondary(positions, secondaryEvidence,
                        readPositions(policy.path("playerOverrides").path(match.canonicalId())), "provided_career_role");
                addSecondary(positions, secondaryEvidence,
                        careerPositions.getOrDefault(match.canonicalId(), Set.of()), "estimated_from_other_season");
                addSecondary(positions, secondaryEvidence,
                        readPositions(policy.path("estimatedAlternatives").path(primary.name())), "estimated_adjacent_role");
                metadata.append("primaryPosition", primary.name())
                        .append("secondaryPositions", positions.stream().skip(1).map(Enum::name).toList())
                        .append("secondaryPositionSources", secondaryEvidence)
                        .append("secondaryMappingVersion", 1);
            }
            records.add(new SeasonPlayer(source.id(), source.squadId(), source.competition(), match.canonicalId(),
                    source.originalPlayerId(), source.name(), source.number(), source.rating(), Collections.unmodifiableSet(positions), source.sourcePositions(),
                    record.path("draftReady").asBoolean(), source.provenance(), metadata));
            var ids = canonicalIds.computeIfAbsent(match.canonicalId(), unused -> new LinkedHashSet<>());
            ids.add(match.originalId());
            String uefaId = source.provenance().getString("uefaPlayerId");
            if (uefaId != null) ids.add("UEFA-" + uefaId);
            if (source.name() != null) names.computeIfAbsent(match.canonicalId(), unused -> new LinkedHashSet<>()).add(source.name());
        }
        if (!byRecord.isEmpty()) throw new IllegalStateException("Position v2 contains unexpected archive IDs");
        var players = canonicalIds.entrySet().stream().map(entry ->
                new Player(entry.getKey(), entry.getValue(), names.getOrDefault(entry.getKey(), Set.of()))).toList();
        var squads = Arrays.stream(Competition.values()).flatMap(mode -> archive.squads(mode).stream()).toList();
        return new HistoricalCatalog(players, squads, records);
    }

    private static LinkedHashSet<Position> readPositions(JsonNode labels) {
        var positions = new LinkedHashSet<Position>();
        for (var label : labels) {
            var position = "SS".equals(label.asString()) ? Position.CF : Position.normalize(label.asString());
            if (position == null) throw new IllegalStateException("Unknown role in position mapping");
            positions.add(position);
        }
        return positions;
    }

    private static void addSecondary(Set<Position> positions, Document evidence, Collection<Position> additions, String source) {
        boolean goalkeeper = positions.contains(Position.GK);
        for (var position : additions) {
            if (goalkeeper || position == Position.GK) continue;
            if (positions.add(position)) evidence.put(position.name(), source);
        }
    }

    public static void updateMongo(MongoTemplate mongo, HistoricalCatalog catalog) {
        if (!"footballverse".equals(mongo.getDb().getName())) {
            throw new IllegalStateException("Position v2 update requires the footballverse database");
        }
        String collection = "player_seasons";
        if (mongo.getCollection(collection).countDocuments() < catalog.records().size()) {
            throw new IllegalStateException("The existing MongoDB archive is incomplete");
        }
        var records = catalog.records();
        var aliases = new HashMap<String, String>();
        for (int start = 0; start < records.size(); start += 500) {
            var batch = mongo.bulkOps(BulkOperations.BulkMode.UNORDERED, collection);
            var rows = records.subList(start, Math.min(start + 500, records.size()));
            for (var row : rows) {
                var metadata = row.positionEnrichment();
                var positions = row.positions().stream().map(Enum::name).toList();
                var update = new Update().set("positions", positions)
                                .set("naturalPositions", metadata.containsKey("primaryPosition") ? positions : metadata.get("naturalPositions"))
                                .set("playerId", row.playerId()).set("canonicalPlayerId", row.playerId())
                                .set("eligible", row.eligible()).set("draftReady", metadata.getBoolean("draftReady"))
                                .set("positionVerified", metadata.getBoolean("positionVerified"))
                                .set("positionStatus", metadata.getString("positionStatus"))
                                .set("positionEnrichment", metadata);
                if (metadata.containsKey("primaryPosition")) {
                    update.set("primaryPosition", metadata.getString("primaryPosition"))
                            .set("secondaryPositions", metadata.get("secondaryPositions"));
                }
                batch.updateOne(Query.query(Criteria.where("_id").is(row.id()).and("originalPlayerId").is(row.originalPlayerId())),
                        update);
                if (!row.originalPlayerId().equals(row.playerId())) aliases.put(row.originalPlayerId(), row.playerId());
            }
            if (batch.execute().getMatchedCount() != rows.size()) {
                throw new IllegalStateException("MongoDB season IDs differ from the position v2 archive");
            }
        }
        aliases.forEach((oldId, canonicalId) -> mongo.updateFirst(Query.query(Criteria.where("_id").is(oldId)),
                new Update().set("canonicalPlayerId", canonicalId), "canonical_players"));
    }
}
