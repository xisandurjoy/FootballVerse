package com.footballverse.controller;

import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {
    private final ApplicationAvailability availability;

    public HealthController(ApplicationAvailability availability) {
        this.availability = availability;
    }

    @GetMapping("/healthz")
    public ResponseEntity<Void> readiness() {
        return ResponseEntity.status(availability.getReadinessState() == ReadinessState.ACCEPTING_TRAFFIC ? 200 : 503).build();
    }
}
