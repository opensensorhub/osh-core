/***************************** BEGIN LICENSE BLOCK ***************************

The contents of this file are subject to the Mozilla Public License, v. 2.0.
If a copy of the MPL was not distributed with this file, You can obtain one
at http://mozilla.org/MPL/2.0/.

Software distributed under the License is distributed on an "AS IS" basis,
WITHOUT WARRANTY OF ANY KIND, either express or implied. See the License
for the specific language governing rights and limitations under the License.

Copyright (C) 2026 GeoRobotix Innovative Research, LLC. All Rights Reserved.

******************************* END LICENSE BLOCK ***************************/

package org.sensorhub.impl.service.consys;

import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadFactory;
import org.vast.util.Asserts;


/**
 * <p>
 * Executor that runs each task in a new virtual thread, while limiting the
 * number of tasks running concurrently.
 * </p><p>
 * Tasks submitted when the limit is reached are not queued: {@link #execute}
 * throws a {@link RejectedExecutionException} immediately so the caller can
 * apply backpressure (e.g. respond with HTTP 503).
 * </p>
 *
 * @author Alex Robin
 * @since Dec 16, 2026
 */
public class BoundedVirtualThreadExecutor implements Executor
{
    private final int maxConcurrentTasks;
    private final Semaphore permits;
    private final ThreadFactory threadFactory;


    /**
     * @param namePrefix Prefix of the virtual thread names (a counter is appended)
     * @param maxConcurrentTasks Max number of tasks running concurrently
     */
    public BoundedVirtualThreadExecutor(String namePrefix, int maxConcurrentTasks)
    {
        Asserts.checkNotNull(namePrefix, "namePrefix");
        Asserts.checkArgument(maxConcurrentTasks > 0, "maxConcurrentTasks must be > 0");

        this.maxConcurrentTasks = maxConcurrentTasks;
        this.permits = new Semaphore(maxConcurrentTasks);
        this.threadFactory = Thread.ofVirtual().name(namePrefix, 0).factory();
    }


    @Override
    public void execute(Runnable task)
    {
        Asserts.checkNotNull(task, Runnable.class);

        if (!permits.tryAcquire())
            throw new RejectedExecutionException("Max number of concurrent tasks reached (" + maxConcurrentTasks + ")");

        try
        {
            threadFactory.newThread(() -> {
                try {
                    task.run();
                } finally {
                    permits.release();
                }
            }).start();
        }
        catch (Throwable e)
        {
            // release permit if thread could not be started
            permits.release();
            throw e;
        }
    }


    /**
     * @return The approximate number of tasks currently running
     */
    public int getActiveCount()
    {
        return maxConcurrentTasks - permits.availablePermits();
    }


    public int getMaxConcurrentTasks()
    {
        return maxConcurrentTasks;
    }
}
