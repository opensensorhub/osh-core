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
     * Verify the token signature and create a new user identity from it when valid.
     * User ID and roles are extracted from the token.
     * @param token input token, usually in encoded form
     * @return the new user identity or null if the token was invalid or expired
     */
    public IUserInfo validateToken(String token);
    
}
