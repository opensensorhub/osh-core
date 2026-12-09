/***************************** BEGIN LICENSE BLOCK ***************************

The contents of this file are subject to the Mozilla Public License, v. 2.0.
If a copy of the MPL was not distributed with this file, You can obtain one
at http://mozilla.org/MPL/2.0/.

Software distributed under the License is distributed on an "AS IS" basis,
WITHOUT WARRANTY OF ANY KIND, either express or implied. See the License
for the specific language governing rights and limitations under the License.
 
Copyright (C) 2020 Sensia Software LLC. All Rights Reserved.
 
******************************* END LICENSE BLOCK ***************************/

package org.sensorhub.impl.service.consys.task;

import org.sensorhub.api.common.BigId;
import org.sensorhub.api.common.IdEncoder;
import org.sensorhub.api.datastore.command.ICommandStreamStore;
import org.sensorhub.impl.service.consys.CurieResolver;
import org.vast.util.Asserts;


/**
 * <p>
 * Wraps a raw ID encoder to add support for URI and CURIE lookup
 * </p>
 *
 * @author Alex Robin
 * @since Jun 18, 2025
 */
public class CommandStreamIdEncoder implements IdEncoder
{
    final IdEncoder delegate;
    final CurieResolver curieResolver;
    final ICommandStreamStore csStore;
    
    
    public CommandStreamIdEncoder(IdEncoder delegate, CurieResolver curieResolver, ICommandStreamStore csStore)
    {
        this.delegate = Asserts.checkNotNull(delegate, IdEncoder.class);
        this.curieResolver = Asserts.checkNotNull(curieResolver, CurieResolver.class);
        this.csStore = Asserts.checkNotNull(csStore, "csStore");
    }
    
    
    @Override
    public String encodeID(BigId internalID)
    {
        return delegate.encodeID(internalID);
    }


    @Override
    public BigId decodeID(String encodedID)
    {
        // if it's a UID or CURIE, lookup the corresponding internal ID
        // controlstream CURIEs must be of the form [prefix:sysName:controlInputName]
        if (encodedID.contains(":") || encodedID.contains("[")) {
            
            String uri = curieResolver.maybeExpand(encodedID);
            var lastSep = uri.lastIndexOf(':');
            if (lastSep < 0)
                throw new IllegalArgumentException("Unknown ID: " + encodedID);
            var sysUri = uri.substring(0, lastSep);
            var controlInputName = uri.substring(lastSep+1);
            var k = csStore.getLatestVersionKey(sysUri, controlInputName);
            if (k == null)
                throw new IllegalArgumentException("Unknown ID: " + encodedID);
            return k.getInternalID(); 
        }
        
        return delegate.decodeID(encodedID);
    }

}
