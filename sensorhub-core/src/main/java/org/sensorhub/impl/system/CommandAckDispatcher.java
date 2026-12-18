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

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Flow.Subscription;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.sensorhub.api.command.CommandStatusEvent;
import org.sensorhub.api.command.ICommandStatus;
import org.sensorhub.api.event.IEventBus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.vast.util.Asserts;


/**
 * <p>
 * Dispatches the first status report received for each pending command of
 * a command stream to the future waiting for it, matching on correlation ID.
 * </p><p>
 * A single event bus subscription to the command stream status topic is
 * shared by all pending commands, so the cost of dispatching a status event
 * does not depend on the number of commands awaiting their first status.
 * </p><p>
 * The subscription is created when the first command is registered and is
 * canceled after the dispatcher has been idle (no pending command) for a
 * while. A closed dispatcher rejects new registrations, in which case the
 * caller must obtain a new dispatcher for the same topic.
 * </p>
 *
 * @author Alex Robin
 * @since Dec 17, 2026
 */
class CommandAckDispatcher
{
    static final Logger log = LoggerFactory.getLogger(CommandAckDispatcher.class);
    static final long DEFAULT_IDLE_TIMEOUT_MS = 60000;

    enum RegisterResult
    {
        REGISTERED,
        DUPLICATE_ID,
        CLOSED
    }

    final IEventBus eventBus;
    final String statusTopic;
    final long idleTimeoutMs;
    final Consumer<CommandAckDispatcher> onClose;
    final ConcurrentHashMap<Long, CompletableFuture<ICommandStatus>> pending = new ConcurrentHashMap<>();

    // guarded by this
    Subscription subscription;
    boolean closed;
    long lastActivityTime;
    boolean closeCheckScheduled;


    /**
     * @param eventBus Event bus to subscribe to
     * @param statusTopic Topic ID of the command stream status channel
     * @param idleTimeoutMs Time after which the subscription is canceled if no
     * command is pending
     * @param onClose Callback invoked when the dispatcher is closed
     */
    CommandAckDispatcher(IEventBus eventBus, String statusTopic, long idleTimeoutMs, Consumer<CommandAckDispatcher> onClose)
    {
        this.eventBus = Asserts.checkNotNull(eventBus, IEventBus.class);
        this.statusTopic = Asserts.checkNotNull(statusTopic, "statusTopic");
        this.idleTimeoutMs = idleTimeoutMs;
        this.onClose = onClose;
    }


    /**
     * Register a future to be completed with the first status report received
     * with the given correlation ID. The future is automatically unregistered
     * when it completes for any reason (status received, timeout, cancellation).
     * <p>This must be called before the command is published, so that the
     * subscription is active when the status is received.</p>
     * @param correlationID Correlation ID of the command
     * @param future Future to complete
     * @return The result of the registration
     */
    synchronized RegisterResult register(long correlationID, CompletableFuture<ICommandStatus> future)
    {
        if (closed)
            return RegisterResult.CLOSED;

        ensureSubscribed();

        if (pending.putIfAbsent(correlationID, future) != null)
            return RegisterResult.DUPLICATE_ID;

        lastActivityTime = System.currentTimeMillis();
        future.whenComplete((status, e) -> unregister(correlationID, future));
        return RegisterResult.REGISTERED;
    }


    protected void ensureSubscribed()
    {
        if (subscription != null)
            return;

        try
        {
            subscription = eventBus.newSubscription(CommandStatusEvent.class)
                .withTopicID(statusTopic)
                .consume(this::onStatusEvent)
                .get();

            log.debug("Subscribed to command status on {}", statusTopic);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while subscribing to command status", e);
        }
        catch (Exception e)
        {
            throw new IllegalStateException("Unable to subscribe to command status on " + statusTopic, e);
        }
    }


    protected void onStatusEvent(CommandStatusEvent event)
    {
        var future = pending.remove(event.getCorrelationID());
        if (future != null)
            future.complete(event.getStatus());
    }


    protected void unregister(long correlationID, CompletableFuture<ICommandStatus> future)
    {
        pending.remove(correlationID, future);

        synchronized (this)
        {
            lastActivityTime = System.currentTimeMillis();

            // schedule a check to close the subscription if idle, unless one
            // is already scheduled (it will see the new activity time)
            if (pending.isEmpty() && !closeCheckScheduled)
            {
                closeCheckScheduled = true;
                scheduleCloseCheck(idleTimeoutMs);
            }
        }
    }


    // must be called while holding the lock
    protected void scheduleCloseCheck(long delayMs)
    {
        CompletableFuture.delayedExecutor(delayMs, TimeUnit.MILLISECONDS)
            .execute(this::closeIfIdle);
    }


    protected synchronized void closeIfIdle()
    {
        if (closed || !pending.isEmpty())
        {
            // the next unregister() that empties the map schedules a new check
            closeCheckScheduled = false;
            return;
        }

        // activity during the idle period: check again when the period is up
        // instead of dropping the check, so the subscription is still closed
        // if no other command arrives
        long idleTime = System.currentTimeMillis() - lastActivityTime;
        if (idleTime < idleTimeoutMs)
        {
            scheduleCloseCheck(idleTimeoutMs - idleTime);
            return;
        }

        closeCheckScheduled = false;
        closed = true;
        if (subscription != null)
            subscription.cancel();

        log.debug("Unsubscribed from command status on {} (idle)", statusTopic);
        if (onClose != null)
            onClose.accept(this);
    }


    int getNumPending()
    {
        return pending.size();
    }


    synchronized boolean isClosed()
    {
        return closed;
    }
}
