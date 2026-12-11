package com.footballverse.model;

import com.footballverse.model.CatalogData.Competition;
import com.footballverse.model.CatalogData.Position;
import com.footballverse.tournament.Tournament.Result;
import org.springframework.data.annotation.Id;
import java.util.List;
import java.util.Set;

public record Room(@Id String code, long revision, Competition competition, Format format,
                   int capacity, int seconds, Phase phase, List<Participant> participants,
                   Turn turn, Result result, Set<String> departed, String rematchCode, String rematchOf) {
    public Room {
        departed = departed == null ? Set.of() : Set.copyOf(departed);
    }

    public Room(String code, long revision, Competition competition, Format format, int capacity, int seconds,
                Phase phase, List<Participant> participants, Turn turn, Result result) {
        this(code, revision, competition, format, capacity, seconds, phase, participants, turn, result, Set.of(), null, null);
    }
    public enum Format { FINAL, KNOCKOUT }
    public enum Phase { LOBBY, DRAFT, RESULTS }
    public enum Style { ATTACKING, DEFENSIVE, BALANCED }

    public record Participant(String id, String credentialHash, String name, String formation,
                              Style style, boolean configured, boolean ready, List<Pick> picks) {
        public Participant settings(String name, String formation, Style style) {
            boolean same = name.equals(this.name) && formation.equals(this.formation) && style == this.style;
            return new Participant(id, credentialHash, name, formation, style, true, same && ready, picks);
        }
        public Participant ready(boolean ready) {
            return new Participant(id, credentialHash, name, formation, style, configured, ready, picks);
        }
        public Participant picked(Pick pick) {
            var next = new java.util.ArrayList<>(picks);
            next.add(pick);
            return new Participant(id, credentialHash, name, formation, style, configured, ready, List.copyOf(next));
        }

        public Participant withPicks(List<Pick> picks) {
            return new Participant(id, credentialHash, name, formation, style, configured, ready, List.copyOf(picks));
        }

        public Participant resetDraft() {
            return new Participant(id, credentialHash, name, formation, style, configured, false, List.of());
        }
    }

    public record Pick(String playerId, String recordId, String name, Integer number,
                       int rating, int slot, Position position) {}
    public record Turn(int number, long deadline, String squadId, int skips, boolean locked) {}

    public Room update(Phase phase, List<Participant> participants, Turn turn, Result result) {
        return new Room(code, revision + 1, competition, format, capacity, seconds, phase,
                List.copyOf(participants), turn, result, departed, rematchCode, rematchOf);
    }

    public Room depart(String memberId) {
        var next = new java.util.HashSet<>(departed);
        next.add(memberId);
        return new Room(code, revision + 1, competition, format, capacity, seconds, phase,
                participants, turn, result, next, rematchCode, rematchOf);
    }

    public Room openRematch(String destination) {
        return new Room(code, revision + 1, competition, format, capacity, seconds, phase,
                participants, turn, result, departed, destination, rematchOf);
    }

    public Room freshLobby() {
        return new Room(rematchCode, 0, competition, format, capacity, seconds, Phase.LOBBY,
                List.of(participants.getFirst().resetDraft()), null, null, Set.of(), null, code);
    }
}
