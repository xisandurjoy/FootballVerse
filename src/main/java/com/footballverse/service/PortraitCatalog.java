package com.footballverse.service;

import com.footballverse.model.CatalogData.SeasonPlayer;
import org.bson.Document;
import org.springframework.scheduling.annotation.Scheduled;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.text.Normalizer;
import java.util.*;

public final class PortraitCatalog {
    private static final org.slf4j.Logger LOGGER = LoggerFactory.getLogger(PortraitCatalog.class);
    private final Map<String, List<String>> byPlayer;
    private final Map<String, Set<String>> aliases = new HashMap<>();
    private final Path cacheDirectory;
    private record Cache(Map<String, Document> metadata, Map<String, List<String>> images) {}
    private volatile Cache cache = new Cache(Map.of(), Map.of());
    private FileTime loadedAt;

    public PortraitCatalog(List<SeasonPlayer> records, Path datasetDirectory) {
        this(records, datasetDirectory, datasetDirectory.resolve("portraits-v4"));
    }

    public PortraitCatalog(List<SeasonPlayer> records, Path datasetDirectory, Path cacheDirectory) {
        this.cacheDirectory = cacheDirectory;
        var licensed = read(datasetDirectory.resolve("FootballVerse_PortraitLicenses.json"));
        var local = read(datasetDirectory.resolve("FootballVerse_LocalPortraits.json"));
        var urlsByPlayer = new LinkedHashMap<String, Set<String>>();
        var playersByUrl = new HashMap<String, Set<String>>();
        for (var record : records) {
            String id = record.playerId();
            if (id != null) {
                aliases.computeIfAbsent(id, key -> new HashSet<>()).add(id);
                if (record.originalPlayerId() != null) {
                    aliases.computeIfAbsent(record.originalPlayerId(), key -> new HashSet<>()).add(id);
                }
            }
            if (id == null || record.provenance() == null
                    || !(record.provenance().get("profilePicture") instanceof Document photo)
                    || !(photo.get("fileName") instanceof String sourceFile)) continue;
            var url = licensed.get(Normalizer.normalize(sourceFile.replace('_', ' '), Normalizer.Form.NFC));
            if (url == null) continue;
            urlsByPlayer.computeIfAbsent(id, key -> new LinkedHashSet<>()).add(url);
            playersByUrl.computeIfAbsent(url, key -> new HashSet<>()).add(id);
        }
        var selected = new HashMap<String, Set<String>>();
        for (var record : records) {
            if (record.playerId() != null && record.originalPlayerId() != null
                    && local.containsKey(record.originalPlayerId())) {
                selected.computeIfAbsent(record.playerId(), id -> new LinkedHashSet<>())
                        .add(local.get(record.originalPlayerId()));
            }
        }
        urlsByPlayer.forEach((id, urls) -> {
            var unambiguous = urls.stream().filter(url -> playersByUrl.get(url).size() == 1).toList();
            if (!unambiguous.isEmpty()) selected.computeIfAbsent(id, key -> new LinkedHashSet<>()).addAll(unambiguous);
        });
        var indexed = new HashMap<String, List<String>>();
        selected.forEach((id, urls) -> indexed.put(id, List.copyOf(urls)));
        byPlayer = Map.copyOf(indexed);
        reload();
    }

    public PortraitCatalog() {
        byPlayer = Map.of();
        cacheDirectory = null;
    }

    public List<String> images(String canonicalPlayerId) {
        if (canonicalPlayerId == null) return List.of();
        var local = cache.images.get(canonicalPlayerId);
        return local == null ? byPlayer.getOrDefault(canonicalPlayerId, List.of()) : local;
    }

    public Map<String, Document> cachedPortraits() {
        return cache.metadata;
    }

    @Scheduled(fixedDelay = 5000)
    public void reload() {
        if (cacheDirectory == null) return;
        var index = cacheDirectory.resolve("index.json");
        if (!Files.isRegularFile(index)) return;
        try {
            var updatedAt = Files.getLastModifiedTime(index);
            if (updatedAt.equals(loadedAt)) return;
            var next = new HashMap<>(cache.metadata);
            Document.parse(Files.readString(index)).forEach((id, value) -> {
                if (!(value instanceof Document entry)) return;
                var asset = entry.getString("asset");
                var quality = entry.getInteger("quality", 0);
                if (asset == null || !asset.matches("[a-f0-9]{24}\\.webp") || quality < 1
                        || !Files.isRegularFile(cacheDirectory.resolve(asset))) return;
                var identities = new HashSet<>(aliases.getOrDefault(id, Set.of()));
                entry.getList("playerIds", String.class, List.of())
                        .forEach(alias -> identities.addAll(aliases.getOrDefault(alias, Set.of())));
                if (identities.size() != 1) return;
                var canonical = identities.iterator().next();
                var previous = next.get(canonical);
                if (previous == null || quality > previous.getInteger("quality", 0)) {
                    next.put(canonical, new Document(entry).append("canonicalPlayerId", canonical)
                            .append("url", "/portraits/v4/" + asset));
                }
            });
            var images = new HashMap<String, List<String>>();
            next.forEach((id, portrait) -> {
                var sources = new ArrayList<String>();
                sources.add("v4/" + portrait.getString("asset"));
                byPlayer.getOrDefault(id, List.of()).stream().filter(asset -> !asset.startsWith("https://"))
                        .forEach(sources::add);
                images.put(id, List.copyOf(sources));
            });
            cache = new Cache(Map.copyOf(next), Map.copyOf(images));
            loadedAt = updatedAt;
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("Could not refresh the v4 portrait cache: {}", failure.getClass().getSimpleName());
        }
    }

    private static Map<String, String> read(Path file) {
        var entries = new HashMap<String, String>();
        if (Files.isRegularFile(file)) {
            JsonMapper.builder().build().readTree(file.toFile()).properties()
                    .forEach(entry -> entries.put(entry.getKey(), entry.getValue().asString()));
        }
        return entries;
    }
}
