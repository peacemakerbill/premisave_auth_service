package com.premisave.auth.service;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import com.premisave.auth.dto.ProfileUpdateRequest;
import com.premisave.auth.dto.ProfileUploadResponse;
import com.premisave.auth.dto.UserDirectoryDto;
import com.premisave.auth.dto.UserDto;
import com.premisave.auth.entity.User;
import com.premisave.auth.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class ProfileService {

    private final UserRepository userRepository;
    private final Cloudinary cloudinary;
    private final PasswordEncoder passwordEncoder;

    private static final Set<String> ALLOWED_CONTENT_TYPES = new HashSet<>(
            Arrays.asList("image/jpeg", "image/png", "image/gif", "image/webp"));

    @Value("${spring.servlet.multipart.max-file-size:10MB}")
    private String maxFileSizeStr;
    @Value("${cloudinary.cloud-name}")
    private String cloudName;


    private long maxFileSizeBytes;

    private final com.premisave.auth.service.security.SecurityAuditService audit;

    public ProfileService(UserRepository userRepository, Cloudinary cloudinary, PasswordEncoder passwordEncoder,
                          com.premisave.auth.service.security.SecurityAuditService audit) {
        this.userRepository = userRepository;
        this.cloudinary = cloudinary;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
        this.maxFileSizeBytes = parseMaxFileSize();
    }

    private long parseMaxFileSize() {
        if (maxFileSizeStr == null || maxFileSizeStr.isEmpty()) {
            return 10 * 1024 * 1024;
        }

        String value = maxFileSizeStr.toUpperCase().trim();
        try {
            if (value.endsWith("MB")) {
                double mb = Double.parseDouble(value.replace("MB", "").trim());
                return (long) (mb * 1024 * 1024);
            } else if (value.endsWith("KB")) {
                double kb = Double.parseDouble(value.replace("KB", "").trim());
                return (long) (kb * 1024);
            } else if (value.endsWith("B")) {
                return Long.parseLong(value.replace("B", "").trim());
            } else {
                return Long.parseLong(value);
            }
        } catch (Exception e) {
            System.err.println("Failed to parse max-file-size: " + maxFileSizeStr + ". Using 10MB default.");
            return 10 * 1024 * 1024;
        }
    }

    public void updateProfile(ProfileUpdateRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String email = authentication.getName();

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("User not found"));

        if (request.getUsername() != null && !request.getUsername().trim().isEmpty()) {
            String newUsername = request.getUsername().trim();
            String currentUsername = user.getDisplayUsername();

            if (currentUsername == null || !newUsername.equalsIgnoreCase(currentUsername)) {
                if (userRepository.existsByUsername(newUsername)) {
                    throw new RuntimeException("Username already taken by another user");
                }
                user.setUsername(newUsername);
                user.setUsernameGenerated(false);
            }
        }

        boolean nameChanged = changed(user.getFirstName(), request.getFirstName()) || changed(user.getLastName(), request.getLastName());
        if (request.getFirstName() != null) user.setFirstName(request.getFirstName().trim());
        if (request.getMiddleName() != null) user.setMiddleName(request.getMiddleName().trim());
        if (request.getLastName() != null) user.setLastName(request.getLastName().trim());
        if (nameChanged && user.isIdVerified()) {
            // The document was matched against the old name, so it no longer proves who this is. It has to be checked again.
            user.setIdVerified(false);
            user.setIdVerifiedAt(null);
            user.setIdNumber(null);
            user.setIdNumberKey(null);
            user.setIdType(null);
            user.setIdExpiresAt(null);
            audit.event(com.premisave.auth.enums.SecurityEventType.ID_VERIFICATION_RESET).user(user.getId()).actor(user.getId())
                    .client(com.premisave.auth.service.security.RequestAttributes.currentClient())
                    .reason("Name changed after the identity document was verified").write();
        }
        if (request.getPhoneNumber() != null) user.setPhoneNumber(request.getPhoneNumber().trim());
        if (request.getAddress1() != null) user.setAddress1(request.getAddress1().trim());
        if (request.getAddress2() != null) user.setAddress2(request.getAddress2().trim());
        if (request.getCountry() != null) user.setCountry(request.getCountry().trim());

        if (request.getLanguage() != null) {
            try {
                user.setLanguage(com.premisave.auth.enums.Language.valueOf(
                        request.getLanguage().toUpperCase().trim()));
            } catch (IllegalArgumentException e) {
                throw new RuntimeException("Invalid language value");
            }
        }

        userRepository.save(user);
        audit.event(com.premisave.auth.enums.SecurityEventType.PROFILE_UPDATED).user(user.getId()).actor(user.getId())
                .client(com.premisave.auth.service.security.RequestAttributes.currentClient())
                .reason("Profile details were changed").write();
    }

    private static boolean changed(String current, String requested) {
        if (requested == null) {
            return false;
        }
        String a = current == null ? "" : current.trim();
        return !a.equalsIgnoreCase(requested.trim());
    }

    /** What a person still has to do before the profile counts as complete. */
    public static List<String> missingItems(User user) {
        List<String> missing = new java.util.ArrayList<>();
        if (user.getFirstName() == null || user.getFirstName().isBlank()) missing.add("First name");
        if (user.getLastName() == null || user.getLastName().isBlank()) missing.add("Last name");
        if (user.getPhoneNumber() == null || user.getPhoneNumber().isBlank()) missing.add("Phone number");
        if (!user.isIdVerified()) missing.add("Identity document (national ID or driving licence)");
        return missing;
    }

    private static String maskNumber(String number) {
        if (number == null || number.isBlank()) return null;
        String n = number.trim();
        return n.length() <= 4 ? "****" : "*".repeat(Math.min(6, n.length() - 4)) + n.substring(n.length() - 4);
    }

    /**
     * Validates the file eagerly (fast, in-thread), then fires the actual
     * Cloudinary upload on a background thread via @Async.
     * The caller gets an immediate acknowledgement response.
     */
    public ProfileUploadResponse uploadProfilePic(MultipartFile file) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String email = authentication.getName();

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("User not found"));

        // Fast validation — no network I/O
        if (file.isEmpty()) {
            return new ProfileUploadResponse("Please select a file to upload", null, false);
        }
        if (file.getSize() > maxFileSizeBytes) {
            return new ProfileUploadResponse("File size must be less than " + maxFileSizeStr, null, false);
        }
        if (file.getContentType() == null || !ALLOWED_CONTENT_TYPES.contains(file.getContentType())) {
            return new ProfileUploadResponse("Only image files (JPEG, PNG, GIF, WEBP) are allowed", null, false);
        }

        // Read bytes now — MultipartFile temp storage is gone after the request thread ends
        byte[] fileBytes;
        try {
            fileBytes = file.getBytes();
        } catch (Exception e) {
            return new ProfileUploadResponse("Failed to read file: " + e.getMessage(), null, false);
        }

        // Pre-compute the public ID and final CDN URL deterministically.
        // Cloudinary's URL structure is fixed: https://res.cloudinary.com/{cloud}/image/upload/{folder}/{publicId}
        // We know this before the upload happens, so we can persist and return it immediately.
        String publicId = "user_" + user.getId() + "_" + System.currentTimeMillis();
        String folder = "premisave/profile-photos";
        String precomputedUrl = String.format(
                "https://res.cloudinary.com/%s/image/upload/w_400,h_400,c_fill,q_auto,f_auto/%s/%s",
                cloudName, folder, publicId);

        // Persist the URL immediately so the client can use it right away
        String oldUrl = user.getProfilePictureUrl();
        user.setProfilePictureUrl(precomputedUrl);
        userRepository.save(user);

        // Upload to Cloudinary in the background — client already has the URL
        uploadToCloudinaryAsync(oldUrl, fileBytes, publicId, folder, user.getId());

        return new ProfileUploadResponse("Profile picture uploaded successfully", precomputedUrl, true);
    }

    /**
     * Runs on a background thread via @EnableAsync.
     * The URL is already saved — this just ensures the image actually lands on Cloudinary.
     * If it fails, the stored URL will 404 until a retry; log accordingly.
     */
    @Async
    public void uploadToCloudinaryAsync(String oldUrl, byte[] fileBytes,
                                         String publicId, String folder, String userId) {
        try {
            if (oldUrl != null && !oldUrl.isEmpty()) {
                deleteOldProfilePicture(oldUrl);
            }

            cloudinary.uploader().upload(fileBytes, ObjectUtils.asMap(
                    "public_id", publicId,
                    "folder", folder,
                    "transformation", "w_400,h_400,c_fill,q_auto,f_auto"));

        } catch (Exception e) {
            System.err.println("Async Cloudinary upload failed for user " + userId + ": " + e.getMessage());
        }
    }

    private void deleteOldProfilePicture(String oldUrl) {
        if (oldUrl == null || oldUrl.isEmpty()) return;

        try {
            String publicId = extractPublicIdFromUrl(oldUrl);
            if (publicId != null) {
                cloudinary.uploader().destroy(publicId, ObjectUtils.emptyMap());
            }
        } catch (Exception e) {
            System.err.println("Failed to delete old profile picture: " + e.getMessage());
        }
    }

    private String extractPublicIdFromUrl(String url) {
        try {
            String[] parts = url.split("/");
            boolean foundUpload = false;
            StringBuilder publicId = new StringBuilder();

            for (String part : parts) {
                if (foundUpload) {
                    if (publicId.length() > 0) publicId.append("/");
                    publicId.append(part);
                }
                if ("upload".equals(part)) {
                    foundUpload = true;
                }
            }

            String id = publicId.toString();
            // Skip version segment (e.g. "v1234567890")
            if (id.startsWith("v") && id.contains("/")) {
                id = id.substring(id.indexOf("/") + 1);
            }
            if (id.contains(".")) {
                id = id.substring(0, id.lastIndexOf("."));
            }
            return id.isEmpty() ? null : id;
        } catch (Exception e) {
            return null;
        }
    }

    public UserDto getCurrentUserProfile() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String email = authentication.getName();

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("User not found"));

        UserDto dto = convertToDto(user);
        // Only the person themselves sees the whole number.
        dto.setIdNumber(user.getIdNumber());
        return dto;
    }

    public UserDto getUserPublicProfile(String userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("User not found"));

        UserDto dto = convertToDto(user);
        dto.setPassword(null);
        hideIdentityDetails(dto);

        return dto;
    }

    /** Other people see whether a profile is verified, never which document or which number. */
    private static void hideIdentityDetails(UserDto dto) {
        dto.setIdType(null);
        dto.setIdNumber(null);
        dto.setIdVerifiedAt(null);
        dto.setIdExpiresAt(null);
        dto.setMissingProfileItems(null);
        dto.setProfileComplete(null);
    }

    /** Matches name (first, last or "first last"), username, email and phone. The text is searched literally. */
    public List<UserDto> searchUsers(String query) {
        List<User> users = userRepository.searchUsers(java.util.regex.Pattern.quote(query.trim()));
        return users.stream()
                .filter(user -> user.isActive() && !user.isArchived())
                .map(this::convertToListDto)
                .collect(Collectors.toList());
    }

    public List<UserDto> getAllUsers() {
        List<User> users = userRepository.findByActiveTrueAndArchivedFalse();
        return users.stream()
                .map(this::convertToListDto)
                .collect(Collectors.toList());
    }

    /**
     * Used by the people lists (search and browse). Carries what other services need to show a person: id, username,
     * email, names, display name and picture. Phone number, addresses and the password are never included.
     */
    private UserDto convertToListDto(User user) {
        UserDto dto = convertToDto(user);
        dto.setPhoneNumber(null);
        dto.setAddress1(null);
        dto.setAddress2(null);
        dto.setPassword(null);
        hideIdentityDetails(dto);
        return dto;
    }

    public UserDto convertToPublicDto(User user) {
        UserDto dto = convertToDto(user);
        dto.setEmail(null);
        dto.setPhoneNumber(null);
        dto.setAddress1(null);
        dto.setAddress2(null);
        dto.setPassword(null);
        hideIdentityDetails(dto);
        return dto;
    }

    public List<UserDirectoryDto> getPublicUserDirectory() {
        return userRepository.findByActiveTrueAndArchivedFalse().stream()
                .map(user -> new UserDirectoryDto(
                        user.getId(),
                        (user.getFirstName() + " " + (user.getMiddleName() != null ? user.getMiddleName() + " " : "") + user.getLastName()).trim(),
                        user.getEmail(),
                        user.getPhoneNumber(),
                        user.getProfilePictureUrl()))
                .collect(Collectors.toList());
    }

    public void updatePassword(String currentPassword, String newPassword, String confirmPassword) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String email = authentication.getName();

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("User not found"));

        if (!passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new RuntimeException("Current password is incorrect");
        }

        if (!newPassword.equals(confirmPassword)) {
            throw new RuntimeException("New password and confirmation do not match");
        }

        if (newPassword.length() < 8) {
            throw new RuntimeException("Password must be at least 8 characters long");
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);
    }

    private UserDto convertToDto(User user) {
        UserDto dto = new UserDto();
        dto.setId(user.getId());
        dto.setUsername(user.getDisplayUsername());
        dto.setUsernameGenerated(user.isUsernameGenerated());
        dto.setFirstName(user.getFirstName());
        dto.setMiddleName(user.getMiddleName());
        dto.setLastName(user.getLastName());
        dto.setEmail(user.getEmail());
        dto.setPhoneNumber(user.getPhoneNumber());
        dto.setAddress1(user.getAddress1());
        dto.setAddress2(user.getAddress2());
        dto.setCountry(user.getCountry());
        dto.setLanguage(user.getLanguage());
        dto.setProfilePictureUrl(user.getProfilePictureUrl());
        dto.setCoverPhotoUrl(user.getCoverPhotoUrl());
        dto.setRole(user.getRole());
        dto.setActive(user.isActive());
        dto.setVerified(user.isVerified());
        dto.setArchived(user.isArchived());
        dto.setPassword(null);
        dto.setIdType(user.getIdType());
        dto.setIdNumber(maskNumber(user.getIdNumber()));
        dto.setIdVerified(user.isIdVerified());
        dto.setIdVerifiedAt(user.getIdVerifiedAt());
        dto.setIdExpiresAt(user.getIdExpiresAt());
        List<String> missing = missingItems(user);
        dto.setMissingProfileItems(missing);
        dto.setProfileComplete(missing.isEmpty());

        return dto;
    }
}