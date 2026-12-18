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
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Before;
import org.junit.Test;
import org.sensorhub.api.command.CommandStatus;
import org.sensorhub.api.command.CommandStatusEvent;
import org.sensorhub.api.command.ICommandStatus;
import org.sensorhub.api.common.BigId;
import org.sensorhub.api.event.EventUtils;
import org.sensorhub.impl.event.EventBus;


public class TestCommandAckDispatcher
{
    static final String SYS_UID = "urn:osh:test:sys001";
    static final String INPUT_NAME = "input1";
    static final long TIMEOUT_MS = 5000;

    EventBus eventBus;
    String statusTopic;


    @Before
    public void setup()
    {
        eventBus = new EventBus();
        statusTopic = EventUtils.getCommandStatusTopicID(SYS_UID, INPUT_NAME);
    }


    /*
     * Dispatcher that counts the idle checks it schedules
     */
    static class CountingDispatcher extends CommandAckDispatcher
    {
        final AtomicInteger numCloseChecks = new AtomicInteger();

        CountingDispatcher(EventBus eventBus, String statusTopic, long idleTimeoutMs, AtomicInteger closeCount)
        {
            super(eventBus, statusTopic, idleTimeoutMs, closeCount != null ? d -> closeCount.incrementAndGet() : null);
        }

        @Override
        protected void scheduleCloseCheck(long delayMs)
        {
            numCloseChecks.incrementAndGet();
            super.scheduleCloseCheck(delayMs);
        }
    }


    void publishStatus(long correlationID, long cmdID)
    {
        var status = CommandStatus.accepted(BigId.fromLong(1, cmdID));
        eventBus.getPublisher(statusTopic).publish(
            new CommandStatusEvent(System.currentTimeMillis(), SYS_UID, INPUT_NAME, correlationID, status));
    }


    @Test
    public void testDispatchByCorrelationId() throws Exception
    {
        var dispatcher = new CommandAckDispatcher(eventBus, statusTopic, 60000, null);

        int numCommands = 500;
        var futures = new ArrayList<CompletableFuture<ICommandStatus>>();
        for (int i = 1; i <= numCommands; i++)
        {
            var f = new CompletableFuture<ICommandStatus>();
            assertEquals(CommandAckDispatcher.RegisterResult.REGISTERED, dispatcher.register(i, f));
            futures.add(f);
        }
        assertEquals(numCommands, dispatcher.getNumPending());

        // single subscription for all pending commands
        assertEquals(1, eventBus.getNumberOfSubscribers(statusTopic));

        // publish status in reverse order, with an unrelated status in between
        publishStatus(-1, 9999);
        for (int i = numCommands; i >= 1; i--)
            publishStatus(i, 1000 + i);

        // each future must receive the status with its own correlation ID
        for (int i = 1; i <= numCommands; i++)
        {
            var status = futures.get(i-1).get(TIMEOUT_MS, TimeUnit.MILLISECONDS);
            assertEquals(BigId.fromLong(1, 1000 + i), status.getCommandID());
        }

        assertEquals(0, dispatcher.getNumPending());
    }


    @Test
    public void testDuplicateCorrelationId() throws Exception
    {
        var dispatcher = new CommandAckDispatcher(eventBus, statusTopic, 60000, null);

        var f1 = new CompletableFuture<ICommandStatus>();
        var f2 = new CompletableFuture<ICommandStatus>();
        assertEquals(CommandAckDispatcher.RegisterResult.REGISTERED, dispatcher.register(42, f1));
        assertEquals(CommandAckDispatcher.RegisterResult.DUPLICATE_ID, dispatcher.register(42, f2));

        // id can be reused once first future is completed
        publishStatus(42, 1);
        f1.get(TIMEOUT_MS, TimeUnit.MILLISECONDS);
        assertEquals(CommandAckDispatcher.RegisterResult.REGISTERED, dispatcher.register(42, f2));
    }


    @Test
    public void testUnregisterOnTimeout() throws Exception
    {
        var dispatcher = new CommandAckDispatcher(eventBus, statusTopic, 60000, null);

        var f = new CompletableFuture<ICommandStatus>();
        dispatcher.register(1, f);
        f.orTimeout(100, TimeUnit.MILLISECONDS);

        try
        {
            f.get(TIMEOUT_MS, TimeUnit.MILLISECONDS);
            fail("Future should time out");
        }
        catch (java.util.concurrent.ExecutionException e)
        {
            assertTrue(e.getCause() instanceof TimeoutException);
        }

        assertEquals(0, dispatcher.getNumPending());
    }


    @Test
    public void testCloseWhenIdle() throws Exception
    {
        var closeCount = new AtomicInteger();
        var dispatcher = new CommandAckDispatcher(eventBus, statusTopic, 200, d -> closeCount.incrementAndGet());

        var f = new CompletableFuture<ICommandStatus>();
        dispatcher.register(1, f);
        publishStatus(1, 1);
        f.get(TIMEOUT_MS, TimeUnit.MILLISECONDS);
        assertFalse(dispatcher.isClosed());

        // wait for idle timeout
        long deadline = System.currentTimeMillis() + TIMEOUT_MS;
        while (!dispatcher.isClosed() && System.currentTimeMillis() < deadline)
            Thread.sleep(20);

        assertTrue(dispatcher.isClosed());
        assertEquals(1, closeCount.get());
        assertEquals(CommandAckDispatcher.RegisterResult.CLOSED,
            dispatcher.register(2, new CompletableFuture<>()));

        // subscription must have been canceled
        deadline = System.currentTimeMillis() + TIMEOUT_MS;
        while (eventBus.getNumberOfSubscribers(statusTopic) > 0 && System.currentTimeMillis() < deadline)
            Thread.sleep(20);
        assertEquals(0, eventBus.getNumberOfSubscribers(statusTopic));
    }


    @Test
    public void testNotClosedWhileCommandsPending() throws Exception
    {
        var dispatcher = new CommandAckDispatcher(eventBus, statusTopic, 100, null);

        var f1 = new CompletableFuture<ICommandStatus>();
        var f2 = new CompletableFuture<ICommandStatus>();
        dispatcher.register(1, f1);
        dispatcher.register(2, f2);

        // complete first command, second one is still pending
        publishStatus(1, 1);
        f1.get(TIMEOUT_MS, TimeUnit.MILLISECONDS);
        Thread.sleep(300);
        assertFalse(dispatcher.isClosed());

        publishStatus(2, 2);
        assertNotNull(f2.get(TIMEOUT_MS, TimeUnit.MILLISECONDS));
    }


    @Test
    public void testSingleCloseCheckScheduled() throws Exception
    {
        var dispatcher = new CountingDispatcher(eventBus, statusTopic, 60000, null);

        // each sequential command empties the pending map when it completes
        int numCommands = 1000;
        for (int i = 1; i <= numCommands; i++)
        {
            var f = new CompletableFuture<ICommandStatus>();
            dispatcher.register(i, f);
            publishStatus(i, i);
            f.get(TIMEOUT_MS, TimeUnit.MILLISECONDS);
        }

        assertEquals(1, dispatcher.numCloseChecks.get());
        synchronized (dispatcher)
        {
            assertTrue(dispatcher.closeCheckScheduled);
        }
    }


    @Test
    public void testCloseAfterActivityDuringIdlePeriod() throws Exception
    {
        var closeCount = new AtomicInteger();
        var dispatcher = new CountingDispatcher(eventBus, statusTopic, 300, closeCount);

        // first command schedules the check
        var f1 = new CompletableFuture<ICommandStatus>();
        dispatcher.register(1, f1);
        publishStatus(1, 1);
        f1.get(TIMEOUT_MS, TimeUnit.MILLISECONDS);

        // second command just before the check runs
        Thread.sleep(200);
        var f2 = new CompletableFuture<ICommandStatus>();
        dispatcher.register(2, f2);
        publishStatus(2, 2);
        f2.get(TIMEOUT_MS, TimeUnit.MILLISECONDS);

        // the first check sees recent activity: it must reschedule, not give up
        long deadline = System.currentTimeMillis() + TIMEOUT_MS;
        while (!dispatcher.isClosed() && System.currentTimeMillis() < deadline)
            Thread.sleep(20);

        assertTrue(dispatcher.isClosed());
        assertEquals(1, closeCount.get());
        assertEquals(2, dispatcher.numCloseChecks.get());
    }
}
