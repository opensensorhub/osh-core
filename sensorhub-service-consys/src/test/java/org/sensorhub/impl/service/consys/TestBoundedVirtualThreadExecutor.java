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

import static org.junit.Assert.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;


public class TestBoundedVirtualThreadExecutor
{

    @Test
    public void testRunsInVirtualThread() throws Exception
    {
        var exec = new BoundedVirtualThreadExecutor("test-", 1);
        var isVirtual = new AtomicBoolean();
        var done = new CountDownLatch(1);

        exec.execute(() -> {
            isVirtual.set(Thread.currentThread().isVirtual());
            done.countDown();
        });

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertTrue(isVirtual.get());
    }


    @Test
    public void testRejectWhenLimitReached() throws Exception
    {
        int max = 50;
        var exec = new BoundedVirtualThreadExecutor("test-", max);
        var release = new CountDownLatch(1);
        var started = new CountDownLatch(max);

        // fill up executor with blocked tasks
        for (int i = 0; i < max; i++)
        {
            exec.execute(() -> {
                started.countDown();
                try { release.await(); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            });
        }

        assertTrue(started.await(5, TimeUnit.SECONDS));
        assertEquals(max, exec.getActiveCount());

        // next task must be rejected
        assertThrows(RejectedExecutionException.class, () -> exec.execute(() -> {}));

        // permits are released when tasks complete
        release.countDown();
        var deadline = System.currentTimeMillis() + 5000;
        while (exec.getActiveCount() > 0 && System.currentTimeMillis() < deadline)
            Thread.sleep(10);
        assertEquals(0, exec.getActiveCount());

        var done = new CountDownLatch(1);
        exec.execute(done::countDown);
        assertTrue(done.await(5, TimeUnit.SECONDS));
    }


    @Test
    public void testPermitReleasedOnTaskError() throws Exception
    {
        var exec = new BoundedVirtualThreadExecutor("test-", 1);

        var deadline = System.currentTimeMillis() + 5000;
        exec.execute(() -> { throw new IllegalStateException("expected test error"); });
        while (exec.getActiveCount() > 0 && System.currentTimeMillis() < deadline)
            Thread.sleep(10);
        assertEquals(0, exec.getActiveCount());
    }
}
