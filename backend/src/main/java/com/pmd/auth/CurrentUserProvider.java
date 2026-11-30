package com.pmd.auth;

/**
 * Tells the backend which user is making the current request.
 *
 * <p>The one implementation, {@link SessionCurrentUserProvider}, reads the user stored in the
 * session at sign-in. Controllers only depend on this interface, so the way people sign in
 * can change without touching them.
 */
public interface CurrentUserProvider {

    /**
     * @return the id of the user making this request
     * @throws com.pmd.common.ApiException 401 when nobody is logged in
     */
    int currentUserId();
}
