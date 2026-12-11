package com.footballverse.game;

import com.footballverse.model.CatalogData.Position;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.Collections;

public final class Formations {
    public record Slot(int id, Position position, double x, double y) {}
    public static final Map<String, List<Slot>> ALL;

    static {
        var formations = new LinkedHashMap<String, List<Slot>>();
        formations.put("4-3-3", rows("LW ST RW", "CM DM CM", "LB CB CB RB", "GK"));
        formations.put("4-4-2", rows("ST ST", "LM CM CM RM", "LB CB CB RB", "GK"));
        formations.put("4-2-3-1", rows("ST", "LW AM RW", "DM DM", "LB CB CB RB", "GK"));
        formations.put("3-5-2", rows("ST ST", "LM CM DM CM RM", "CB CB CB", "GK"));
        formations.put("3-4-3", rows("LW ST RW", "LM CM CM RM", "CB CB CB", "GK"));
        formations.put("4-1-4-1", rows("ST", "LM CM CM RM", "DM", "LB CB CB RB", "GK"));
        formations.put("4-3-1-2", rows("ST ST", "AM", "CM DM CM", "LB CB CB RB", "GK"));
        formations.put("5-3-2", rows("ST ST", "CM DM CM", "LB CB CB CB RB", "GK"));
        formations.put("5-4-1", rows("ST", "LM CM CM RM", "LB CB CB CB RB", "GK"));
        formations.put("3-5-2 (Wing-backs)", rows("ST ST", "CM DM CM", "LWB CB CB CB RWB", "GK"));
        formations.put("4-4-1-1", rows("ST", "CF", "LM CM CM RM", "LB CB CB RB", "GK"));
        ALL = Collections.unmodifiableMap(formations);
    }

    private Formations() {}

    private static List<Slot> rows(String... lines) {
        var slots = new ArrayList<Slot>();
        for (int row = 0; row < lines.length; row++) {
            var positions = lines[row].split(" ");
            for (int col = 0; col < positions.length; col++) {
                double x = positions.length == 1 ? 50 : 13 + 74.0 * col / (positions.length - 1);
                double y = 13 + 75.0 * row / (lines.length - 1);
                if (positions[col].equals("DM") && positions.length > 2) y += 6;
                slots.add(new Slot(slots.size(), Position.valueOf(positions[col]), x, y));
            }
        }
        if (slots.size() != 11) throw new IllegalStateException("A formation must have eleven slots");
        return List.copyOf(slots);
    }
}
