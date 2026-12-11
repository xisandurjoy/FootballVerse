package com.footballverse.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;

@RestController
public class PortraitController {
    private static final MediaType WEBP = MediaType.parseMediaType("image/webp");
    private static final MediaType TEXT = MediaType.parseMediaType("text/plain;charset=UTF-8");
    private static final CacheControl IMMUTABLE = CacheControl.maxAge(Duration.ofDays(365)).immutable();
    private final Path cache;

    public PortraitController(@Value("${footballverse.portraits-cache}") String cache) {
        this.cache = Path.of(cache);
    }

    @GetMapping("/portraits/v4/{filename}")
    public ResponseEntity<FileSystemResource> portrait(@PathVariable String filename) throws IOException {
        boolean credits = "credits.txt".equals(filename);
        if (!credits && !filename.matches("[a-f0-9]{24}\\.webp")) return ResponseEntity.notFound().build();
        var file = cache.resolve(filename);
        try {
            var attributes = Files.readAttributes(file, BasicFileAttributes.class);
            if (!attributes.isRegularFile()) return ResponseEntity.notFound().build();
            return ResponseEntity.ok().contentType(credits ? TEXT : WEBP)
                    .cacheControl(credits ? CacheControl.noCache() : IMMUTABLE)
                    .lastModified(attributes.lastModifiedTime().toMillis())
                    .contentLength(attributes.size())
                    .body(new FileSystemResource(file));
        } catch (NoSuchFileException missing) {
            return ResponseEntity.notFound().build();
        }
    }
}
