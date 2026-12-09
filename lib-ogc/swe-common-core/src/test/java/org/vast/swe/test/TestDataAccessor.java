/***************************** BEGIN LICENSE BLOCK ***************************

The contents of this file are subject to the Mozilla Public License, v. 2.0.
If a copy of the MPL was not distributed with this file, You can obtain one
at http://mozilla.org/MPL/2.0/.

Software distributed under the License is distributed on an "AS IS" basis,
WITHOUT WARRANTY OF ANY KIND, either express or implied. See the License
for the specific language governing rights and limitations under the License.
 
Copyright (C) 2018 GeoRobotix Inc. All Rights Reserved.
 
******************************* END LICENSE BLOCK ***************************/

package org.vast.swe.test;

import static org.junit.Assert.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import org.junit.Test;
import org.vast.data.DataBlockMixed;
import org.vast.data.DataBlockProxy;
import org.vast.data.IDataAccessor;
import org.vast.swe.SWEHelper;
import org.vast.swe.fast.JsonDataWriterGson;
import net.opengis.swe.v20.Count;
import net.opengis.swe.v20.DataRecord;


public class TestDataAccessor
{
    interface RecordAccessor1 extends IDataAccessor
    {
        @SweMapping(path="time")
        public Instant getTimeStamp();
        
        @SweMapping(path="time")
        public void setTimeStamp(Instant ts);
        
        @SweMapping(path="temp")
        public double getTemperature();
        
        @SweMapping(path="temp")
        public void setTemperature(double temp);
        
        @SweMapping(path="press")
        public double getPressure();
        
        @SweMapping(path="press")
        public void setPressure(double press);
        
        @SweMapping(path="status")
        public String getStatus();
        
        @SweMapping(path="status")
        public void setStatus(String status);
        
        static DataRecord getSchema()
        {
            var swe = new SWEHelper();
            return swe.createRecord()
                .addField("time", swe.createTime().asSamplingTimeIsoUTC())
                .addField("temp", swe.createQuantity())
                .addField("press", swe.createQuantity())
                .addField("status", swe.createCategory())
                .build();
        }
        
        public static RecordAccessor1 create()
        {
            var proxy = DataBlockProxy.generate(getSchema(), RecordAccessor1.class);
            proxy.wrap(getSchema().createDataBlock());
            return proxy;
        }
    }
    
    
    interface RecordAccessor2 extends IDataAccessor
    {
        @SweMapping(path="type")
        public String getRecordType();
                
        @SweMapping(path="array")
        public Collection<RecordAccessor1> getRecords();
        
        @SweMapping(path="array")
        public RecordAccessor1 addRecord();
        
        static DataRecord getSchema()
        {
            var swe = new SWEHelper();
            Count sizeComp;
            return swe.createRecord()
                .addField("type", swe.createCategory())
                .addField("count", sizeComp = swe.createCount()
                    .id("ARRAY_SIZE")
                    .build())
                .addField("array", swe.createArray()
                    .withSizeComponent(sizeComp)
                    .withElement("rec", RecordAccessor1.getSchema()))
                .build();
        }
        
        public static RecordAccessor2 create()
        {
            var proxy = DataBlockProxy.generate(getSchema(), RecordAccessor2.class);
            proxy.wrap(getSchema().createDataBlock());
            return proxy;
        }
    }
    
    
    interface RecordAccessor3 extends IDataAccessor
    {
        @SweMapping(path="type")
        public String getRecordType();
                
        @SweMapping(path="array")
        public Collection<String> getTokens();
        
        @SweMapping(path="array")
        public void addToken();
        
        static DataRecord getSchema()
        {
            var swe = new SWEHelper();
            Count sizeComp;
            return swe.createRecord()
                .addField("type", swe.createCategory())
                .addField("count", sizeComp = swe.createCount()
                    .id("ARRAY_SIZE")
                    .build())
                .addField("array", swe.createArray()
                    .withSizeComponent(sizeComp)
                    .withElement("token", swe.createText()))
                .build();
        }
        
        public static RecordAccessor3 create()
        {
            var proxy = DataBlockProxy.generate(getSchema(), RecordAccessor3.class);
            proxy.wrap(getSchema().createDataBlock());
            return proxy;
        }
    }
    
    
    interface RecordAccessor4 extends IDataAccessor
    {
        @SweMapping(path="user")
        public String getUser();
        
        @SweMapping(path="user")
        public void setUser(String user);
        
        @SweMapping(path="rec")
        public RecordAccessor1 getRecord();
        
        @SweMapping(path="rec")
        public void setRecord(RecordAccessor1 rec);
        
        static DataRecord getSchema()
        {
            var swe = new SWEHelper();
            return swe.createRecord()
                .addField("user", swe.createText())
                .addField("rec", RecordAccessor1.getSchema())
                .build();
        }
        
        public static RecordAccessor4 create()
        {
            var proxy = DataBlockProxy.generate(getSchema(), RecordAccessor4.class);
            proxy.wrap(getSchema().createDataBlock());
            return proxy;
        }
    }
    
    
    @Test
    public void testReadRecordOfScalars()
    {
        var rec = RecordAccessor1.getSchema();
        var accessor = DataBlockProxy.generate(rec, RecordAccessor1.class);
        
        var now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        var time = now.toEpochMilli() / 1000.;
        var temp = 25.6;
        var press = 1015.23;
        var status = "OFFLINE";
        
        int i = 0;
        var dblk = rec.createDataBlock();
        dblk.setDoubleValue(i++, time);
        dblk.setDoubleValue(i++, temp);
        dblk.setDoubleValue(i++, press);
        dblk.setStringValue(i++, status);
        
        accessor.wrap(dblk);
        assertEquals(now, accessor.getTimeStamp());
        assertEquals(temp, accessor.getTemperature(), 1e-8);
        assertEquals(press, accessor.getPressure(), 1e-8);
        assertEquals(status, accessor.getStatus());
        
        System.out.println(accessor.toString());
    }
    
    
    @Test
    public void testReadArrayOfRecords()
    {
        var rec = RecordAccessor2.getSchema();
        var accessor = DataBlockProxy.generate(rec, RecordAccessor2.class);
        
        var now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        String type = "wx";
        Instant[] times = {now.plusSeconds(10), now.plusSeconds(20), now.plusSeconds(30), now.plusSeconds(40)};
        double[] temps = {23.5, -4.6, 78.9, 17.25};
        double[] press = {1015.2, 1016, 1029.3, 986.5};
        String[] status = {"ON", "OFF", "OFFLINE", "ERROR"};
        
        int i = 0;
        var dblk = rec.createDataBlock();
        dblk.setStringValue(i++, type);
        dblk.setIntValue(i++, times.length);
        ((DataBlockMixed)dblk).getUnderlyingObject()[2].resize(times.length*4);
        for (var r = 0; r < times.length; r++)
        {
            dblk.setDoubleValue(i++, times[r].toEpochMilli() / 1000.0);
            dblk.setDoubleValue(i++, temps[r]);
            dblk.setDoubleValue(i++, press[r]);
            dblk.setStringValue(i++, status[r]);
        }
        
        accessor.wrap(dblk);
        
        assertEquals(type, accessor.getRecordType());
        assertEquals(times.length, accessor.getRecords().size());
        int r = 0;
        for (var elt: accessor.getRecords())
        {
            assertEquals(times[r], elt.getTimeStamp());
            assertEquals(temps[r], elt.getTemperature(), 1e-8);
            assertEquals(press[r], elt.getPressure(), 1e-8);
            assertEquals(status[r], elt.getStatus());
            r++;
            
            System.out.println(elt.toString());
        }        
    }
    
    
    @Test
    public void testReadArrayOfScalars()
    {
        var rec = RecordAccessor3.getSchema();
        var accessor = DataBlockProxy.generate(rec, RecordAccessor3.class);
        
        String type = "wpts";
        String[] codes = {"LCH", "LFT", "AWDAD", "VOODO"};
        
        int i = 0;
        var dblk = rec.createDataBlock();
        dblk.setStringValue(i++, type);
        dblk.setIntValue(i++, codes.length);
        ((DataBlockMixed)dblk).getUnderlyingObject()[2].resize(codes.length);
        for (var r = 0; r < codes.length; r++) {
            dblk.setStringValue(i++, codes[r]);
        }
        
        accessor.wrap(dblk);
        
        assertEquals(type, accessor.getRecordType());
        assertEquals(codes.length, accessor.getTokens().size());
        int r = 0;
        for (var elt: accessor.getTokens())
        {
            assertEquals(codes[r], elt);
            r++;
            
            System.out.println(elt.toString());
        }        
    }
    
    
    @Test
    public void testReadNestedRecord()
    {
        var rec = RecordAccessor4.getSchema();
        var accessor = DataBlockProxy.generate(rec, RecordAccessor4.class);
        
        int i = 0;
        var dblk = rec.createDataBlock();
        
        var user = "tom";
        var now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        var temp = 25.6;
        var press = 1015.23;
        var status = "OFFLINE";
        
        dblk.setStringValue(i++, user);
        dblk.setTimeStamp(i++, now);
        dblk.setDoubleValue(i++, temp);
        dblk.setDoubleValue(i++, press);
        dblk.setStringValue(i++, status);
        
        accessor.wrap(dblk);
        
        assertEquals(user, accessor.getUser());
        var nestedObj = accessor.getRecord();
        assertEquals(now, nestedObj.getTimeStamp());
        assertEquals(temp, nestedObj.getTemperature(), 1e-6);  
        assertEquals(press, nestedObj.getPressure(), 1e-6);
        assertEquals(status, nestedObj.getStatus());      
    }
    
    
    @Test
    public void testWriteNestedRecord() throws Exception
    {
        var accessor = RecordAccessor4.create();
        var nestedAccessor = RecordAccessor1.create();
        
        var user = "tom";
        var now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        var temp = 25.6;
        var press = 1015.23;
        var status = "OFFLINE";
        
        accessor.setUser(user);
        nestedAccessor.setTimeStamp(now);
        nestedAccessor.setStatus(status);
        nestedAccessor.setPressure(press);
        nestedAccessor.setTemperature(temp);
        accessor.setRecord(nestedAccessor);
        
        assertEquals(user, accessor.getUser());
        var nestedObj = accessor.getRecord();
        assertEquals(now, nestedObj.getTimeStamp());
        assertEquals(temp, nestedObj.getTemperature(), 1e-6);  
        assertEquals(press, nestedObj.getPressure(), 1e-6);
        assertEquals(status, nestedObj.getStatus());
        
        var writer = new JsonDataWriterGson();
        writer.setDataComponents(RecordAccessor4.getSchema());
        writer.setOutput(System.out);
        writer.write(accessor.getDataBlock());
        writer.close();
    }

}
