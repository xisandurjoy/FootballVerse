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
import java.util.TreeMap;
import java.util.HexFormat;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import static com.mongodb.client.model.Filters.*;
import static com.mongodb.client.model.Updates.set;

@Component
@ConditionalOnProperty(name = "footballverse.storage", havingValue = "mongo", matchIfMissing = true)
public class PortraitMongoSync {
    private static final org.slf4j.Logger LOGGER = LoggerFactory.getLogger(PortraitMongoSync.class);
    private final MongoTemplate mongo;
    private final PortraitCatalog portraits;
    private final CatalogRepository catalog;
    private final Map<String, Document> synchronizedPortraits = new HashMap<>();
    private Map<String, Document> lastSnapshot;
    private volatile boolean ready;

    public PortraitMongoSync(MongoTemplate mongo, PortraitCatalog portraits, CatalogRepository catalog) {
        this.mongo = mongo;
        this.portraits = portraits;
        this.catalog = catalog;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void databaseReady() {
        ready = true;
    }

    @Scheduled(fixedDelay = 5000)
    public void sync() {
        if (!ready) return;
        var snapshot = portraits.cachedPortraits();
        if (snapshot == lastSnapshot) return;
        var pending = new HashMap<String, Document>();
        snapshot.forEach((id, portrait) -> {
            if (!portrait.equals(synchronizedPortraits.get(id))) pending.put(id, portrait);
        });
        if (pending.isEmpty()) {
            lastSnapshot = snapshot;
            return;
        }
        if (!"footballverse".equals(mongo.getDb().getName())) {
            throw new IllegalStateException("Portrait synchronization requires the footballverse database");
        }
        try {
            var fingerprint = fingerprint(snapshot);
            if (!catalog.hasImport("portraits", fingerprint)) {
                var canonicalCount = update("canonical_players", "_id", pending);
                var seasonCount = update("player_seasons", "playerId", pending);
                catalog.recordImport("portraits", fingerprint);
                LOGGER.info("Portrait cache synchronized: {} canonical players, {} season records updated", canonicalCount, seasonCount);
            }
            synchronizedPortraits.putAll(pending);
            lastSnapshot = snapshot;
        } catch (RuntimeException failure) {
            LOGGER.warn("Portrait synchronization will retry: {}", failure.getClass().getSimpleName());
        }
    }

    private String fingerprint(Map<String, Document> snapshot) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            new TreeMap<>(snapshot).forEach((id, portrait) -> {
                digest.update(id.getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
                digest.update(portrait.getString("asset").getBytes(StandardCharsets.US_ASCII));
                digest.update((byte) portrait.getInteger("quality").intValue());
            });
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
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
