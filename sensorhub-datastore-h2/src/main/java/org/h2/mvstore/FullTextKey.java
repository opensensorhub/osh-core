/***************************** BEGIN LICENSE BLOCK ***************************

The contents of this file are subject to the Mozilla Public License, v. 2.0.
If a copy of the MPL was not distributed with this file, You can obtain one
at http://mozilla.org/MPL/2.0/.

Software distributed under the License is distributed on an "AS IS" basis,
WITHOUT WARRANTY OF ANY KIND, either express or implied. See the License
for the specific language governing rights and limitations under the License.
 
Copyright (C) 2020 Sensia Software LLC. All Rights Reserved.
 
******************************* END LICENSE BLOCK ***************************/

package org.h2.mvstore;


/**
 * <p>
 * TODO FullTextSearchKey type description
 * </p>
 *
 * @author Alex Robin
 * @since Jun 4, 2025
 */
public class FullTextKey<K>
{
    String word;
    K refKey; // primary key of indexed entry
    
    
    public FullTextKey(String word, K refKey)
    {
        this.word = word;
        this.refKey = refKey;
    }
    
    
    public String getWord()
    {
        return word;
    }
    
    
    public K getRefKey()
    {
        return refKey;
    }
}
