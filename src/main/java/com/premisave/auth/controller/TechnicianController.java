package com.premisave.auth.controller;

import com.premisave.auth.dto.TechnicianDtos.AvailabilityInput;
import com.premisave.auth.dto.TechnicianDtos.LocationInput;
import com.premisave.auth.dto.TechnicianDtos.MyTechnicianView;
import com.premisave.auth.dto.TechnicianDtos.ProfileUpdate;
import com.premisave.auth.dto.TechnicianDtos.ReviewView;
import com.premisave.auth.dto.TechnicianDtos.SkillInput;
import com.premisave.auth.dto.TechnicianDtos.TechnicianView;
import com.premisave.auth.dto.application.ApplicationDtos.PageResponse;
import com.premisave.auth.enums.TechnicianCategory;
import com.premisave.auth.service.application.TechnicianProfileService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Technician profiles. Everyone signed in can look technicians up; only a technician can change their own profile.
 * Jobs, quotes and payments are handled by the property service, which also uses these lookups.
 */
@RestController
@RequestMapping("/technicians")
public class TechnicianController {

    private final TechnicianProfileService service;

    public TechnicianController(TechnicianProfileService service) {
        this.service = service;
    }

    /**
     * Find technicians. Only accounts with the technician role appear.
     * lat and lng: where the customer is; results then carry a distance and are sorted nearest first.
     */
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
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(service.search(category, q, lat, lng, maxKm, availableOnly, inServiceAreaOnly,
                minRating, sort, page, size));
    }

    @GetMapping("/me")
    public ResponseEntity<MyTechnicianView> me() {
        return ResponseEntity.ok(service.me());
    }

    @PatchMapping("/me")
    public ResponseEntity<MyTechnicianView> update(@RequestBody ProfileUpdate body) {
        return ResponseEntity.ok(service.update(body));
    }

    /** Add a skill one at a time, or change the level of one already listed. */
    @PostMapping("/me/skills")
    public ResponseEntity<MyTechnicianView> addSkill(@RequestBody SkillInput body) {
        return ResponseEntity.ok(service.addSkill(body));
    }

    @DeleteMapping("/me/skills")
    public ResponseEntity<MyTechnicianView> removeSkill(@RequestParam String name) {
        return ResponseEntity.ok(service.removeSkill(name));
    }

    @PutMapping("/me/availability")
    public ResponseEntity<MyTechnicianView> availability(@RequestBody AvailabilityInput body) {
        return ResponseEntity.ok(service.setAvailability(body));
    }

    /** Share where I am now, so customers see who is truly near. */
    @PutMapping("/me/location")
    public ResponseEntity<MyTechnicianView> location(@RequestBody LocationInput body) {
        return ResponseEntity.ok(service.setLocation(body));
    }

    @DeleteMapping("/me/location")
    public ResponseEntity<MyTechnicianView> stopSharingLocation() {
        return ResponseEntity.ok(service.clearLocation());
    }

    @GetMapping("/{userId}")
    public ResponseEntity<TechnicianView> get(@PathVariable String userId,
                                              @RequestParam(required = false) Double lat,
                                              @RequestParam(required = false) Double lng) {
        return ResponseEntity.ok(service.viewOf(userId, lat, lng));
    }

    @GetMapping("/{userId}/reviews")
    public ResponseEntity<List<ReviewView>> reviews(@PathVariable String userId, @RequestParam(defaultValue = "20") int limit) {
        return ResponseEntity.ok(service.reviewsOf(userId, limit));
    }
}
