/***************************** BEGIN LICENSE BLOCK ***************************

The contents of this file are subject to the Mozilla Public License, v. 2.0.
If a copy of the MPL was not distributed with this file, You can obtain one
at http://mozilla.org/MPL/2.0/.

Software distributed under the License is distributed on an "AS IS" basis,
WITHOUT WARRANTY OF ANY KIND, either express or implied. See the License
for the specific language governing rights and limitations under the License.
 
Copyright (C) 2018 GeoRobotix Inc. All Rights Reserved.
 
******************************* END LICENSE BLOCK ***************************/

package org.vast.data;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import net.opengis.swe.v20.DataBlock;


/**
 * <p>
 * Base interface for all generated DataBlock accessor classes.
 * </p>
 *
 * @author Alex Robin
 * @since Jan 21, 2025
 */
public interface IDataAccessor
{
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.METHOD)
    public @interface SweMapping {
        public String path() default "";
    }
    
    
    public void wrap(DataBlock db);
    
    
    public DataBlock getDataBlock();
}
