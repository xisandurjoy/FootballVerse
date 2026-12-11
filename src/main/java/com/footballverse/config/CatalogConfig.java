package com.footballverse.config;

import com.footballverse.importer.DatasetImporter;
import com.footballverse.importer.PositionV2;
import com.footballverse.repository.CatalogRepository;
import com.footballverse.repository.MongoRoomStore;
import com.footballverse.service.HistoricalCatalog;
import com.footballverse.service.PortraitCatalog;
import com.footballverse.validation.DatasetReport;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.nio.file.Path;
import java.nio.file.Files;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.List;

@Configuration
@EnableScheduling
public class CatalogConfig {
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(CatalogConfig.class);
    private static final List<String> ARCHIVE_INPUTS = List.of(
            "FootballVerse_WorldCup_1970-2026.json", "FootballVerse_UCL_EuropeanCup_1970-2026.json",
            "FootballVerse_UCL_SquadCoverage.json", "FootballVerse_PositionEnrichment.json",
            PositionV2.FILE, PositionV2.SECONDARY_FILE);

    @Bean
    HistoricalCatalog historicalCatalog(@Value("${footballverse.datasets}") String directory) {
        var path = Path.of(directory);
        return PositionV2.apply(path, new DatasetImporter().read(path));
    }

    @Bean
    PortraitCatalog portraitCatalog(HistoricalCatalog catalog, @Value("${footballverse.datasets}") String directory,
                                    @Value("${footballverse.portraits-cache}") String cache) {
        return new PortraitCatalog(catalog.records(), Path.of(directory), Path.of(cache));
    }

    @Bean
    Clock clock() { return Clock.systemUTC(); }

    @Bean
    org.springframework.boot.ApplicationRunner importDatasets(HistoricalCatalog catalog,
            ObjectProvider<CatalogRepository> repository, DatasetReport report,
            ObjectProvider<MongoRoomStore> rooms,
            ObjectProvider<MongoTemplate> templates,
            @Value("${footballverse.report-path}") String reportPath,
            @Value("${footballverse.datasets}") String directory) {
        return args -> {
            if (!reportPath.isBlank()) {
                try { Files.writeString(Path.of(reportPath), report.markdown()); }
                catch (IOException failure) { throw new IllegalStateException("Unable to write dataset validation report", failure); }
            }
            var mongo = repository.getIfAvailable();
            if (mongo != null) {
                var fingerprint = archiveFingerprint(Path.of(directory));
                if (mongo.hasImport("archive", fingerprint)) {
                    LOGGER.info("Historical catalog is already synchronized");
                    return;
                }
                var template = templates.getObject();
                var first = catalog.records().getFirst().positionEnrichment();
                if (first != null && Integer.valueOf(2).equals(first.get("catalogVersion"))) {
                    if (template.getCollection("player_seasons").countDocuments() == 0) mongo.importCatalog(catalog);
                    LOGGER.info("Historical ratings synchronized: {} season records changed", mongo.syncRatings(catalog));
                    PositionV2.updateMongo(template, catalog);
                } else {
                    mongo.importCatalog(catalog);
                }
                rooms.getObject().ensureReadViews();
                mongo.recordImport("archive", fingerprint);
                LOGGER.info("Historical catalog upsert complete: {} season records", catalog.records().size());
            }
        };
    }

    private static String archiveFingerprint(Path directory) throws IOException {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            // Increment when an importer change must be reapplied to existing archive documents.
            digest.update("footballverse-archive-v1".getBytes(StandardCharsets.UTF_8));
            try (var output = new DigestOutputStream(OutputStream.nullOutputStream(), digest)) {
                for (String name : ARCHIVE_INPUTS) {
                    output.write(name.getBytes(StandardCharsets.UTF_8));
                    output.write(0);
                    var file = directory.resolve(name);
                    if (Files.isRegularFile(file)) Files.copy(file, output);
                    output.write(0);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }
}
