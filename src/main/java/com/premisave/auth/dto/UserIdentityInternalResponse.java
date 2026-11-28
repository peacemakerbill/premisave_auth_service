package com.premisave.auth.dto;

import com.premisave.auth.enums.IdType;

import java.time.LocalDateTime;

/**
 * What another Premisave service gets about one person over the internal, API-key protected channel: the contact
 * details and the verified identity document that tenant registration and payments need. Field names match what the
 * property service's own UserDto reads. The document number is included here and nowhere that a browser can reach.
 */
public record UserIdentityInternalResponse(
        String id,
        String email,
        String fullName,
        String firstName,
        String lastName,
        String phoneNumber,
        String address1,
        String country,
        String profilePictureUrl,
        String role,
        boolean active,
        boolean verified,
        IdType idType,
        String idNumber,
        boolean idVerified,
        LocalDateTime idVerifiedAt,
        LocalDateTime createdAt,
        LocalDateTime lastLoginAt) {
}
