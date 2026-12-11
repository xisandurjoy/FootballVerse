package com.footballverse.validation;

import com.footballverse.draft.Availability;
import com.footballverse.game.Formations;
import com.footballverse.model.CatalogData.*;
import com.footballverse.service.HistoricalCatalog;
import org.springframework.stereotype.Component;
import java.util.List;
import java.util.Collections;
import java.util.Comparator;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class DatasetReport {
    private final HistoricalCatalog catalog;
    private final Availability availability;

    public DatasetReport(HistoricalCatalog catalog, Availability availability) {
        this.catalog = catalog;
        this.availability = availability;
    }

    public String markdown() {
        var out = new StringBuilder("# FootballVerse dataset validation\n\n");
        out.append("Generated from the archive and separate position overlay using the application’s strict eligibility rules.\n\n");
        out.append("| Competition | Squads | Records | Unique footballers | Previously eligible records | Newly eligible records | Extra roles on eligible records | Remaining unverified outfield or unresolved records | Eligible unique footballers |\n");
        out.append("|---|---:|---:|---:|---:|---:|---:|---:|---:|\n");
        for (var competition : Competition.values()) {
            var rows = catalog.records().stream().filter(r -> r.competition() == competition).toList();
            long previous = rows.stream().filter(DatasetReport::originallyEligible).count();
            long current = rows.stream().filter(SeasonPlayer::eligible).count();
            out.append("| %s | %d | %d | %d | %d | %d | %d | %d | %d |%n".formatted(competition,
                    catalog.squads(competition).size(), rows.size(),
                    rows.stream().map(SeasonPlayer::playerId).distinct().count(), previous, current - previous,
                    rows.stream().filter(r -> originallyEligible(r) && r.positionEnrichment() != null).count(),
                    rows.size() - current,
                    rows.stream().filter(SeasonPlayer::eligible).map(SeasonPlayer::playerId).distinct().count()));
        }
        out.append("\n| Competition | Eligible canonical identities by natural position |\n|---|---|\n");
        for (var competition : Competition.values()) {
            var positions = catalog.eligibleIds(competition).entrySet().stream()
                    .sorted(Comparator.comparing(e -> e.getKey().name()))
                    .map(e -> e.getKey() + " " + e.getValue().size()).collect(Collectors.joining(", "));
            out.append("| %s | %s |%n".formatted(competition, positions));
        }
        out.append("\n| Competition | Seats | Room creation | Example viable formation plan |\n|---|---:|---|---|\n");
        for (var competition : Competition.values()) {
            for (int size : List.of(2, 4, 8, 16)) {
                var plan = availability.plan(competition, size);
                var pool = availability.poolSize(competition);
                String room = pool.supports(size) ? "Available" : String.format(
                        "Need %d GK, %d outfield and %d distinct. Have %d GK, %d outfield and %d distinct.",
                        size, 10 * size, 11 * size, pool.goalkeepers(), pool.outfield(), pool.total());
                out.append("| %s | %d | %s | %s |%n".formatted(competition, size, room,
                        plan.isEmpty() ? "No feasible formation plan" : String.join(", ", plan)));
            }
        }
        out.append("\nA formation column checks whether every participant can use that formation simultaneously. ");
        out.append("Mixed formations are checked against the actual lineup requirements at kickoff.\n\n");
        out.append("| Competition | Formation | 2 seats | 4 seats | 8 seats | 16 seats |\n|---|---|---|---|---|---|\n");
        for (var competition : Competition.values()) {
            for (var formation : Formations.ALL.keySet()) {
                out.append("| ").append(competition).append(" | ").append(formation).append(" |");
                for (int size : List.of(2, 4, 8, 16)) {
                    var needs = Collections.nCopies(size, Availability.positions(formation)).stream().flatMap(List::stream).toList();
                    var shortages = availability.shortages(competition, needs, Set.of());
                    String feasibility = availability.canFill(competition, needs, Set.of()) ? "Yes" :
                            shortages.isEmpty() ? "Shared-player bottleneck" : String.join("; ", shortages);
                    out.append(' ').append(feasibility).append(" |");
                }
                out.append('\n');
            }
        }
        out.append("\n| Competition | Era | Squads with eligible players / total squads | Eligible records / total records | Enriched records |\n");
        out.append("|---|---|---|---|---:|\n");
        for (var competition : Competition.values()) {
            for (int decade = 1970; decade <= 2020; decade += 10) {
                final int start = decade;
                var squads = catalog.squads(competition).stream().filter(s -> {
                    int year = Integer.parseInt(s.edition().substring(0, 4));
                    return year >= start && year < start + 10;
                }).toList();
                var rows = squads.stream().flatMap(s -> catalog.roster(s.id()).stream()).toList();
                long playable = squads.stream().filter(s -> catalog.roster(s.id()).stream().anyMatch(SeasonPlayer::eligible)).count();
                out.append("| %s | %ds | %d / %d | %d / %d | %d |%n".formatted(competition, decade,
                        playable, squads.size(), rows.stream().filter(SeasonPlayer::eligible).count(), rows.size(),
                        rows.stream().filter(r -> r.positionEnrichment() != null).count()));
            }
        }
        long incomplete = catalog.squads(Competition.UCL).stream()
                .filter(s -> !Boolean.TRUE.equals(s.coverage().getBoolean("registeredRosterComplete"))).count();
        out.append("\n- UCL registration coverage is incomplete for %d squads. The archive records competition appearances.%n".formatted(incomplete));
        out.append("- WC26 identifiers pending cross-season identity review and incomplete or candidate roles are excluded from strict picks. ");
        out.append("Exact 2026 secondary-source positions require the source’s draft-ready flag and a resolved player ID.\n");
        out.append("- Both sources already use integer FootballVerse ratings on a 1–99 scale. Ratings are preserved unchanged.\n");
        out.append("- Profile references are preserved for review. The UI uses local silhouettes because individual rights are uncleared.\n");
        return out.toString();
    }

    private static boolean originallyEligible(SeasonPlayer player) {
        var original = player.provenance();
        return player.name() != null && !player.name().isBlank() && !player.originalPlayerId().startsWith("WC26-")
                && Boolean.TRUE.equals(original.getBoolean("draftReady"))
                && Set.of("source_exact", "source_exact_goalkeeper", "secondary_source_exact")
                    .contains(original.getString("positionStatus"))
                && player.sourcePositions().stream().anyMatch(label -> Position.normalize(label) != null);
    }
}
