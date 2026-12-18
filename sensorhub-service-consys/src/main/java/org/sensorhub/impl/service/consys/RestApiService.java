/***************************** BEGIN LICENSE BLOCK ***************************

The contents of this file are subject to the Mozilla Public License, v. 2.0.
If a copy of the MPL was not distributed with this file, You can obtain one
at http://mozilla.org/MPL/2.0/.

Software distributed under the License is distributed on an "AS IS" basis,
WITHOUT WARRANTY OF ANY KIND, either express or implied. See the License
for the specific language governing rights and limitations under the License.
 
Copyright (C) 2022 Sensia Software LLC. All Rights Reserved.
 
******************************* END LICENSE BLOCK ***************************/

package org.sensorhub.impl.service.consys;

import java.util.concurrent.ScheduledExecutorService;


public interface RestApiService
{
    public static final int DEFAULT_MAX_CONCURRENT_REQUESTS = 1000;


    public String getPublicEndpointUrl();
    
    
    @Deprecated
    public ScheduledExecutorService getThreadPool();


    /**
     * @return The maximum number of requests processed concurrently.
     * Requests received when this limit is reached are rejected with HTTP 503.
     */
    public default int getMaxConcurrentRequests()
    {
        return DEFAULT_MAX_CONCURRENT_REQUESTS;
    }
}
