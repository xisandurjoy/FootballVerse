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
import java.time.Duration;

@RestController
public class PortraitController {
    private final Path cache;

    public PortraitController(@Value("${footballverse.portraits-cache}") String cache) {
        this.cache = Path.of(cache);
    }

    @GetMapping("/portraits/v4/{filename}")
    public ResponseEntity<FileSystemResource> portrait(@PathVariable String filename) {
        boolean credits = "credits.txt".equals(filename);
        if (!credits && !filename.matches("[a-f0-9]{24}\\.webp")) return ResponseEntity.notFound().build();
        var file = cache.resolve(filename);
        if (!Files.isRegularFile(file)) return ResponseEntity.notFound().build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(credits ? "text/plain;charset=UTF-8" : "image/webp"))
                .cacheControl(credits ? CacheControl.noCache() : CacheControl.maxAge(Duration.ofDays(365)).immutable())
                .body(new FileSystemResource(file));
    }
}
