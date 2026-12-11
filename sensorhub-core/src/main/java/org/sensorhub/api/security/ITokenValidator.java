/***************************** BEGIN LICENSE BLOCK ***************************

The contents of this file are subject to the Mozilla Public License, v. 2.0.
If a copy of the MPL was not distributed with this file, You can obtain one
at http://mozilla.org/MPL/2.0/.

Software distributed under the License is distributed on an "AS IS" basis,
WITHOUT WARRANTY OF ANY KIND, either express or implied. See the License
for the specific language governing rights and limitations under the License.
 
Copyright (C) 2026 GeoRobotix Inc. All Rights Reserved.
 
******************************* END LICENSE BLOCK ***************************/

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
