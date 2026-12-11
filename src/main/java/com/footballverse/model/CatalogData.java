package com.footballverse.model;

import org.bson.Document;
import org.springframework.data.annotation.Id;
import java.util.List;
import java.util.Set;

public final class CatalogData {
    private CatalogData() {}

    public enum Competition { WORLD_CUP, UCL }
    public enum Position {
        GK, CB, LB, RB, LWB, RWB, DM, CM, AM, LM, RM, LW, RW, CF, ST;
        public static Position normalize(String value) {
            return switch (value) {
                case "CDM" -> DM;
                case "CAM" -> AM;
                default -> {
                    try { yield valueOf(value); }
                    catch (IllegalArgumentException ignored) { yield null; }
                }
            };
        }
    }

    public record Player(@Id String id, Set<String> originalIds, Set<String> names) {}
    public record Squad(@Id String id, Competition competition, String teamKey, String team,
                        String teamCode, String edition, Document coverage) {}
    public record SeasonPlayer(@Id String id, String squadId, Competition competition, String playerId,
                               String originalPlayerId, String name, Integer number, int rating,
                               Set<Position> positions, List<String> sourcePositions,
                               boolean eligible, Document provenance, Document positionEnrichment) {
        public SeasonPlayer(String id, String squadId, Competition competition, String playerId,
                            String originalPlayerId, String name, Integer number, int rating, Set<Position> positions,
                            List<String> sourcePositions, boolean eligible, Document provenance) {
            this(id, squadId, competition, playerId, originalPlayerId, name, number, rating, positions,
                    sourcePositions, eligible, provenance, null);
        }
    }
}
