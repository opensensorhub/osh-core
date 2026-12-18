/***************************** BEGIN LICENSE BLOCK ***************************

The contents of this file are subject to the Mozilla Public License, v. 2.0.
If a copy of the MPL was not distributed with this file, You can obtain one
at http://mozilla.org/MPL/2.0/.

Software distributed under the License is distributed on an "AS IS" basis,
WITHOUT WARRANTY OF ANY KIND, either express or implied. See the License
for the specific language governing rights and limitations under the License.

Copyright (C) 2026 GeoRobotix Innovative Research, LLC. All Rights Reserved.

******************************* END LICENSE BLOCK ***************************/

package org.sensorhub.impl.system;

import static org.junit.Assert.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.sensorhub.api.command.CommandData;
import org.sensorhub.api.command.CommandException;
import org.sensorhub.api.command.CommandStatus;
import org.sensorhub.api.command.ICommandData;
import org.sensorhub.api.command.ICommandStatus;
import org.sensorhub.api.command.ICommandStatus.CommandStatusCode;
import org.sensorhub.api.command.IStreamingControlInterface;
import org.sensorhub.api.sensor.SensorConfig;
import org.sensorhub.impl.SensorHub;
import org.sensorhub.impl.sensor.AbstractSensorControl;
import org.sensorhub.impl.sensor.FakeSensor;
import org.vast.swe.SWEHelper;
import net.opengis.swe.v20.DataComponent;


/**
 * <p>
 * Check that correlation IDs used to match the first command status are
 * validated when submitting commands.
 * </p>
 */
public class TestCommandCorrelationIds
{
    static final String SENSOR_UID = "urn:osh:test:corrid:sensor001";
    static final String INPUT_NAME = "input1";
    static final long TIMEOUT_MS = 5000;

    SensorHub hub;
    GatedControl control;
    CommandStreamTransactionHandler csHandler;


    /*
     * Control input that only acknowledges commands once the gate is opened
     */
    static class GatedControl extends AbstractSensorControl<FakeSensor> implements IStreamingControlInterface
    {
        final DataComponent cmdStruct;
        volatile CompletableFuture<Void> gate = new CompletableFuture<>();

        GatedControl(FakeSensor sensor)
        {
            super(INPUT_NAME, sensor);
            var swe = new SWEHelper();
            cmdStruct = swe.createRecord()
                .name(INPUT_NAME)
                .addField("value", swe.createCount())
                .build();
        }

        @Override
        public DataComponent getCommandDescription()
        {
            return cmdStruct;
        }

        @Override
        public CompletableFuture<ICommandStatus> submitCommand(ICommandData command)
        {
            return gate.thenApply(v -> CommandStatus.completed(command.getID()));
        }

        @Override
        public void validateCommand(ICommandData command) throws CommandException
        {
        }
    }


    @Before
    public void setup() throws Exception
    {
        hub = new SensorHub();
        hub.start();
        var moduleRegistry = hub.getModuleRegistry();

        var sensorCfg = new SensorConfig();
        sensorCfg.autoStart = false;
        sensorCfg.moduleClass = FakeSensor.class.getCanonicalName();
        sensorCfg.name = "Correlation ID Test Sensor";
        var sensor = (FakeSensor)moduleRegistry.loadModule(sensorCfg);
        sensor.init();
        sensor.setSensorUID(SENSOR_UID);
        control = new GatedControl(sensor);
        sensor.setControlInterfaces(control);
        moduleRegistry.startModule(sensorCfg.id);

        // get command stream handler the same way the CS API does
        var rootHandler = new SystemDatabaseTransactionHandler(
            hub.getEventBus(), hub.getDatabaseRegistry().getFederatedDatabase());

        long deadline = System.currentTimeMillis() + TIMEOUT_MS;
        while ((csHandler = rootHandler.getCommandStreamHandler(SENSOR_UID, INPUT_NAME)) == null &&
               System.currentTimeMillis() < deadline)
            Thread.sleep(50);
        assertNotNull("Command stream not registered", csHandler);
    }


    @After
    public void cleanup()
    {
        if (hub != null)
            hub.stop();
    }


    ICommandData newCommand(int value)
    {
        var params = control.cmdStruct.createDataBlock();
        params.setIntValue(0, value);
        return new CommandData.Builder()
            .withCommandStream(csHandler.getCommandStreamKey().getInternalID())
            .withParams(params)
            .withSender("test")
            .build();
    }


    @Test
    public void testRejectReservedCorrelationIds()
    {
        for (long corrID: new long[] {0, -1})
        {
            try
            {
                csHandler.submitCommand(corrID, newCommand(1), TIMEOUT_MS, TimeUnit.MILLISECONDS);
                fail("Correlation ID " + corrID + " should be rejected");
            }
            catch (IllegalArgumentException e)
            {
                assertTrue(e.getMessage().contains("reserved"));
            }
        }
    }


    @Test
    public void testRejectDuplicateCorrelationId() throws Exception
    {
        long corrID = CommandStreamTransactionHandler.newCorrelationID();

        // first command stays pending until gate is opened
        var f1 = csHandler.submitCommand(corrID, newCommand(1), TIMEOUT_MS, TimeUnit.MILLISECONDS);

        // second command with same correlation ID must be rejected right away
        try
        {
            csHandler.submitCommand(corrID, newCommand(2), TIMEOUT_MS, TimeUnit.MILLISECONDS);
            fail("Duplicate correlation ID should be rejected");
        }
        catch (IllegalArgumentException e)
        {
            assertTrue(e.getMessage().contains("already used"));
        }

        // first command must still complete normally
        control.gate.complete(null);
        var status = f1.get(TIMEOUT_MS, TimeUnit.MILLISECONDS);
        assertEquals(CommandStatusCode.COMPLETED, status.getStatusCode());

        // correlation ID can be reused once the first command got its status
        var f3 = csHandler.submitCommand(corrID, newCommand(3), TIMEOUT_MS, TimeUnit.MILLISECONDS);
        assertEquals(CommandStatusCode.COMPLETED, f3.get(TIMEOUT_MS, TimeUnit.MILLISECONDS).getStatusCode());
    }


    @Test
    public void testNewCorrelationIdNeverReserved()
    {
        for (int i = 0; i < 100000; i++)
        {
            long id = CommandStreamTransactionHandler.newCorrelationID();
            assertTrue(id != 0 && id != -1);
        }
    }
}
