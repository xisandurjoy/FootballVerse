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
import java.time.Clock;

@Configuration
@EnableScheduling
public class CatalogConfig {
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(CatalogConfig.class);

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
            @Value("${footballverse.report-path}") String reportPath) {
        return args -> {
            if (!reportPath.isBlank()) {
                try { Files.writeString(Path.of(reportPath), report.markdown()); }
                catch (IOException failure) { throw new IllegalStateException("Unable to write dataset validation report", failure); }
            }
            var mongo = repository.getIfAvailable();
            if (mongo != null) {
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
                LOGGER.info("Historical catalog upsert complete: {} season records", catalog.records().size());
            }
        };
    }
}
