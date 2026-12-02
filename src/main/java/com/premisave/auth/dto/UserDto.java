package com.premisave.auth.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.premisave.auth.enums.IdType;
import com.premisave.auth.enums.Language;
import com.premisave.auth.enums.Role;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Data
@JsonPropertyOrder({
    "id", "username", "email",
    "firstName", "middleName", "lastName", "fullName", "displayName",
    "phoneNumber", "country", "address1", "address2",
    "language", "profilePictureUrl", "coverPhotoUrl",
    "idType", "idNumber", "idVerified", "idVerifiedAt", "idExpiresAt", "profileComplete", "missingProfileItems",
    "role",
    "active", "verified", "archived",
    "password"
})
public class UserDto {

    // Identification
    private String id;
    private String username;

    /** True while the username was generated for the user and they have not chosen their own yet. */
    private boolean usernameGenerated;
    private String email;

    // Personal Information
    private String firstName;
    private String middleName;
    private String lastName;

    // Contact & Location
    private String phoneNumber;
    private String country;
    private String address1;
    private String address2;

    // Preferences
    private Language language;
    private String profilePictureUrl;

    /** The wide picture at the top of the profile, or null. */
    private String coverPhotoUrl;

    // Identity document. The number is the full number for the person themselves and hidden for everyone else.
    private IdType idType;
    private String idNumber;
    private Boolean idVerified;
    private LocalDateTime idVerifiedAt;
    private LocalDate idExpiresAt;

    /** A profile is complete when it has a name, a phone number and a verified identity document. */
    private Boolean profileComplete;

    /** What is still missing, in words a person can act on. Empty when the profile is complete. */
    private List<String> missingProfileItems;

    // Authorization
    private Role role;

    // Account Status (boxed Boolean so null = "not provided" vs false = "explicitly set to false")
    private Boolean active;
    private Boolean verified;
    private Boolean archived;

    // Security (should always be null in responses)
    private String password;

    /**
     * Computed convenience field for cross-service consumers (e.g.
     * property-service's own UserDto, deserialized from /profile/me) that
     * expect a single fullName rather than firstName/middleName/lastName.
     * No backing field — Jackson serializes this as "fullName" automatically
     * because it's a public no-arg getter following bean convention.
     */
    /**
     * The name to show for this user: first and last name, falling back to the username.
     * Computed like fullName, so it is always in step with the name fields.
     */
    public String getDisplayName() {
        StringBuilder sb = new StringBuilder();
        if (firstName != null && !firstName.isBlank()) {
            sb.append(firstName.trim());
        }
        if (lastName != null && !lastName.isBlank()) {
            if (sb.length() > 0) sb.append(" ");
            sb.append(lastName.trim());
        }
        if (sb.length() > 0) {
            return sb.toString();
        }
        return username != null && !username.isBlank() && !username.contains("@") ? username : null;
    }

    public String getFullName() {
        StringBuilder sb = new StringBuilder();
        if (firstName != null && !firstName.isBlank()) {
            sb.append(firstName.trim());
        }
        if (middleName != null && !middleName.isBlank()) {
            if (sb.length() > 0) sb.append(" ");
            sb.append(middleName.trim());
        }
        if (lastName != null && !lastName.isBlank()) {
            if (sb.length() > 0) sb.append(" ");
            sb.append(lastName.trim());
        }
        return sb.length() > 0 ? sb.toString() : null;
    }
}