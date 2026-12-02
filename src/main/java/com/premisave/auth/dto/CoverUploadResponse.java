package com.premisave.auth.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** The answer to saving or removing a profile cover photo. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CoverUploadResponse {

    private String message;

    /** The address of the new cover photo, or null after it was removed. */
    private String coverPhotoUrl;

    private boolean success;
}
