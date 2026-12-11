package com.footballverse.tournament;

import com.footballverse.model.Room.Participant;
import com.footballverse.simulation.MatchEngine;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

public final class Tournament {
    public record Scorer(String name, int goals) {}
    public record Side(String id, String name, int goals, Integer penalties, boolean win, List<Scorer> scorers) {}
    public record Match(Side home, Side away) {}
    public record Round(String name, List<Match> matches) {}
    public record Result(String championId, String championName, List<Round> rounds) {}

    private Tournament() {}

    public static Result play(List<Participant> participants, MatchEngine engine) {
        var rounds = new ArrayList<Round>();
        var teams = new HashMap<String, MatchEngine.Team>();
        participants.forEach(team -> teams.put(team.id(), engine.prepare(team)));
        var remaining = participants;
        while (remaining.size() > 1) {
            var matches = new ArrayList<Match>();
            var winners = new ArrayList<Participant>();
            for (int i = 0; i < remaining.size(); i += 2) {
                Participant home = remaining.get(i);
                Participant away = remaining.get(i + 1);
                var match = engine.play(teams.get(home.id()), teams.get(away.id()));
                matches.add(match);
                winners.add(match.home().win() ? home : away);
            }
            String label = switch (remaining.size()) {
                case 16 -> "Round of 16";
                case 8 -> "Quarter Finals";
                case 4 -> "Semi Finals";
                case 2 -> "Final";
                default -> throw new IllegalArgumentException("Unsupported tournament size");
            };
            rounds.add(new Round(label, List.copyOf(matches)));
            remaining = winners;
        }
        Participant champion = remaining.getFirst();
        return new Result(champion.id(), champion.name(), List.copyOf(rounds));
    }
}
