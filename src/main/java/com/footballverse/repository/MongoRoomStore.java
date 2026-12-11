package com.footballverse.repository;

import com.footballverse.model.Room;
import com.mongodb.MongoCommandException;
import org.bson.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;
import java.util.Optional;
import java.util.List;

@Repository
@ConditionalOnProperty(name = "footballverse.storage", havingValue = "mongo", matchIfMissing = true)
public class MongoRoomStore implements RoomStore {
    private final MongoTemplate mongo;
    private static final String ROOMS = "rooms";

    public MongoRoomStore(MongoTemplate mongo) { this.mongo = mongo; }

    public Optional<Room> find(String code) {
        return Optional.ofNullable(mongo.findById(code, Room.class, ROOMS));
    }
    public boolean insert(Room room) {
        try {
            mongo.insert(room, ROOMS);
            return true;
        } catch (DuplicateKeyException alreadyExists) {
            return false;
        }
    }
    public boolean replace(Room before, Room after) {
        var filter = Query.query(Criteria.where("_id").is(before.code()).and("revision").is(before.revision()));
        return mongo.replace(filter, after, ROOMS).getMatchedCount() == 1;
    }

    public void ensureReadViews() {
        mongo.execute(database -> {
            var names = database.listCollectionNames().into(new java.util.HashSet<>());
            createView(database, names, "participants", List.of(
                    new Document("$unwind", "$participants"),
                    new Document("$project", new Document("_id", 0).append("roomCode", "$_id")
                            .append("participantId", "$participants._id").append("name", "$participants.name")
                            .append("formation", "$participants.formation").append("style", "$participants.style")
                            .append("ready", "$participants.ready").append("picks", "$participants.picks"))));
            createView(database, names, "draft_states", List.of(
                    new Document("$match", new Document("phase", "DRAFT")),
                    new Document("$project", new Document("competition", 1).append("revision", 1).append("turn", 1))));
            createView(database, names, "tournament_results", List.of(
                    new Document("$match", new Document("phase", "RESULTS")),
                    new Document("$project", new Document("result", 1))));
            createView(database, names, "match_results", List.of(
                    new Document("$match", new Document("phase", "RESULTS")),
                    new Document("$unwind", "$result.rounds"),
                    new Document("$unwind", "$result.rounds.matches"),
                    new Document("$project", new Document("_id", 0).append("roomCode", "$_id")
                            .append("round", "$result.rounds.name").append("match", "$result.rounds.matches"))));
            return null;
        });
    }

    private void createView(com.mongodb.client.MongoDatabase database, java.util.Set<String> existing, String name,
                            List<Document> pipeline) {
        if (existing.contains(name)) return;
        try {
            database.createView(name, ROOMS, pipeline);
        } catch (MongoCommandException conflict) {
            if (conflict.getErrorCode() != 48) throw conflict;
        }
    }
}
