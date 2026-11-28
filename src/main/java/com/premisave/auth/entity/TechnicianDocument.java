package com.premisave.auth.entity;

import com.premisave.auth.enums.TechnicianDocumentType;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.UUID;

/** One file attached to a technician application. The file lives in document storage; only its key is kept here. */
@Data
public class TechnicianDocument {

    private String id = UUID.randomUUID().toString();
    private TechnicianDocumentType type;
    private String originalFileName;
    private String storedFileName;
    private String mimeType;
    private long sizeBytes;
    private String sha256;

    /** "folder/file" inside the storage directory. Never a full path. */
    private String storageKey;

    /** Optional note about the file, such as "Plumbing level 2, 2021". */
    private String description;

    private LocalDateTime uploadedAt = LocalDateTime.now();
}
