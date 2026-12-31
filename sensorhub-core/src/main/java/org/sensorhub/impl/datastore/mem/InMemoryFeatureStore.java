/***************************** BEGIN LICENSE BLOCK ***************************

The contents of this file are subject to the Mozilla Public License, v. 2.0.
If a copy of the MPL was not distributed with this file, You can obtain one
at http://mozilla.org/MPL/2.0/.

Software distributed under the License is distributed on an "AS IS" basis,
WITHOUT WARRANTY OF ANY KIND, either express or implied. See the License
for the specific language governing rights and limitations under the License.
 
Copyright (C) 2019 Sensia Software LLC. All Rights Reserved.
 
******************************* END LICENSE BLOCK ***************************/

package org.sensorhub.impl.datastore.mem;

import java.util.HashMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.sensorhub.api.datastore.IdProvider;
import org.sensorhub.api.datastore.feature.FeatureFilter;
import org.sensorhub.api.datastore.feature.FeatureKey;
import org.sensorhub.api.datastore.feature.IFeatureStore;
import org.sensorhub.api.datastore.feature.IFeatureStoreBase.FeatureField;
import org.sensorhub.impl.datastore.DataStoreUtils;
import org.vast.ogc.gml.IFeature;


/**
 * <p>
 * In-memory implementation of feature store backed by a {@link java.util.NavigableMap}.
 * This implementation is only used to store the latest feature state and thus
 * doesn't support versioning/history of feature descriptions.
 * </p>
 *
 * @author Alex Robin
 * @date Sep 28, 2019
 */
public class InMemoryFeatureStore extends InMemoryBaseFeatureStore<IFeature, FeatureField, FeatureFilter> implements IFeatureStore, Cloneable
{
    
    public InMemoryFeatureStore(int idScope)
    {
        super(idScope, DataStoreUtils.getFeatureHashIdProvider(831496768));
    }
    
    
    public InMemoryFeatureStore(int idScope, IdProvider<? super IFeature> idProvider)
    {
        super(idScope, idProvider);
    }
    
    
    @Override
    protected Stream<Entry<FeatureKey, IFeature>> getIndexedStream(FeatureFilter filter)
    {
        var resultStream = super.getIndexedStream(filter);
        
        if (filter.getParentFilter() != null)
        {
            var parentIDStream = DataStoreUtils.selectFeatureIDs(this, filter.getParentFilter());
            return postFilterOnParents(resultStream, parentIDStream);
        }
        
        return resultStream;
    }


    /**
     * Creates an independent copy of this store: the copy has its own maps,
     * keys and spatial index, so writing to one store never changes the other.
     * Feature objects themselves are shared since they are not modified in place.
     * Base class fields are final, so this cannot rely on {@link Object#clone()}.
     */
    @Override
    public synchronized InMemoryFeatureStore clone()
    {
        var copy = new InMemoryFeatureStore(idScope, idProvider);

        // copy keys since valid time of a MutableFeatureKey is updated in place
        var newKeys = new HashMap<Long, FeatureKey>();
        for (var entry: map.entrySet())
        {
            var key = new MutableFeatureKey(entry.getKey());
            newKeys.put(key.getInternalID().getIdAsLong(), key);
            copy.map.put(key, entry.getValue());
            copy.addToSpatialIndex(key, entry.getValue());
        }

        // UID index must point to the same key objects as the main map
        for (var entry: uidMap.entrySet())
            copy.uidMap.put(entry.getKey(), newKeys.get(entry.getValue().getInternalID().getIdAsLong()));

        for (var entry: parentChildMap.entrySet())
            copy.parentChildMap.put(entry.getKey(), new TreeSet<>(entry.getValue()));

        return copy;
    }
}
