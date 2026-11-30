package com.pmd.auth;

/**
 * Tells the backend which user is making the current request.
 *
 * <p>Today only {@link DevHeaderCurrentUserProvider} exists (a stand-in for login). When real
 * login is added (e.g. Spring Security sessions), write an implementation that returns the
 * logged-in user's id and delete the dev one; no filesystem code has to change.
 */
public interface CurrentUserProvider {

    /**
     * @return the id of the user making this request
     * @throws com.pmd.common.ApiException 401 when nobody is logged in
     */
    int currentUserId();
}
