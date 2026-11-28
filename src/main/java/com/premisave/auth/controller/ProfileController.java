package com.premisave.auth.controller;

import com.premisave.auth.dto.PasswordChangeRequest;
import com.premisave.auth.dto.ProfileUpdateRequest;
import com.premisave.auth.dto.ProfileUploadResponse;
import com.premisave.auth.dto.UserDirectoryDto;
import com.premisave.auth.dto.UserDto;
import com.premisave.auth.enums.IdType;
import com.premisave.auth.exception.ApiException;
import com.premisave.auth.idverify.IdVerificationResult;
import com.premisave.auth.idverify.IdVerificationService;
import com.premisave.auth.service.ProfileService;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/profile")
public class ProfileController {

    private final ProfileService profileService;
    private final IdVerificationService idVerification;

    public ProfileController(ProfileService profileService, IdVerificationService idVerification) {
        this.profileService = profileService;
        this.idVerification = idVerification;
    }

    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<UserDto> getCurrentUserProfile() {
        UserDto userDto = profileService.getCurrentUserProfile();
        return ResponseEntity.ok(userDto);
    }

    /**
     * public profile of another user
     */
    @GetMapping("/user/{userId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<UserDto> getUserPublicProfile(@PathVariable String userId) {
        UserDto userDto = profileService.getUserPublicProfile(userId);
        return ResponseEntity.ok(userDto);
    }

    /**
     * Search users by name, username, email, etc.
     */
    @GetMapping("/search")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<UserDto>> searchUsers(@RequestParam String query) {
        if (query == null || query.trim().isEmpty()) {
            throw ApiException.badRequest("Enter a name, username or email to search for.");
        }
        
        List<UserDto> users = profileService.searchUsers(query.trim());
        return ResponseEntity.ok(users);
    }

    /**
     * List all active users (for browsing/discovery)
     */
    @GetMapping("/all")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<UserDto>> getAllUsers() {
        List<UserDto> users = profileService.getAllUsers();
        return ResponseEntity.ok(users);
    }

    /**
     * Public user directory — no auth required.
     * Returns id, email, and phone number for all active, non-archived users.
     */
    @GetMapping("/public/directory")
    public ResponseEntity<List<UserDirectoryDto>> getPublicUserDirectory() {
        return ResponseEntity.ok(profileService.getPublicUserDirectory());
    }

    @PutMapping("/update")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Map<String, String>> updateProfile(@Valid @RequestBody ProfileUpdateRequest request) {
        profileService.updateProfile(request);
        return ResponseEntity.ok(Map.of("message", "Profile updated successfully"));
    }

    @PostMapping("/upload-profile-picture")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ProfileUploadResponse> uploadProfilePicture(@RequestParam MultipartFile file) {
        ProfileUploadResponse response = profileService.uploadProfilePic(file);
        return ResponseEntity.ok(response);
    }

    /**
     * Checks a photo of a national ID, driving licence, passport or residence permit and, when it passes, saves the
     * document number on the profile. The answer comes back at once: VERIFIED, REJECTED with the checks that failed, or
     * NEEDS_NUMBER when the number has to be typed. The picture is not kept.
     */
    @PostMapping(value = "/id-verification", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<IdVerificationResult> verifyId(Authentication authentication,
                                                         @RequestParam IdType idType,
                                                         @RequestParam MultipartFile front,
                                                         @RequestParam(required = false) MultipartFile back,
                                                         @RequestParam(required = false) String idNumber) {
        return ResponseEntity.ok(idVerification.verify(authentication.getName(), idType, front, back, idNumber));
    }

    /** Whether the document is verified, which kind, the number with all but its last four characters hidden, and the tries left today. */
    @GetMapping("/id-verification")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<IdVerificationResult> idVerificationStatus(Authentication authentication) {
        return ResponseEntity.ok(idVerification.status(authentication.getName()));
    }

    @PostMapping("/change-password")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Map<String, String>> changePassword(@Valid @RequestBody PasswordChangeRequest request) {
        profileService.updatePassword(
            request.getCurrentPassword(), 
            request.getNewPassword(), 
            request.getConfirmPassword()
        );
        return ResponseEntity.ok(Map.of("message", "Password changed successfully"));
    }
}