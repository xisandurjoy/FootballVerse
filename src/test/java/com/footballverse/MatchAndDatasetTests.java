package com.footballverse;

import com.footballverse.draft.Availability;
import com.footballverse.game.Formations;
import com.footballverse.importer.DatasetImporter;
import com.footballverse.model.CatalogData.Competition;
import com.footballverse.model.CatalogData.Position;
import com.footballverse.model.Room.*;
import com.footballverse.simulation.MatchEngine;
import com.footballverse.simulation.TeamRatings;
import com.footballverse.tournament.Tournament.Side;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class MatchAndDatasetTests {
    @Test
    void ratingsReflectPositionsAndEmptyLineups() {
        assertNull(TeamRatings.from(List.of()).overall());
        var ratings = TeamRatings.from(List.of(pick(0, Position.GK, 96), pick(1, Position.ST, 72)));
        assertEquals(84, ratings.overall());
        assertEquals(72, ratings.attack());
        assertTrue(ratings.defense() > ratings.overall());
    }

    @Test
    void scoringAndPenaltiesHaveConsistentWinnersAndAQualityAdvantage() {
        var stronger = team("Stronger", 90);
        var weaker = team("Weaker", 76);
        var engine = new MatchEngine(new Random(51));
        int strongWins = 0;
        int penalties = 0;
        for (int i = 0; i < 500; i++) {
            var game = engine.play(stronger, weaker);
            assertNotEquals(game.home().win(), game.away().win());
            if (game.home().win()) strongWins++;
            validateScorers(game.home(), stronger);
            validateScorers(game.away(), weaker);
            if (game.home().goals() == game.away().goals()) {
                penalties++;
                assertNotEquals(game.home().penalties(), game.away().penalties());
                assertEquals(game.home().win(), game.home().penalties() > game.away().penalties());
            } else {
                assertNull(game.home().penalties());
                assertNull(game.away().penalties());
                assertEquals(game.home().win(), game.home().goals() > game.away().goals());
            }
        }
        assertTrue(strongWins > 280 && strongWins < 480);
        assertTrue(penalties > 20);
    }

    @Test
    void importIsDeterministicAndKeepsOriginalProvenance() {
        var importer = new DatasetImporter();
        var first = importer.read(Path.of("datasets"));
        var second = importer.read(Path.of("datasets"));
        assertEquals(first.records(), second.records());
        assertEquals(first.players(), second.players());
        assertEquals(120, first.squads(Competition.WORLD_CUP).size());
        assertEquals(448, first.squads(Competition.UCL).size());
        assertEquals(12_237, first.records().size());
        assertTrue(first.records().stream().filter(r -> r.originalPlayerId().startsWith("WC26-")).noneMatch(r -> r.eligible()));
        assertTrue(first.records().stream().anyMatch(r -> r.provenance().get("profilePicture") != null));
        var availability = new Availability(first);
        for (var competition : Competition.values()) {
            assertTrue(first.records().stream().anyMatch(r -> r.competition() == competition && r.positionEnrichment() != null));
            for (int capacity : List.of(2, 4, 8, 16)) {
                assertTrue(availability.poolSize(competition).supports(capacity));
                assertEquals(capacity, availability.plan(competition, capacity).size());
            }
        }
        var expected = List.of(Position.GK, Position.RB, Position.LB, Position.CM, Position.CB, Position.CB);
        for (int i = 0; i < expected.size(); i++) {
            var id = "wc-1990-ENG-" + (i + 1);
            var record = first.records().stream().filter(r -> r.id().equals(id)).findFirst().orElseThrow();
            assertTrue(record.eligible(), record.name());
            assertTrue(record.positions().contains(expected.get(i)), record.name());
        }
    }

    private void validateScorers(Side side, Participant participant) {
        assertEquals(side.goals(), side.scorers().stream().mapToInt(s -> s.goals()).sum());
        assertTrue(side.scorers().stream().allMatch(s -> participant.picks().stream().anyMatch(p -> p.name().equals(s.name()))));
    }
    private Participant team(String name, int rating) {
        var picks = Formations.ALL.get("4-3-3").stream().map(slot -> pick(slot.id(), slot.position(), rating)).toList();
        return new Participant(name, "", name, "4-3-3", Style.BALANCED, true, true, picks);
    }
    private Pick pick(int slot, Position position, int rating) {
        return new Pick("player-" + slot, "record-" + slot, "Player " + slot, slot + 1, rating, slot, position);
    }
}
