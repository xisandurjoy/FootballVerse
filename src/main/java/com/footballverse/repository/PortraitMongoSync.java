package com.footballverse.repository;

import com.footballverse.service.PortraitCatalog;
import com.mongodb.client.model.BulkWriteOptions;
import com.mongodb.client.model.UpdateManyModel;
import com.mongodb.client.model.WriteModel;
import org.bson.Document;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import static com.mongodb.client.model.Filters.*;
import static com.mongodb.client.model.Updates.set;

@Component
@ConditionalOnProperty(name = "footballverse.storage", havingValue = "mongo", matchIfMissing = true)
public class PortraitMongoSync {
    private static final org.slf4j.Logger LOGGER = LoggerFactory.getLogger(PortraitMongoSync.class);
    private final MongoTemplate mongo;
    private final PortraitCatalog portraits;
    private final Map<String, Document> synchronizedPortraits = new HashMap<>();
    private volatile boolean ready;

    public PortraitMongoSync(MongoTemplate mongo, PortraitCatalog portraits) {
        this.mongo = mongo;
        this.portraits = portraits;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void databaseReady() {
        ready = true;
    }

    @Scheduled(fixedDelay = 5000)
    public void sync() {
        if (!ready) return;
        var pending = new HashMap<String, Document>();
        portraits.cachedPortraits().forEach((id, portrait) -> {
            if (!portrait.equals(synchronizedPortraits.get(id))) pending.put(id, portrait);
        });
        if (pending.isEmpty()) return;
        if (!"footballverse".equals(mongo.getDb().getName())) {
            throw new IllegalStateException("Portrait synchronization requires the footballverse database");
        }
        try {
            var canonicalCount = update("canonical_players", "_id", pending);
            var seasonCount = update("player_seasons", "playerId", pending);
            synchronizedPortraits.putAll(pending);
            LOGGER.info("Portrait cache synchronized: {} canonical players, {} season records updated", canonicalCount, seasonCount);
        } catch (RuntimeException failure) {
            LOGGER.warn("Portrait synchronization will retry: {}", failure.getClass().getSimpleName());
        }
    }

    private int update(String collection, String idField, Map<String, Document> pending) {
        var writes = new ArrayList<WriteModel<Document>>();
        pending.forEach((id, portrait) -> writes.add(new UpdateManyModel<>(
                and(eq(idField, id), or(exists("profilePicture", false), eq("profilePicture", null),
                        lt("profilePicture.quality", portrait.getInteger("quality")))),
                set("profilePicture", portrait))));
        return mongo.getCollection(collection).bulkWrite(writes, new BulkWriteOptions().ordered(false)).getModifiedCount();
    }
}
