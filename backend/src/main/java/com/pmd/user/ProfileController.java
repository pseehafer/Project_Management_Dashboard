package com.pmd.user;

import java.util.List;
import java.util.concurrent.TimeUnit;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.pmd.auth.CurrentUserProvider;
import com.pmd.user.AccountViews.ChangePasswordRequest;
import com.pmd.user.AccountViews.ProfileView;
import com.pmd.user.AccountViews.UpdateProfileRequest;
import com.pmd.user.AccountViews.UserSearchResult;
import com.pmd.user.UserRepository.Avatar;

/** The signed-in user's profile (TC-06), and everyone's profile pictures. */
@RestController
@RequestMapping("/api/users")
public class ProfileController {

    private final ProfileService profiles;
    private final AccountService accounts;
    private final CurrentUserProvider currentUser;

    public ProfileController(ProfileService profiles, AccountService accounts, CurrentUserProvider currentUser) {
        this.profiles = profiles;
        this.accounts = accounts;
        this.currentUser = currentUser;
    }

    @GetMapping("/me")
    public ProfileView me() {
        return accounts.profile(currentUser.currentUserId());
    }

    /** Find people to add to a project: ?q= part of a username or name (2+ letters). No emails. */
    @GetMapping("/search")
    public List<UserSearchResult> search(@RequestParam(name = "q", required = false) String query) {
        return profiles.search(currentUser.currentUserId(), query);
    }

    /** Name, username, bio and/or company; fields left out keep their value. */
    @PatchMapping("/me")
    public ProfileView update(@RequestBody UpdateProfileRequest request) {
        return profiles.update(currentUser.currentUserId(), request);
    }

    @PutMapping("/me/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@RequestBody ChangePasswordRequest request) {
        profiles.changePassword(currentUser.currentUserId(), request);
    }

    /** Multipart upload with one part named "file". */
    @PostMapping(path = "/me/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ProfileView uploadAvatar(@RequestParam(name = "file", required = false) MultipartFile file) {
        return profiles.setAvatar(currentUser.currentUserId(), file);
    }

    @DeleteMapping("/me/avatar")
    public ProfileView removeAvatar() {
        return profiles.removeAvatar(currentUser.currentUserId());
    }

    /**
     * The picture itself. Its URL (from {@link ProfileView#avatarUrl()}) changes whenever the
     * picture does, so browsers may keep it for a day. nosniff stops a browser from treating the
     * bytes as anything but the image type we checked at upload.
     */
    @GetMapping("/{userId}/avatar")
    public ResponseEntity<byte[]> avatar(@PathVariable int userId) {
        currentUser.currentUserId(); // must be signed in
        Avatar avatar = profiles.avatar(userId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(avatar.mimeType()))
                .cacheControl(CacheControl.maxAge(1, TimeUnit.DAYS).cachePrivate())
                .header("X-Content-Type-Options", "nosniff")
                .body(avatar.content());
    }
}
