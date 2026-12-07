package com.pmd.user;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MultipartFile;

import com.pmd.common.ApiException;
import com.pmd.user.AccountViews.ChangePasswordRequest;
import com.pmd.user.AccountViews.ProfileView;
import com.pmd.user.AccountViews.UpdateProfileRequest;
import com.pmd.user.AccountViews.UserSearchResult;
import com.pmd.user.UserRepository.Avatar;

/** The Profile page (TC-06): name, username, bio, company, password and profile picture. */
@Service
public class ProfileService {

    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final DataSize maxAvatarSize;

    public ProfileService(UserRepository users, PasswordEncoder passwords,
            @Value("${app.users.max-avatar-size:5MB}") DataSize maxAvatarSize) {
        this.users = users;
        this.passwords = passwords;
        this.maxAvatarSize = maxAvatarSize;
    }

    /** Fewer letters than this match too many people to be useful, so they return nothing. */
    static final int MIN_SEARCH_LENGTH = 2;
    static final int MAX_SEARCH_RESULTS = 10;

    /** People to add as collaborators: matches on username or name, never on email. */
    @Transactional(readOnly = true)
    public List<UserSearchResult> search(int userId, String query) {
        String text = query == null ? "" : query.strip();
        if (text.startsWith("@")) {
            text = text.substring(1); // "@bob" is how usernames are shown on the pages
        }
        if (text.length() < MIN_SEARCH_LENGTH || text.length() > 100) {
            return List.of();
        }
        return users.search(text, userId, MAX_SEARCH_RESULTS).stream().map(UserSearchResult::of).toList();
    }

    /** Applies the fields that were sent. All are checked before anything is saved. */
    @Transactional
    public ProfileView update(int userId, UpdateProfileRequest request) {
        requireUser(userId);
        String name = request.name() == null ? null : AccountRules.name(request.name());
        String username = request.username() == null ? null : AccountRules.username(request.username());
        String bio = request.bio() == null ? null : AccountRules.bio(request.bio());
        String company = request.company() == null ? null : AccountRules.company(request.company());
        if (username != null && users.usernameTaken(username, userId)) {
            throw AccountService.usernameTaken(username);
        }

        if (name != null) {
            users.updateName(userId, name);
        }
        if (username != null) {
            try {
                users.updateUsername(userId, username);
            } catch (DuplicateKeyException race) {
                throw AccountService.usernameTaken(username);
            }
        }
        if (request.bio() != null) {
            users.updateBio(userId, bio);
        }
        if (request.company() != null) {
            users.updateCompany(userId, company == null ? null : users.findOrCreateCompany(company));
        }
        return profile(userId);
    }

    @Transactional
    public void changePassword(int userId, ChangePasswordRequest request) {
        UserRecord user = requireUser(userId);
        String current = request.currentPassword() == null ? "" : request.currentPassword();
        if (!AccountRules.fitsBcrypt(current) || !passwords.matches(current, user.passwordHash())) {
            throw ApiException.badRequest("WRONG_PASSWORD", "Your current password is incorrect");
        }
        String newPassword = AccountRules.newPassword(request.newPassword());
        users.updatePasswordHash(userId, passwords.encode(newPassword));
    }

    /** NFR-10: JPEG, PNG or WebP (checked by content), at most 5 MB. */
    @Transactional
    public ProfileView setAvatar(int userId, MultipartFile file) {
        requireUser(userId);
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("NO_FILE", "Choose a picture to upload");
        }
        if (file.getSize() > maxAvatarSize.toBytes()) {
            throw ApiException.tooLarge("Profile pictures can be at most " + describe(maxAvatarSize));
        }
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read upload", e);
        }
        String mimeType = ImageTypes.detect(content).orElseThrow(() -> ApiException.unsupportedType(
                "Profile pictures must be JPEG, PNG or WebP images"));
        users.saveAvatar(userId, content, mimeType);
        return profile(userId);
    }

    @Transactional
    public ProfileView removeAvatar(int userId) {
        requireUser(userId);
        users.deleteAvatar(userId);
        return profile(userId);
    }

    /** Any signed-in user may see anyone's picture (collaborator lists will show them). */
    @Transactional(readOnly = true)
    public Avatar avatar(int userId) {
        return users.findAvatar(userId).orElseThrow(() -> ApiException.notFound("No profile picture"));
    }

    private ProfileView profile(int userId) {
        return ProfileView.of(requireUser(userId));
    }

    private UserRecord requireUser(int userId) {
        return users.findById(userId).orElseThrow(() -> ApiException.unauthorized("Please sign in again"));
    }

    private static String describe(DataSize size) {
        return size.toMegabytes() >= 1 ? size.toMegabytes() + " MB" : size.toKilobytes() + " KB";
    }
}
