package com.premisave.auth.service;

import com.premisave.auth.entity.User;
import com.premisave.auth.exception.ApiException;
import com.premisave.auth.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The checks on a cover photo that run before anything is sent to Cloudinary. */
class CoverPhotoServiceTest {

    private CoverPhotoService service;

    @BeforeEach
    void setUp() {
        UserRepository users = mock(UserRepository.class);
        User user = new User();
        user.setId("u1");
        when(users.findByEmail("a@b.c")).thenReturn(Optional.of(user));
        when(users.findByEmail("nobody@b.c")).thenReturn(Optional.empty());
        // Cloudinary and the picture storage are only reached after the checks, so these tests leave them out.
        service = new CoverPhotoService(users, null, null, "demo");
    }

    @Test
    void theDeliveryAddressIsAWideCropInTheCoverFolder() {
        String url = service.deliveryUrl("premisave/profile-covers/user_u1_5");
        assertEquals("https://res.cloudinary.com/demo/image/upload/w_1500,h_500,c_fill,g_auto,q_auto,f_auto/premisave/profile-covers/user_u1_5", url);
    }

    @Test
    void aCoverAddressCanBeTurnedBackIntoItsPublicId() {
        ProfilePictureStorage storage = new ProfilePictureStorage(null, null, "demo");
        assertEquals("premisave/profile-covers/user_u1_5", storage.extractPublicId(service.deliveryUrl("premisave/profile-covers/user_u1_5")));
    }

    @Test
    void anEmptyFileIsRefused() {
        MockMultipartFile empty = new MockMultipartFile("file", "cover.png", "image/png", new byte[0]);
        ApiException e = assertThrows(ApiException.class, () -> service.upload("a@b.c", empty));
        assertTrue(e.getMessage().toLowerCase().contains("choose a picture"));
    }

    @Test
    void aFileThatIsNotAPictureIsRefused() {
        MockMultipartFile text = new MockMultipartFile("file", "notes.txt", "text/plain", "hello".getBytes());
        ApiException e = assertThrows(ApiException.class, () -> service.upload("a@b.c", text));
        assertTrue(e.getMessage().contains("JPEG"));
    }

    @Test
    void aPictureOverEightMegabytesIsRefused() {
        MockMultipartFile big = new MockMultipartFile("file", "cover.jpg", "image/jpeg", new byte[(int) CoverPhotoService.MAX_BYTES + 1]);
        ApiException e = assertThrows(ApiException.class, () -> service.upload("a@b.c", big));
        assertTrue(e.getMessage().contains("8 MB"));
    }

    @Test
    void theUploadTimeoutIsInMilliseconds() {
        // The Cloudinary SDK reads the option as milliseconds. A small number such as 60 gives uploads 60 ms and they all fail.
        assertTrue(CoverPhotoService.UPLOAD_TIMEOUT_MS >= 10_000);
    }

    @Test
    void anUnknownAccountIsNotFound() {
        MockMultipartFile ok = new MockMultipartFile("file", "cover.png", "image/png", new byte[] {1, 2, 3});
        assertThrows(ApiException.class, () -> service.upload("nobody@b.c", ok));
        assertThrows(ApiException.class, () -> service.remove("nobody@b.c"));
    }
}
