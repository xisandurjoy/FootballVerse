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
        return play(prepare(home), prepare(away));
    }

    public static final class Team {
        private final Participant participant;
        private final TeamRatings ratings;
        private final double[] scorerWeights;
        private final double totalWeight;
        private final int forwards;
        private final int defenders;

        private Team(Participant participant, double[] scorerWeights, int forwards, int defenders) {
            this.participant = participant;
            this.ratings = TeamRatings.from(participant.picks());
            this.scorerWeights = scorerWeights;
            this.totalWeight = Arrays.stream(scorerWeights).sum();
            this.forwards = forwards;
            this.defenders = defenders;
        }
    }

    public Team prepare(Participant participant) {
        var picks = participant.picks();
        var weights = new double[picks.size()];
        int forwards = 0, defenders = 0;
        for (int i = 0; i < picks.size(); i++) {
            var pick = picks.get(i);
            double attack = TeamRatings.attackWeight(pick.position());
            if (attack == 1) forwards++;
            if (TeamRatings.defenseWeight(pick.position()) == 1) defenders++;
            weights[i] = Math.max(.002, attack * attack) * Math.pow(pick.rating() / 80.0, 2);
        }
        return new Team(participant, weights, forwards, defenders);
    }

    public Match play(Team home, Team away) {
        int goalsA = goals(expected(home, away));
        int goalsB = goals(expected(away, home));
        Penalties penalties = goalsA == goalsB ? shootout(home.ratings.overall(), away.ratings.overall()) : null;
        boolean homeWins = penalties == null ? goalsA > goalsB : penalties.home > penalties.away;
        return new Match(side(home, goalsA, penalties == null ? null : penalties.home, homeWins),
                side(away, goalsB, penalties == null ? null : penalties.away, !homeWins));
    }

    private double expected(Team team, Team opponent) {
        var own = team.ratings;
        var other = opponent.ratings;
        double formation = .055 * (team.forwards - 2) - .04 * (opponent.defenders - 4);
        double effort = style(team.participant.style()) + style(opponent.participant.style()) * .7;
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

    private Side side(Team team, int goals, Integer penalties, boolean win) {
        var scorers = new LinkedHashMap<Pick, Integer>();
        var picks = team.participant.picks();
        for (int i = 0; i < goals; i++) {
            double ticket = random.nextDouble(team.totalWeight);
            Pick scorer = picks.getLast();
            for (int index = 0; index < picks.size(); index++) {
                ticket -= team.scorerWeights[index];
                if (ticket < 0) {
                    scorer = picks.get(index);
                    break;
                }
            }
            scorers.merge(scorer, 1, Integer::sum);
        }
        return new Side(team.participant.id(), team.participant.name(), goals, penalties, win, scorers.entrySet().stream()
                .map(e -> new Scorer(e.getKey().name(), e.getValue())).toList());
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
