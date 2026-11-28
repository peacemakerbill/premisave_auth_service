package com.premisave.auth.controller;

import com.premisave.auth.dto.TechnicianDtos.ApplicationSummary;
import com.premisave.auth.dto.TechnicianDtos.Decision;
import com.premisave.auth.dto.TechnicianDtos.StaffApplicationView;
import com.premisave.auth.dto.TechnicianDtos.StatsView;
import com.premisave.auth.dto.application.ApplicationDtos.PageResponse;
import com.premisave.auth.enums.TechnicianApplicationStatus;
import com.premisave.auth.service.application.TechnicianApplicationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * The review desk for technician applications. Staff roles may read; only ADMIN, OPERATIONS and FINANCE may approve,
 * and the service enforces that again.
 */
@RestController
@RequestMapping("/staff/technician-applications")
public class StaffTechnicianApplicationController {

    private final TechnicianApplicationService service;

    public StaffTechnicianApplicationController(TechnicianApplicationService service) {
        this.service = service;
    }

    /**
     * The review queue.
     * q: application number, name, email, phone or city.
     * status: one or more, comma separated (default: everything except drafts).
     * sort: oldest (default), newest or updated.
     */
    @GetMapping
    public ResponseEntity<PageResponse<ApplicationSummary>> search(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) List<TechnicianApplicationStatus> status,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(service.search(q, status, sort, page, size));
    }

    @GetMapping("/stats")
    public ResponseEntity<StatsView> stats() {
        return ResponseEntity.ok(service.stats());
    }

    @GetMapping("/{id}")
    public ResponseEntity<StaffApplicationView> get(@PathVariable String id) {
        return ResponseEntity.ok(service.get(id));
    }

    /** START_REVIEW, REQUEST_INFO, REJECT or APPROVE. */
    @PostMapping("/{id}/decision")
    public ResponseEntity<StaffApplicationView> decide(@PathVariable String id, @RequestBody Decision body) {
        return ResponseEntity.ok(service.decide(id, body));
    }

    @GetMapping("/{id}/documents/{documentId}/download")
    public ResponseEntity<byte[]> download(@PathVariable String id, @PathVariable String documentId,
                                           @RequestParam(defaultValue = "false") boolean download) {
        return TechnicianApplicationController.file(service.downloadForStaff(id, documentId), download);
    }
}
