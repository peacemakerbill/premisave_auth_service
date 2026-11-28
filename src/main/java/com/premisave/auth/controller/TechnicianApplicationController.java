package com.premisave.auth.controller;

import com.premisave.auth.dto.TechnicianDtos.ApplicationForm;
import com.premisave.auth.dto.TechnicianDtos.ApplicationView;
import com.premisave.auth.dto.TechnicianDtos.Meta;
import com.premisave.auth.dto.TechnicianDtos.MineResponse;
import com.premisave.auth.enums.TechnicianDocumentType;
import com.premisave.auth.service.application.TechnicianApplicationService;
import com.premisave.auth.service.application.TechnicianApplicationService.DownloadedFile;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;

/**
 * The applicant's side of applying to become a technician. Any signed-in user may call these; the service decides
 * whether the account is allowed to apply.
 */
@RestController
@RequestMapping("/technician-applications")
public class TechnicianApplicationController {

    private final TechnicianApplicationService service;

    public TechnicianApplicationController(TechnicianApplicationService service) {
        this.service = service;
    }

    /** Kinds of work, skill levels, the document checklist, skill suggestions and upload limits. */
    @GetMapping("/meta")
    public ResponseEntity<Meta> meta() {
        return ResponseEntity.ok(service.meta());
    }

    /** My latest application, and whether I may start one. */
    @GetMapping("/mine")
    public ResponseEntity<MineResponse> mine() {
        return ResponseEntity.ok(service.mine());
    }

    /** Create or update my draft. Anything left out of the body stays as it was. */
    @PatchMapping("/mine")
    public ResponseEntity<ApplicationView> save(@RequestBody(required = false) ApplicationForm form) {
        return ResponseEntity.ok(service.save(form));
    }

    @PostMapping(value = "/mine/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApplicationView> upload(@RequestParam TechnicianDocumentType type,
                                                  @RequestParam MultipartFile file,
                                                  @RequestParam(required = false) String description) {
        return ResponseEntity.status(201).body(service.uploadDocument(type, file, description));
    }

    @DeleteMapping("/mine/documents/{documentId}")
    public ResponseEntity<ApplicationView> delete(@PathVariable String documentId) {
        return ResponseEntity.ok(service.deleteDocument(documentId));
    }

    @GetMapping("/mine/documents/{documentId}/download")
    public ResponseEntity<byte[]> download(@PathVariable String documentId,
                                           @RequestParam(defaultValue = "false") boolean download) {
        return file(service.downloadMine(documentId), download);
    }

    @PostMapping("/mine/submit")
    public ResponseEntity<ApplicationView> submit() {
        return ResponseEntity.ok(service.submit());
    }

    @PostMapping("/mine/withdraw")
    public ResponseEntity<ApplicationView> withdraw() {
        return ResponseEntity.ok(service.withdraw());
    }

    static ResponseEntity<byte[]> file(DownloadedFile doc, boolean download) {
        ContentDisposition disposition = (download ? ContentDisposition.attachment() : ContentDisposition.inline())
                .filename(doc.fileName() == null ? "document" : doc.fileName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .contentType(MediaType.parseMediaType(doc.mimeType()))
                .contentLength(doc.content().length)
                .body(doc.content());
    }
}
