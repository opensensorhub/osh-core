/***************************** BEGIN COPYRIGHT BLOCK **************************

Copyright (C) 2025 Delta Air Lines, Inc. All Rights Reserved.

Notice: All information contained herein is, and remains the property of
Delta Air Lines, Inc. The intellectual and technical concepts contained herein
are proprietary to Delta Air Lines, Inc. and may be covered by U.S. and Foreign
Patents, patents in process, and are protected by trade secret or copyright law.
Dissemination, reproduction or modification of this material is strictly
forbidden unless prior written permission is obtained from Delta Air Lines, Inc.

******************************* END COPYRIGHT BLOCK ***************************/

package org.sensorhub.api.security;


/**
 * <p>
 * Interface for authenticators or other services that provide token validation
 * facility such as the OAuth authenticator
 * </p>
 *
 * @author Alex Robin
 * @since Dec 1, 2026
 */
public interface ITokenValidator
{

    /**
     * Checks a bearer token and create a new user identity from it when valid.
     * User ID and roles are extracted from the token.
     * @param token the access token, in encoded form
     * @return the new user identity or null if the token is invalid or refused
     */
    public default IUserInfo validateToken(String token)
    {
        return validateToken(token, null);
    };
    
    
    
    /**
     * Checks a bearer token and create a new user identity from it when valid.
     * User ID and roles are extracted from the token.
     * @param token the access token, in encoded form
     * @param onExpiry the task to run when the token expires, if the token is accepted
     * @return the new user identity or null if the token is invalid or refused
     */
    public IUserInfo validateToken(String token, Runnable onExpiry);
    
}
