/***************************** BEGIN LICENSE BLOCK ***************************

The contents of this file are subject to the Mozilla Public License, v. 2.0.
If a copy of the MPL was not distributed with this file, You can obtain one
at http://mozilla.org/MPL/2.0/.

Software distributed under the License is distributed on an "AS IS" basis,
WITHOUT WARRANTY OF ANY KIND, either express or implied. See the License
for the specific language governing rights and limitations under the License.

******************************* END LICENSE BLOCK ***************************/

package org.sensorhub.impl.service.consys.task;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.Test;
import org.sensorhub.api.command.CommandStatus;
import org.sensorhub.api.command.ICommandStatus;
import org.sensorhub.api.command.ICommandStatus.CommandStatusCode;
import org.sensorhub.api.common.BigId;
import org.sensorhub.impl.common.IdEncodersBase32;
import org.sensorhub.impl.service.consys.ResourceParseException;
import org.sensorhub.impl.service.consys.resource.RequestContext;
import org.sensorhub.impl.service.consys.task.CommandStatusHandler.CommandStatusHandlerContextData;
import org.vast.util.TimeExtent;


public class TestCommandStatusBindingJson
{
    static final IdEncodersBase32 ID_ENCODERS = new IdEncodersBase32();
    static final BigId CMD_ID = BigId.fromLong(1, 42);
    static final String CMD_ID_STR = ID_ENCODERS.getCommandIdEncoder().encodeID(CMD_ID);
    static final Instant T1 = Instant.parse("2026-10-01T00:00:00Z");
    static final Instant T2 = Instant.parse("2026-10-01T00:00:05Z");


    ICommandStatus read(String executionTimeJson) throws IOException
    {
        var json = "{\"command@id\": \"" + CMD_ID_STR + "\", " +
            "\"reportTime\": \"2026-10-01T00:00:10Z\", " +
            "\"statusCode\": \"COMPLETED\", " +
            "\"executionTime\": " + executionTimeJson + "}";
        return read(json.getBytes(StandardCharsets.UTF_8));
    }


    ICommandStatus read(byte[] json) throws IOException
    {
        var ctx = new RequestContext(new ByteArrayInputStream(json));
        ctx.setData(new CommandStatusHandlerContextData());
        var binding = new CommandStatusBindingJson(ctx, ID_ENCODERS, true, null);
        return binding.deserialize();
    }


    @Test
    public void testReadArray() throws Exception
    {
        var status = read("[\"2026-10-01T00:00:00Z\", \"2026-10-01T00:00:05Z\"]");
        assertEquals(TimeExtent.period(T1, T2), status.getExecutionTime());
    }


    @Test
    public void testReadArrayWithNow() throws Exception
    {
        var status = read("[\"2026-10-01T00:00:00Z\", \"now\"]");
        assertEquals(T1, status.getExecutionTime().begin());
        assertTrue(status.getExecutionTime().endsNow());

        status = read("[\"now\", \"2999-01-01T00:00:00Z\"]");
        assertTrue(status.getExecutionTime().beginsNow());
        assertEquals(Instant.parse("2999-01-01T00:00:00Z"), status.getExecutionTime().end());

        status = read("[\"now\", \"now\"]");
        assertTrue(status.getExecutionTime().isNow());
    }


    @Test
    public void testReadStringAlias() throws Exception
    {
        var status = read("\"2026-10-01T00:00:00Z/2026-10-01T00:00:05Z\"");
        assertEquals(TimeExtent.period(T1, T2), status.getExecutionTime());
    }


    @Test(expected = ResourceParseException.class)
    public void testReadArrayWrongSize() throws Exception
    {
        read("[\"2026-10-01T00:00:00Z\", \"2026-10-01T00:00:05Z\", \"2026-10-01T00:00:06Z\"]");
    }


    @Test
    public void testReadArrayInvalidBound() throws Exception
    {
        for (var json: new String[] {
            "[\"2026-10-01T00:00:00Z\", \"\"]",
            "[\"2026-10-01T00:00:00Z/2026-10-01T00:00:05Z\", \"2026-10-01T00:00:06Z\"]" })
        {
            try
            {
                read(json);
                fail("Accepted " + json);
            }
            catch (ResourceParseException e)
            {
                // expected
            }
        }
    }


    @Test
    public void testRoundTrip() throws Exception
    {
        var status = new CommandStatus.Builder()
            .withCommand(CMD_ID)
            .withReportTime(Instant.parse("2026-10-01T00:00:10Z"))
            .withStatusCode(CommandStatusCode.COMPLETED)
            .withExecutionTime(TimeExtent.period(T1, T2))
            .build();

        var os = new ByteArrayOutputStream();
        var ctx = new RequestContext(os);
        ctx.setData(new CommandStatusHandlerContextData());
        var writer = new CommandStatusBindingJson(ctx, ID_ENCODERS, false, null);
        writer.serialize(null, status, false);

        var json = os.toByteArray();
        assertTrue(new String(json, StandardCharsets.UTF_8).replaceAll("\\s", "").contains("\"executionTime\":["));
        assertEquals(status.getExecutionTime(), read(json).getExecutionTime());
    }
}
