package com.allyxzs.ghosttrace.api;

import com.allyxzs.ghosttrace.service.IngestionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/events")
public class IngestionController {

    private final IngestionService ingestion;

    public IngestionController(IngestionService ingestion) {
        this.ingestion = ingestion;
    }

    @PostMapping
    public ResponseEntity<IngestionService.IngestionResult> ingest(@Valid @RequestBody IngestionService.EventRequest request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ingestion.ingest(request));
    }
}
