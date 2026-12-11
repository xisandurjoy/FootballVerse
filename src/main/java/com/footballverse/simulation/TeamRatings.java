package com.footballverse.simulation;

import com.footballverse.model.Room.Pick;
import com.footballverse.model.CatalogData.Position;
import java.util.List;

public record TeamRatings(Integer overall, Integer attack, Integer defense) {
    public static TeamRatings from(List<Pick> picks) {
        if (picks.isEmpty()) return new TeamRatings(null, null, null);
        int overall = 0;
        double attackSum = 0, attackTotal = 0, defenseSum = 0, defenseTotal = 0;
        for (Pick pick : picks) {
            int rating = pick.rating();
            double attack = attackWeight(pick.position()), defense = defenseWeight(pick.position());
            overall += rating;
            attackSum += attack * rating;
            defenseSum += defense * rating;
            attackTotal += attack;
            defenseTotal += defense;
        }
        return new TeamRatings((int) Math.round((double) overall / picks.size()),
                attackTotal == 0 ? null : (int) Math.round(attackSum / attackTotal),
                defenseTotal == 0 ? null : (int) Math.round(defenseSum / defenseTotal));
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
