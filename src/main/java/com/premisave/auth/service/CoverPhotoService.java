package com.premisave.auth.service;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import com.premisave.auth.dto.CoverUploadResponse;
import com.premisave.auth.entity.User;
import com.premisave.auth.exception.ApiException;
import com.premisave.auth.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.Set;

/**
 * The wide cover photo at the top of a profile. It is stored on Cloudinary beside the profile pictures, cropped to a
 * 3 to 1 banner with the subject kept in frame, and a replaced or removed cover is deleted from Cloudinary.
 */
@Slf4j
@Service
public class CoverPhotoService {

    static final String FOLDER = "premisave/profile-covers";
    static final String DELIVERY_TRANSFORMATION = "w_1500,h_500,c_fill,g_auto,q_auto,f_auto";
    static final long MAX_BYTES = 8L * 1024 * 1024;

    /**
     * How long Cloudinary may take, in milliseconds. The SDK reads the "timeout" option as milliseconds, so a plain 60 was
     * 60 milliseconds and every upload died with "Read timed out" during the first secure connection.
     */
    static final int UPLOAD_TIMEOUT_MS = 60_000;
    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of("image/jpeg", "image/png", "image/gif", "image/webp");

    private final UserRepository userRepository;
    private final Cloudinary cloudinary;
    private final ProfilePictureStorage pictureStorage;
    private final String cloudName;

    public CoverPhotoService(UserRepository userRepository,
                             Cloudinary cloudinary,
                             ProfilePictureStorage pictureStorage,
                             @Value("${cloudinary.cloud-name}") String cloudName) {
        this.userRepository = userRepository;
        this.cloudinary = cloudinary;
        this.pictureStorage = pictureStorage;
        this.cloudName = cloudName;
    }

    /** Delivery address for a public ID. */
    String deliveryUrl(String publicId) {
        return "https://res.cloudinary.com/" + cloudName + "/image/upload/" + DELIVERY_TRANSFORMATION + "/" + publicId;
    }

    public CoverUploadResponse upload(String email, MultipartFile file) {
        User user = userRepository.findByEmail(email).orElseThrow(() -> ApiException.notFound("User not found"));

        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("Choose a picture to use as your cover.");
        }
        if (file.getSize() > MAX_BYTES) {
            throw ApiException.badRequest("The cover picture must be smaller than 8 MB.");
        }
        String type = file.getContentType();
        if (type == null || !ALLOWED_CONTENT_TYPES.contains(type)) {
            throw ApiException.badRequest("Only JPEG, PNG, GIF and WEBP pictures can be used as a cover.");
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (Exception e) {
            throw ApiException.badRequest("The picture could not be read. Try another one.");
        }

        String publicId = FOLDER + "/user_" + user.getId() + "_" + System.currentTimeMillis();
        try {
            cloudinary.uploader().upload(bytes, ObjectUtils.asMap(
                    "public_id", publicId,
                    "resource_type", "image",
                    "overwrite", true,
                    "timeout", UPLOAD_TIMEOUT_MS));
        } catch (Exception e) {
            log.error("Cover photo upload failed for user {}: {}", user.getId(), e.getMessage());
            throw ApiException.unavailable("The cover picture could not be saved right now. Try again in a moment.");
        }

        String previous = user.getCoverPhotoUrl();
        String url = deliveryUrl(publicId);
        user.setCoverPhotoUrl(url);
        userRepository.save(user);
        pictureStorage.deleteByUrl(previous);
        return new CoverUploadResponse("Cover photo updated", url, true);
    }

    public CoverUploadResponse remove(String email) {
        User user = userRepository.findByEmail(email).orElseThrow(() -> ApiException.notFound("User not found"));
        String previous = user.getCoverPhotoUrl();
        if (previous == null || previous.isBlank()) {
            return new CoverUploadResponse("There is no cover photo to remove", null, true);
        }
        user.setCoverPhotoUrl(null);
        userRepository.save(user);
        pictureStorage.deleteByUrl(previous);
        return new CoverUploadResponse("Cover photo removed", null, true);
    }
}
