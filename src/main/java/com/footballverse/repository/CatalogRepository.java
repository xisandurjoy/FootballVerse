package com.footballverse.repository;

import com.footballverse.model.CatalogData.*;
import com.footballverse.service.HistoricalCatalog;
import com.mongodb.client.model.BulkWriteOptions;
import com.mongodb.client.model.ReplaceOptions;
import com.mongodb.client.model.UpdateOneModel;
import org.bson.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.FindAndReplaceOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

@Repository
@ConditionalOnProperty(name = "footballverse.storage", havingValue = "mongo", matchIfMissing = true)
public class CatalogRepository {
    private final MongoTemplate mongo;

    public CatalogRepository(MongoTemplate mongo) { this.mongo = mongo; }

    public boolean hasImport(String key, String fingerprint) {
        return mongo.getCollection("catalog_imports").find(new Document("_id", key).append("fingerprint", fingerprint))
                .projection(new Document("_id", 1)).first() != null;
    }

    public void recordImport(String key, String fingerprint) {
        mongo.getCollection("catalog_imports").replaceOne(new Document("_id", key),
                new Document("_id", key).append("fingerprint", fingerprint), new ReplaceOptions().upsert(true));
    }

    public long syncRatings(HistoricalCatalog catalog) {
        if (!"footballverse".equals(mongo.getDb().getName())) {
            throw new IllegalStateException("Rating synchronization requires the footballverse database");
        }
        var collection = mongo.getCollection("player_seasons");
        var projection = new Document("competition", 1).append("rating", 1)
                .append("provenance.year", 1).append("provenance.rating", 1);
        var saved = new HashMap<String, Document>();
        collection.find().projection(projection).forEach(row -> saved.put(row.getString("_id"), row));
        var updates = new ArrayList<UpdateOneModel<Document>>();
        for (var record : catalog.records()) {
            var row = saved.get(record.id());
            int year = record.provenance().getInteger("year");
            if (row == null || !record.competition().name().equals(row.getString("competition"))
                    || !Objects.equals(year, row.getEmbedded(List.of("provenance", "year"), Integer.class))) {
                throw new IllegalStateException("MongoDB rating record identity mismatch for " + record.id());
            }
            if (Objects.equals(record.rating(), row.get("rating"))
                    && Objects.equals(record.rating(), row.getEmbedded(List.of("provenance", "rating"), Integer.class))) {
                continue;
            }
            var identity = new Document("_id", record.id()).append("competition", record.competition().name())
                    .append("provenance.year", year);
            var rating = new Document("$set", new Document("rating", record.rating())
                    .append("provenance.rating", record.rating()));
            updates.add(new UpdateOneModel<>(identity, rating));
        }
        if (updates.isEmpty()) return 0;
        var result = collection.bulkWrite(updates, new BulkWriteOptions().ordered(false));
        if (result.getMatchedCount() != updates.size()) {
            throw new IllegalStateException("MongoDB archive identity changed while updating ratings");
        }
        return result.getModifiedCount();
    }

    public void importCatalog(HistoricalCatalog catalog) {
        var squads = mongo.indexOps("historical_squads");
        squads.createIndex(new Index().on("competition", Direction.ASC).on("edition", Direction.ASC)
                .on("teamKey", Direction.ASC).unique());
        squads.createIndex(new Index().on("competition", Direction.ASC).on("teamKey", Direction.ASC));
        var records = mongo.indexOps("player_seasons");
        records.createIndex(new Index().on("squadId", Direction.ASC));
        records.createIndex(new Index().on("playerId", Direction.ASC));
        records.createIndex(new Index().on("competition", Direction.ASC).on("eligible", Direction.ASC)
                .on("positions", Direction.ASC));
        upsert(Player.class, "canonical_players", catalog.players(), Player::id);
        var allSquads = java.util.Arrays.stream(Competition.values()).flatMap(c -> catalog.squads(c).stream()).toList();
        upsert(Squad.class, "historical_squads", allSquads, Squad::id);
        upsert(SeasonPlayer.class, "player_seasons", catalog.records(), SeasonPlayer::id);
        mongo.getCollection("catalog_imports").deleteOne(new Document("_id", "portraits"));
    }

    private <T> void upsert(Class<T> type, String collection, List<T> rows, Function<T, String> id) {
        for (int from = 0; from < rows.size(); from += 500) {
            var batch = mongo.bulkOps(BulkOperations.BulkMode.UNORDERED, type, collection);
            for (T row : rows.subList(from, Math.min(from + 500, rows.size()))) {
                batch.replaceOne(Query.query(Criteria.where("_id").is(id.apply(row))), row,
                        FindAndReplaceOptions.options().upsert());
            }
            batch.execute();
        }
    }
}
