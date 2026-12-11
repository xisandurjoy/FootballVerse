package com.footballverse.simulation;

import com.footballverse.model.Room.Pick;
import com.footballverse.model.CatalogData.Position;
import java.util.List;

public record TeamRatings(Integer overall, Integer attack, Integer defense) {
    public static TeamRatings from(List<Pick> picks) {
        if (picks.isEmpty()) return new TeamRatings(null, null, null);
        return new TeamRatings((int) Math.round(picks.stream().mapToInt(Pick::rating).average().orElseThrow()),
                weighted(picks, true), weighted(picks, false));
    }

    private static Integer weighted(List<Pick> picks, boolean attack) {
        double sum = 0;
        double total = 0;
        for (Pick pick : picks) {
            double weight = attack ? attackWeight(pick.position()) : defenseWeight(pick.position());
            sum += weight * pick.rating();
            total += weight;
        }
        return total == 0 ? null : (int) Math.round(sum / total);
    }

    static double attackWeight(Position position) {
        return switch (position) {
            case GK -> 0;
            case CB -> .08;
            case LB, RB, LWB, RWB -> .27;
            case DM -> .42;
            case CM, LM, RM -> .68;
            case AM -> .82;
            case LW, RW, CF, ST -> 1;
        };
    }

    static double defenseWeight(Position position) {
        return switch (position) {
            case GK -> 1.2;
            case CB, LB, RB, LWB, RWB -> 1;
            case DM -> .82;
            case CM, LM, RM -> .55;
            case AM -> .3;
            case LW, RW, CF, ST -> .17;
        };
    }
}
