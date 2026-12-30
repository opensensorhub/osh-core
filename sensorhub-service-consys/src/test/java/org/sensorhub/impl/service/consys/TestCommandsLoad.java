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
import static org.junit.Assume.assumeTrue;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import java.util.function.IntSupplier;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestName;
import org.sensorhub.api.command.CommandException;
import org.sensorhub.api.command.CommandStatus;
import org.sensorhub.api.command.CommandStatusEvent;
import org.sensorhub.api.command.ICommandData;
import org.sensorhub.api.command.ICommandStatus;
import org.sensorhub.api.command.IStreamingControlInterface;
import org.sensorhub.api.sensor.SensorConfig;
import org.sensorhub.impl.sensor.AbstractSensorControl;
import org.sensorhub.impl.sensor.FakeSensor;
import org.sensorhub.impl.sensor.IFakeSensorOutput;
import org.sensorhub.api.data.DataEvent;
import org.sensorhub.impl.sensor.AbstractSensorOutput;
import org.sensorhub.impl.service.consys.resource.ResourceFormat;
import org.vast.data.DataBlockDouble;
import org.vast.data.TextEncodingImpl;
import org.vast.swe.SWEHelper;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.opengis.swe.v20.DataComponent;
import net.opengis.swe.v20.DataEncoding;


/**
 * <p>
 * Load test for command submission via the CS API.
 * </p><p>
 * A fake sensor exposes a control input whose behavior can be configured to
 * either acknowledge commands immediately and execute them in parallel, or
 * process them strictly one at a time. Many commands are then POSTed
 * concurrently and the test reports status code distribution, latency
 * percentiles and throughput.
 * </p><p>
 * The default parameters keep the run short enough for a normal build.
 * They can be overridden with system properties, e.g.:<br>
 * <code>./gradlew :sensorhub-service-consys:test --tests '*TestCommandsLoad'
 * -Dloadtest.numCommands=10000 -Dloadtest.concurrency=500 -Dloadtest.stress=true</code>
 * </p>
 *
 * @author Alex Robin
 * @since Dec 17, 2026
 */
public class TestCommandsLoad extends AbstractTestApiBase
{
    static final String SENSOR_UID = "urn:osh:test:loadtest:sensor001";
    static final String INPUT_NAME = "loadtest";

    // load parameters (can be overridden with -Dloadtest.xxx system properties)
    static final int NUM_COMMANDS = Integer.getInteger("loadtest.numCommands", 1000);
    static final int CONCURRENCY = Integer.getInteger("loadtest.concurrency", 100);
    static final int EXEC_DELAY_MS = Integer.getInteger("loadtest.execDelayMs", 10);
    static final int OVERLOAD_MAX_REQUESTS = Integer.getInteger("loadtest.overloadMaxRequests", 10);
    static final int MAX_CONCURRENT_REQUESTS = Integer.getInteger("loadtest.maxConcurrentRequests", 0); // 0 = service default
    static final boolean RUN_STRESS = Boolean.getBoolean("loadtest.stress");
    static final int OBS_RECORD_SIZE = Integer.getInteger("loadtest.obsRecordSize", 20); // number of double fields
    static final long COMPLETION_TIMEOUT_MS = 60000;
    static final String REJECT_MSG = "Command not allowed in current state";

    @Rule
    public TestName testName = new TestName();

    LoadTestControl control;
    LoadTestOutput obsOutput;
    ObsGenerator obsGenerator;
    String controlStreamId;


    /*
     * Control input with configurable behavior
     */
    static class LoadTestControl extends AbstractSensorControl<FakeSensor> implements IStreamingControlInterface
    {
        enum Mode
        {
            /* ACK immediately with ACCEPTED status, execute in background
               and report COMPLETED status asynchronously */
            PARALLEL,

            /* complete future only when command is executed, so commands
               are processed one at a time by the framework */
            SEQUENTIAL,

            /* reject all commands synchronously */
            REJECT
        }

        final DataComponent cmdStruct;
        volatile Mode mode = Mode.PARALLEL;
        volatile long execDelayMs = EXEC_DELAY_MS;
        final AtomicInteger received = new AtomicInteger();
        final AtomicInteger completed = new AtomicInteger();
        final AtomicInteger executing = new AtomicInteger();
        final AtomicInteger maxExecuting = new AtomicInteger();


        LoadTestControl(FakeSensor parentSensor)
        {
            super(INPUT_NAME, parentSensor);

            var swe = new SWEHelper();
            this.cmdStruct = swe.createRecord()
                .name(INPUT_NAME)
                .definition("urn:osh:test:def:loadtest")
                .addField("value", swe.createCount()
                    .definition("urn:osh:test:def:value"))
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
            received.incrementAndGet();

            if (mode == Mode.REJECT)
                return CompletableFuture.completedFuture(CommandStatus.rejected(command.getID(), REJECT_MSG));

            maxExecuting.accumulateAndGet(executing.incrementAndGet(), Math::max);
            Executor delayed = CompletableFuture.delayedExecutor(execDelayMs, TimeUnit.MILLISECONDS);

            if (mode == Mode.SEQUENTIAL)
            {
                // status is returned only once command is executed
                return CompletableFuture.supplyAsync(() -> {
                    executing.decrementAndGet();
                    completed.incrementAndGet();
                    return CommandStatus.completed(command.getID());
                }, delayed);
            }
            else
            {
                // execute in background and report final status asynchronously
                delayed.execute(() -> {
                    executing.decrementAndGet();
                    completed.incrementAndGet();
                    eventHandler.publish(new CommandStatusEvent(this, 0L, CommandStatus.completed(command.getID())));
                });

                // ACK immediately so we can receive the next command
                return CompletableFuture.completedFuture(CommandStatus.accepted(command.getID()));
            }
        }


        @Override
        public void validateCommand(ICommandData command) throws CommandException
        {
        }
    }


    /*
     * Result of a single HTTP request
     */
    record RequestResult(int statusCode, long latencyNanos, String error) {}


    /*
     * Aggregated results of a load run
     */
    static class LoadStats
    {
        final List<RequestResult> results;
        final long elapsedNanos;
        final Map<Integer, Integer> statusCounts = new TreeMap<>();
        final long[] sortedLatencies;

        LoadStats(List<RequestResult> results, long elapsedNanos)
        {
            this.results = results;
            this.elapsedNanos = elapsedNanos;
            for (var r: results)
                statusCounts.merge(r.statusCode(), 1, Integer::sum);
            this.sortedLatencies = results.stream().mapToLong(RequestResult::latencyNanos).sorted().toArray();
        }

        int count(int statusCode)
        {
            return statusCounts.getOrDefault(statusCode, 0);
        }
        
        int successCount()
        {
            return count(200);
        }

        double percentileMs(double p)
        {
            if (sortedLatencies.length == 0)
                return Double.NaN;
            int idx = (int)Math.ceil(p / 100.0 * sortedLatencies.length) - 1;
            idx = Math.max(0, Math.min(idx, sortedLatencies.length - 1));
            return sortedLatencies[idx] / 1e6;
        }

        double throughput()
        {
            return results.size() / (elapsedNanos / 1e9);
        }

        String firstError()
        {
            return results.stream()
                .filter(r -> r.error() != null)
                .map(RequestResult::error)
                .findFirst().orElse(null);
        }

        @Override
        public String toString()
        {
            return String.format(
                "%d requests in %.2fs (%.0f req/s), status codes %s, latency ms p50=%.1f p95=%.1f p99=%.1f max=%.1f",
                results.size(), elapsedNanos / 1e9, throughput(), statusCounts,
                percentileMs(50), percentileMs(95), percentileMs(99), percentileMs(100));
        }
    }


    /*
     * Sensor output used to generate observation load. Observations go through
     * the normal driver path (event bus -> system registry -> database).
     */
    static class LoadTestOutput extends AbstractSensorOutput<FakeSensor> implements IFakeSensorOutput
    {
        final DataComponent recordStruct;
        final int numFields;

        LoadTestOutput(FakeSensor parentSensor, int numFields)
        {
            super("obsload", parentSensor);
            this.numFields = numFields;

            var swe = new SWEHelper();
            var rec = swe.createRecord()
                .name(getName())
                .definition("urn:osh:test:def:obsload")
                .addField("time", swe.createTime().asSamplingTimeIsoUTC());
            for (int i = 0; i < numFields - 1; i++)
                rec.addField("v" + i, swe.createQuantity().uomCode("m"));
            this.recordStruct = rec.build();
        }

        /*
         * timeSecs must be unique per record since the database
         * keys observations by datastream and phenomenon time
         */
        void publishRecord(double timeSecs)
        {
            long now = System.currentTimeMillis();
            var data = new DataBlockDouble(numFields);
            data.setDoubleValue(0, timeSecs);
            for (int i = 1; i < numFields; i++)
                data.setDoubleValue(i, ThreadLocalRandom.current().nextDouble());

            latestRecord = data;
            latestRecordTime = now;
            eventHandler.publish(new DataEvent(now, this, data));
        }

        @Override
        public DataComponent getRecordDescription()
        {
            return recordStruct;
        }

        @Override
        public DataEncoding getRecommendedEncoding()
        {
            return new TextEncodingImpl();
        }

        @Override
        public double getAverageSamplingPeriod()
        {
            return 0.001;
        }

        @Override
        public CompletableFuture<Integer> start(long delay)
        {
            // records are published by ObsGenerator
            return CompletableFuture.completedFuture(0);
        }

        @Override
        public void stop()
        {
        }
    }


    /*
     * Publishes observations at a fixed average rate in a background thread
     */
    static class ObsGenerator implements Runnable
    {
        final LoadTestOutput output;
        final double rate;
        final AtomicLong published = new AtomicLong();
        volatile boolean running = true;
        volatile long startNanos, stopNanos;
        Thread thread;

        ObsGenerator(LoadTestOutput output, double rate)
        {
            this.output = output;
            this.rate = rate;
        }

        void start()
        {
            thread = new Thread(this, "ObsGenerator");
            thread.setDaemon(true);
            thread.start();
        }

        void stop() throws InterruptedException
        {
            running = false;
            thread.join(5000);
        }

        @Override
        public void run()
        {
            startNanos = System.nanoTime();
            double startTimeSecs = System.currentTimeMillis() / 1000.0;
            while (running)
            {
                long target = (long)((System.nanoTime() - startNanos) / 1e9 * rate);
                while (published.get() < target && running)
                {
                    // space record timestamps by 1/rate so they are all unique
                    output.publishRecord(startTimeSecs + published.get() / rate);
                    published.incrementAndGet();
                }

                LockSupport.parkNanos(1_000_000);
            }
            stopNanos = System.nanoTime();
        }

        double achievedRate()
        {
            long end = stopNanos > 0 ? stopNanos : System.nanoTime();
            return published.get() / ((end - startNanos) / 1e9);
        }
    }


    /**
     * Override to register a database handling the test sensor before it is started.
     * By default, the sensor data goes to the in-memory system state DB.
     */
    protected void setupDriverDatabase() throws Exception
    {
    }


    protected void startObsLoad(double obsPerSecond) throws InterruptedException
    {
        obsGenerator = new ObsGenerator(obsOutput, obsPerSecond);
        obsGenerator.start();

        // let ingestion ramp up before sending commands
        Thread.sleep(1000);
        log.info("Observation load started: target {} obs/s, {} fields per record", obsPerSecond, OBS_RECORD_SIZE);
    }


    protected void stopObsLoad()
    {
        if (obsGenerator != null)
        {
            try
            {
                obsGenerator.stop();
                log.info("Observation load: published {} obs, achieved {} obs/s",
                    obsGenerator.published.get(), String.format("%.0f", obsGenerator.achievedRate()));
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
            }
            finally
            {
                obsGenerator = null;
            }
        }
    }


    @Override
    protected void customizeServiceConfig(ConSysApiServiceConfig config)
    {
        if (testName.getMethodName().contains("Overload"))
            config.maxConcurrentRequests = OVERLOAD_MAX_REQUESTS;
        else if (MAX_CONCURRENT_REQUESTS > 0)
            config.maxConcurrentRequests = MAX_CONCURRENT_REQUESTS;
    }


    @Before
    public void registerSensor() throws Exception
    {
        var moduleRegistry = hub.getModuleRegistry();
        setupDriverDatabase();

        var sensorCfg = new SensorConfig();
        sensorCfg.autoStart = false;
        sensorCfg.moduleClass = FakeSensor.class.getCanonicalName();
        sensorCfg.name = "Load Test Sensor";
        var sensor = (FakeSensor)moduleRegistry.loadModule(sensorCfg);

        sensor.init();
        sensor.setSensorUID(SENSOR_UID);
        obsOutput = new LoadTestOutput(sensor, OBS_RECORD_SIZE);
        sensor.setDataInterfaces(obsOutput);
        control = new LoadTestControl(sensor);
        sensor.setControlInterfaces(control);
        moduleRegistry.startModule(sensorCfg.id);

        controlStreamId = waitForControlStream(INPUT_NAME);
        log.info("Control stream ID = {}", controlStreamId);
    }


    @After
    public void logReceiverStats()
    {
        stopObsLoad();

        if (control != null)
        {
            log.info("Receiver stats: received={}, completed={}, max executing at once={}",
                control.received.get(), control.completed.get(), control.maxExecuting.get());
        }
    }


    /*
     * Receiver ACKs immediately and executes in parallel.
     * All commands must be accepted.
     */
    @Test
    public void testParallelReceiver() throws Exception
    {
        doParallelReceiverTest("Parallel receiver");
    }


    protected LoadStats doParallelReceiverTest(String label) throws Exception
    {
        control.mode = LoadTestControl.Mode.PARALLEL;

        var stats = runLoad(NUM_COMMANDS, CONCURRENCY);
        log.info("{}: {}", label, stats);

        assertEquals("All commands should be accepted. First error: " + stats.firstError(),
            NUM_COMMANDS, stats.successCount());
        waitForCount(control.completed::get, NUM_COMMANDS);
        assertEquals(NUM_COMMANDS, control.received.get());

        // commands should overlap if receiver ACKs immediately
        if (EXEC_DELAY_MS > 0 && CONCURRENCY > 1)
            assertTrue("Commands should be executed concurrently", control.maxExecuting.get() > 1);

        return stats;
    }


    /*
     * Receiver completes the status future only after execution, so the
     * framework sends commands one at a time. Latency shows the queueing.
     * Load is sized so queued commands complete within the request timeout.
     */
    @Test
    public void testSequentialReceiver() throws Exception
    {
        doSequentialReceiverTest("Sequential receiver");
    }


    protected LoadStats doSequentialReceiverTest(String label) throws Exception
    {
        control.mode = LoadTestControl.Mode.SEQUENTIAL;

        // keep queue wait well below request timeout (~30s)
        int numCommands = Math.min(NUM_COMMANDS, 500);
        var stats = runLoad(numCommands, CONCURRENCY);
        log.info("{}: {}", label, stats);

        assertEquals("All commands should be accepted. First error: " + stats.firstError(),
            numCommands, stats.successCount());
        assertEquals(numCommands, control.completed.get());
        assertEquals("Commands should be executed one at a time", 1, control.maxExecuting.get());

        return stats;
    }


    /*
     * Service is configured with a low max number of concurrent requests and
     * the receiver is slow, so excess requests must be rejected with HTTP 503.
     * Every command that was not rejected must reach the receiver.
     */
    @Test
    public void testOverloadRejected() throws Exception
    {
        assertEquals(OVERLOAD_MAX_REQUESTS, service.getMaxConcurrentRequests());
        control.mode = LoadTestControl.Mode.SEQUENTIAL;
        control.execDelayMs = 100;

        int numCommands = Math.min(NUM_COMMANDS, 200);
        int concurrency = OVERLOAD_MAX_REQUESTS * 5;
        var stats = runLoad(numCommands, concurrency);
        log.info("Overload (max {} concurrent requests): {}", OVERLOAD_MAX_REQUESTS, stats);

        // only expected codes
        for (var code: stats.statusCounts.keySet())
            assertTrue("Unexpected status code " + code + ". First error: " + stats.firstError(),
                isSuccess(code) || code == 202 || code == 503);

        assertTrue("Some requests should be rejected with 503", stats.count(503) > 0);
        assertTrue("Some requests should be accepted", stats.successCount() > 0);

        // all non rejected commands must be executed (including 202 timeouts)
        int notRejected = numCommands - stats.count(503);
        waitForCount(control.completed::get, notRejected);
        assertEquals(notRejected, control.received.get());
    }


    /*
     * Receiver rejects the command synchronously. The response must be 200
     * (like for accepted commands) with the REJECTED status, including the
     * reason, in the body.
     */
    @Test
    public void testRejectedCommand() throws Exception
    {
        control.mode = LoadTestControl.Mode.REJECT;

        var url = URI.create(concat(apiRootUrl, CONTROL_COLLECTION + "/" + controlStreamId + "/" + CMD_COLLECTION));
        var req = HttpRequest.newBuilder(url)
            .POST(HttpRequest.BodyPublishers.ofString("{\"parameters\": {\"value\": 1}}"))
            .header("Content-Type", ResourceFormat.JSON.getMimeType())
            .header("Accept", ResourceFormat.JSON.getMimeType())
            .timeout(Duration.ofSeconds(30))
            .build();

        var client = HttpClient.newHttpClient();
        var resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        log.info("Rejected command response: {}\n{}", resp.statusCode(), resp.body());

        assertEquals("Wrong HTTP status. Body: " + resp.body(), 200, resp.statusCode());

        var status = JsonParser.parseString(resp.body()).getAsJsonObject();
        assertEquals("REJECTED", status.get("statusCode").getAsString());
        assertTrue("Missing rejection message", status.toString().contains(REJECT_MSG));
        assertEquals(1, control.received.get());
    }


    /*
     * Stress test with many commands awaiting ACK at the same time on a single
     * command stream. This currently hits the EventBus thread pool limit
     * (one status subscriber per pending command), so it only reports results.
     * Enabled with -Dloadtest.stress=true
     */
    @Test
    public void testStressManyPendingAcks() throws Exception
    {
        assumeTrue("Stress test disabled (use -Dloadtest.stress=true)", RUN_STRESS);
        control.mode = LoadTestControl.Mode.SEQUENTIAL;
        control.execDelayMs = EXEC_DELAY_MS;

        int concurrency = Math.max(CONCURRENCY, 300);
        var stats = runLoad(NUM_COMMANDS, concurrency);
        log.info("Stress, {} concurrent clients: {}", concurrency, stats);
        if (stats.firstError() != null)
            log.info("First error: {}", stats.firstError());
    }


    /*
     * POST numCommands commands with at most 'concurrency' requests in flight
     */
    protected LoadStats runLoad(int numCommands, int concurrency) throws Exception
    {
        var url = URI.create(concat(apiRootUrl, CONTROL_COLLECTION + "/" + controlStreamId + "/" + CMD_COLLECTION));
        var permits = new Semaphore(concurrency);
        var results = new ConcurrentLinkedQueue<RequestResult>();

        log.info("Sending {} commands to {} with concurrency {}", numCommands, url, concurrency);

        var client = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(10))
            .executor(Executors.newVirtualThreadPerTaskExecutor())
            .build();

        warmUpConnections(client, concurrency);

        long t0 = System.nanoTime();
        try (var exec = Executors.newVirtualThreadPerTaskExecutor())
        {
            for (int i = 0; i < numCommands; i++)
            {
                permits.acquire();
                final int cmdNum = i;
                exec.execute(() -> {
                    long start = System.nanoTime();
                    try
                    {
                        var body = "{\"parameters\": {\"value\": " + cmdNum + "}}";
                        var req = HttpRequest.newBuilder(url)
                            .POST(HttpRequest.BodyPublishers.ofString(body))
                            .header("Content-Type", ResourceFormat.JSON.getMimeType())
                            .header("Accept", ResourceFormat.JSON.getMimeType())
                            .timeout(Duration.ofSeconds(60))
                            .build();

                        var resp = client.send(req, HttpResponse.BodyHandlers.ofString());
                        var code = resp.statusCode();
                        var error = isSuccess(code) ? null : code + ": " + resp.body();
                        results.add(new RequestResult(code, System.nanoTime() - start, error));
                    }
                    catch (Exception e)
                    {
                        results.add(new RequestResult(-1, System.nanoTime() - start, e.toString()));
                    }
                    finally
                    {
                        permits.release();
                    }
                });
            }
        } // waits for all requests to complete

        long elapsed = System.nanoTime() - t0;
        assertEquals(numCommands, results.size());
        return new LoadStats(Collections.unmodifiableList(new ArrayList<>(results)), elapsed);
    }


    /*
     * The API responds to command requests with 200 and the initial command
     * status in the body
     */
    static boolean isSuccess(int statusCode)
    {
        return statusCode == 200;
    }
    
    
    /*
     * Open client connections before measuring, using concurrent GET requests.
     * Opening many connections at once can overflow the server socket accept
     * backlog, in which case the OS retries the connection after 1s, which would
     * show up as a latency outlier unrelated to command processing.
     * Connections are kept alive and reused by the client during the load run.
     */
    protected void warmUpConnections(HttpClient client, int concurrency) throws Exception
    {
        var url = URI.create(concat(apiRootUrl, CONTROL_COLLECTION + "/" + controlStreamId));
        var latch = new CountDownLatch(concurrency);

        try (var exec = Executors.newVirtualThreadPerTaskExecutor())
        {
            for (int i = 0; i < concurrency; i++)
            {
                exec.execute(() -> {
                    try
                    {
                        // wait for all requests to be ready so they use separate connections
                        latch.countDown();
                        latch.await();
                        var req = HttpRequest.newBuilder(url).GET().timeout(Duration.ofSeconds(30)).build();
                        client.send(req, HttpResponse.BodyHandlers.discarding());
                    }
                    catch (Exception e)
                    {
                        log.warn("Warm-up request failed: {}", e.toString());
                    }
                });
            }
        }
    }


    protected String waitForControlStream(String inputName) throws Exception
    {
        long deadline = System.currentTimeMillis() + TIMEOUT;
        while (System.currentTimeMillis() < deadline)
        {
            var items = sendGetRequestAndGetItems(CONTROL_COLLECTION, -1);
            for (JsonObject item: items)
            {
                if (inputName.equals(item.get("inputName").getAsString()))
                    return item.get("id").getAsString();
            }

            Thread.sleep(100);
        }

        fail("Control stream '" + inputName + "' not registered after " + TIMEOUT + "ms");
        return null;
    }


    protected void waitForCount(IntSupplier counter, int expected) throws InterruptedException
    {
        long deadline = System.currentTimeMillis() + COMPLETION_TIMEOUT_MS;
        while (counter.getAsInt() < expected && System.currentTimeMillis() < deadline)
            Thread.sleep(50);
        assertEquals(expected, counter.getAsInt());
    }
}
