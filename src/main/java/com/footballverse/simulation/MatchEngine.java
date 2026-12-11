package com.footballverse.simulation;

import com.footballverse.model.Room.Participant;
import com.footballverse.model.Room.Style;
import com.footballverse.model.Room.Pick;
import com.footballverse.tournament.Tournament.*;
import java.util.*;
import java.util.random.RandomGenerator;

public final class MatchEngine {
    private final RandomGenerator random;

    public MatchEngine(RandomGenerator random) { this.random = random; }

    public Match play(Participant home, Participant away) {
        var a = TeamRatings.from(home.picks());
        var b = TeamRatings.from(away.picks());
        int goalsA = goals(expected(home, a, away, b));
        int goalsB = goals(expected(away, b, home, a));
        Penalties penalties = goalsA == goalsB ? shootout(a.overall(), b.overall()) : null;
        boolean homeWins = penalties == null ? goalsA > goalsB : penalties.home > penalties.away;
        return new Match(side(home, goalsA, penalties == null ? null : penalties.home, homeWins),
                side(away, goalsB, penalties == null ? null : penalties.away, !homeWins));
    }

    private double expected(Participant team, TeamRatings own, Participant opponent, TeamRatings other) {
        long forwards = team.picks().stream().filter(p -> TeamRatings.attackWeight(p.position()) == 1).count();
        long defenders = opponent.picks().stream().filter(p -> TeamRatings.defenseWeight(p.position()) == 1).count();
        double formation = .055 * (forwards - 2) - .04 * (defenders - 4);
        double effort = style(team.style()) + style(opponent.style()) * .7;
        double quality = (own.attack() - other.defense()) * .026 + (own.overall() - other.overall()) * .012;
        double variation = random.nextDouble(-.13, .13);
        return Math.clamp(1.37 * Math.exp(quality + effort + formation + variation), .22, 4.2);
    }

    private double style(Style style) {
        return switch (style) {
            case ATTACKING -> .14;
            case DEFENSIVE -> -.14;
            case BALANCED -> 0;
        };
    }

    private int goals(double expectation) {
        double threshold = Math.exp(-expectation);
        double product = random.nextDouble();
        int count = 0;
        while (product > threshold) {
            count++;
            product *= random.nextDouble();
        }
        return count;
    }

    private Side side(Participant team, int goals, Integer penalties, boolean win) {
        var scorers = new LinkedHashMap<Pick, Integer>();
        var picks = team.picks();
        double total = picks.stream().mapToDouble(this::scoringWeight).sum();
        for (int i = 0; i < goals; i++) {
            double ticket = random.nextDouble(total);
            Pick scorer = picks.getLast();
            for (Pick pick : picks) {
                ticket -= scoringWeight(pick);
                if (ticket < 0) {
                    scorer = pick;
                    break;
                }
            }
            scorers.merge(scorer, 1, Integer::sum);
        }
        return new Side(team.id(), team.name(), goals, penalties, win, scorers.entrySet().stream()
                .map(e -> new Scorer(e.getKey().name(), e.getValue())).toList());
    }

    private double scoringWeight(Pick pick) {
        double position = TeamRatings.attackWeight(pick.position());
        return Math.max(.002, position * position) * Math.pow(pick.rating() / 80.0, 2);
    }

    private record Penalties(int home, int away) {}
    private Penalties shootout(int homeRating, int awayRating) {
        double a = Math.clamp(.75 + (homeRating - awayRating) * .003, .60, .88);
        double b = Math.clamp(.75 + (awayRating - homeRating) * .003, .60, .88);
        int home = 0, away = 0;
        for (int kicks = 0; kicks < 5; kicks++) {
            if (random.nextDouble() < a) home++;
            if (home > away + 5 - kicks) return new Penalties(home, away);
            if (random.nextDouble() < b) away++;
            if (Math.abs(home - away) > 4 - kicks) return new Penalties(home, away);
        }
        for (int round = 0; home == away && round < 30; round++) {
            if (random.nextDouble() < a) home++;
            if (random.nextDouble() < b) away++;
        }
        if (home == away) {
            if (random.nextDouble() < a * (1 - b) / (a * (1 - b) + b * (1 - a))) home++;
            else away++;
        }
        return new Penalties(home, away);
    }
}
