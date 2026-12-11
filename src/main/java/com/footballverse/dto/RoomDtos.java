package com.footballverse.dto;

import com.footballverse.draft.DraftEngine.Dice;
import com.footballverse.draft.DraftEngine.DiceView;
import com.footballverse.game.Formations.Slot;
import com.footballverse.model.CatalogData.Competition;
import com.footballverse.model.Room.*;
import com.footballverse.simulation.TeamRatings;
import com.footballverse.tournament.Tournament.Result;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.Map;

public final class RoomDtos {
    private RoomDtos() {}
    public record Create(@NotNull Competition competition, @NotNull Format format, int capacity, int seconds) {}
    public record Guest(String code, String token) {}
    public record Settings(@NotBlank @Size(max = 28) String name, @NotBlank String formation, @NotNull Style style,
                           @NotNull @PositiveOrZero Long revision) {}
    public record Ready(boolean ready, @NotNull @PositiveOrZero Long revision) {}
    public record Revision(@NotNull @PositiveOrZero Long revision) {}
    public record Roll(@NotNull Dice action, @NotNull @PositiveOrZero Long revision) {}
    public record Confirm(@NotBlank @Size(max = 100) String recordId, @Min(0) @Max(10) int slot,
                          @NotNull @PositiveOrZero Long revision) {}
    public record Rearrange(@NotBlank @Size(max = 100) String recordId, @NotNull @Min(0) @Max(10) Integer slot,
                            @NotNull @PositiveOrZero Long revision) {}
    public record Member(String id, String name, String formation, Style style, boolean configured, boolean ready, boolean host,
                         boolean connected, int pickCount, List<Pick> picks, TeamRatings ratings,
                         Map<String, List<Integer>> rearrangements) {}
    public record View(String code, long revision, long serverTime, String you, Competition competition,
                       Format format, int capacity, int seconds, Phase phase, List<Member> participants,
                       boolean canStart, String availabilityError, DiceView dice, Result result, String rematchCode,
                       Map<String, List<String>> yourPortraits) {}
    public record Options(Map<String, List<Slot>> formations, Map<Competition, Map<Integer, Boolean>> availability) {}
}
