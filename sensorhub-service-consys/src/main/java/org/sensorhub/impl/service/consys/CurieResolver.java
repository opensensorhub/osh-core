/***************************** BEGIN LICENSE BLOCK ***************************

The contents of this file are subject to the Mozilla Public License, v. 2.0.
If a copy of the MPL was not distributed with this file, You can obtain one
at http://mozilla.org/MPL/2.0/.

Software distributed under the License is distributed on an "AS IS" basis,
WITHOUT WARRANTY OF ANY KIND, either express or implied. See the License
for the specific language governing rights and limitations under the License.
 
Copyright (C) 2020 Sensia Software LLC. All Rights Reserved.
 
******************************* END LICENSE BLOCK ***************************/

package org.sensorhub.impl.service.consys;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * <p>
 * TODO CurieResolver type description
 * </p>
 *
 * @author Alex Robin
 * @since Jun 18, 2025
 */
public class CurieResolver
{
    static Pattern CURIE_PATTERN = Pattern.compile("^\\[(([a-zA-Z_][\\w._-]*)(:([\\w._:*-]+))?)\\]$");
    Map<String, String> prefixMap = new HashMap<>();
    
    
    
    public void addPrefix(String prefix, String fullUriPrefix)
    {
        prefixMap.put(prefix, fullUriPrefix);
    }
    
    
    /**
     * Resolve a compact URI (CURIE) into a full URI
     * @param curie
     * @return The expanded URI or null if none could be generated
     */
    public String expand(final String id)
    {
        var m = CURIE_PATTERN.matcher(id);
        if (!m.matches())
            return null;
        
        // first try to map the entire id
        var curie = m.group(1);
        var uri = prefixMap.get(curie);
        if (uri == null)
        {
            // if nothing found try to map the prefix only
            var prefix = m.group(2);
            uri = prefixMap.get(prefix);
            if (uri == null)
                return null;
        
            var ref = m.group(3);
            if (ref != null)
            {
                var separator = uri.contains("/") ? "/" : ":";
                if (!uri.endsWith(separator))
                    uri += separator;
                return uri + ref.substring(1);
            }
        }
        
        return uri;
    }
    
    
    /**
     * Resolve a compact URI (CURIE) into a full URI if possible
     * @param curie
     * @return The expanded URI or the original string if CURIE prefix could not be looked up
     */
    public String maybeExpand(final String id)
    {
        var uri = expand(id);
        return uri != null ? uri : id;
    }
}
