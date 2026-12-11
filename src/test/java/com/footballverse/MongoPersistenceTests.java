package com.footballverse;

import com.footballverse.importer.DatasetImporter;
import com.footballverse.model.CatalogData.Competition;
import com.footballverse.model.Room;
import com.footballverse.model.Room.*;
import com.footballverse.repository.CatalogRepository;
import com.footballverse.repository.MongoRoomStore;
import com.mongodb.client.MongoClients;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "FOOTBALLVERSE_TEST_MONGO_URI", matches = ".+")
class MongoPersistenceTests {
    @Test
    void bulkUpsertsAreIdempotentAndRoomRevisionsSurviveAStoreRestart() {
        String database = "footballverse_test_" + UUID.randomUUID().toString().replace("-", "");
        String uri = System.getenv("FOOTBALLVERSE_TEST_MONGO_URI");
        try (var client = MongoClients.create(uri)) {
            var template = new MongoTemplate(client, database);
            var importer = new CatalogRepository(template);
            var catalog = new DatasetImporter().read(Path.of("datasets"));
            try {
                importer.importCatalog(catalog);
                importer.importCatalog(catalog);
                assertEquals(catalog.records().size(), template.getCollection("player_seasons").countDocuments());
                assertEquals(catalog.players().size(), template.getCollection("canonical_players").countDocuments());
                assertEquals(568, template.getCollection("historical_squads").countDocuments());
                var enriched = template.getCollection("player_seasons")
                        .find(new org.bson.Document("_id", "wc-1990-ENG-2")).first();
                assertNotNull(enriched);
                assertTrue(enriched.getBoolean("eligible"));
                assertTrue(enriched.getList("positions", String.class).contains("RB"));
                assertNotNull(enriched.get("positionEnrichment"));
                var store = new MongoRoomStore(template);
                store.ensureReadViews();
                store.ensureReadViews();
                var host = new Participant("host", "test-digest", "Host", "4-3-3", Style.BALANCED, true, true, List.of());
                var room = new Room("ABCD2345", 0, Competition.WORLD_CUP, Format.FINAL, 2, 30,
                        Phase.LOBBY, List.of(host), null, null);
                assertTrue(store.insert(room));
                assertFalse(store.insert(room));
                var draft = room.update(Phase.DRAFT, List.of(host), new Turn(0, 9000, null, 3, false), null);
                assertTrue(store.replace(room, draft));
                assertFalse(store.replace(room, draft));
                var reopened = new MongoRoomStore(new MongoTemplate(client, database));
                assertEquals(draft, reopened.find(room.code()).orElseThrow());
                var member = template.getCollection("participants").find().first();
                assertNotNull(member);
                assertEquals(host.id(), member.getString("participantId"));
                assertFalse(member.containsKey("credentialHash"));
                assertEquals(1, template.getCollection("draft_states").countDocuments());
            } finally {
                client.getDatabase(database).drop();
            }
        }
    }
}
