package com.premisave.auth.controller;

import com.premisave.auth.dto.TechnicianDtos.RatingInput;
import com.premisave.auth.dto.TechnicianDtos.ReviewView;
import com.premisave.auth.dto.TechnicianDtos.TechnicianView;
import com.premisave.auth.dto.application.ApplicationDtos.PageResponse;
import com.premisave.auth.enums.TechnicianCategory;
import com.premisave.auth.service.application.TechnicianProfileService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Technician lookups for the property service, which owns the jobs. Protected by the ApiKeyFilter (X-API-Key), never
 * called by end users.
 */
@RestController
@RequestMapping("/internal/technicians")
public class InternalTechnicianController {

    private final TechnicianProfileService service;

    public InternalTechnicianController(TechnicianProfileService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<PageResponse<TechnicianView>> search(
            @RequestParam(required = false) TechnicianCategory category,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng,
            @RequestParam(required = false) Double maxKm,
            @RequestParam(defaultValue = "false") boolean availableOnly,
            @RequestParam(defaultValue = "false") boolean inServiceAreaOnly,
            @RequestParam(required = false) Double minRating,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return ResponseEntity.ok(service.search(category, q, lat, lng, maxKm, availableOnly, inServiceAreaOnly,
                minRating, sort, page, size));
    }

    @GetMapping("/{userId}")
    public ResponseEntity<TechnicianView> get(@PathVariable String userId,
                                              @RequestParam(required = false) Double lat,
                                              @RequestParam(required = false) Double lng) {
        return ResponseEntity.ok(service.viewOf(userId, lat, lng));
    }

    @PostMapping("/by-ids")
    public ResponseEntity<List<TechnicianView>> byIds(@RequestBody List<String> ids,
                                                      @RequestParam(required = false) Double lat,
                                                      @RequestParam(required = false) Double lng) {
        return ResponseEntity.ok(service.byIds(ids, lat, lng));
    }

    @GetMapping("/{userId}/reviews")
    public ResponseEntity<List<ReviewView>> reviews(@PathVariable String userId, @RequestParam(defaultValue = "20") int limit) {
        return ResponseEntity.ok(service.reviewsOf(userId, limit));
    }

    @PostMapping("/{userId}/ratings")
    public ResponseEntity<ReviewView> rate(@PathVariable String userId, @RequestBody RatingInput body) {
        return ResponseEntity.status(201).body(service.rate(userId, body));
    }

    @PostMapping("/{userId}/job-completed")
    public ResponseEntity<Map<String, String>> jobCompleted(@PathVariable String userId) {
        service.jobCompleted(userId);
        return ResponseEntity.ok(Map.of("status", "ok"));
    }
}
