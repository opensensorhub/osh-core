/***************************** BEGIN LICENSE BLOCK ***************************

The contents of this file are subject to the Mozilla Public License, v. 2.0.
If a copy of the MPL was not distributed with this file, You can obtain one
at http://mozilla.org/MPL/2.0/.

Software distributed under the License is distributed on an "AS IS" basis,
WITHOUT WARRANTY OF ANY KIND, either express or implied. See the License
for the specific language governing rights and limitations under the License.

******************************* END LICENSE BLOCK ***************************/

package org.sensorhub.impl.service.consys;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import org.junit.Before;
import org.junit.Test;
import org.sensorhub.api.command.CommandData;
import org.sensorhub.api.common.SensorHubException;
import com.google.gson.JsonObject;


/*
 * Commands at the top-level /commands endpoint
 * (OGC 23-002 /req/controlstream/cmd-canonical-endpoint, cmd-canonical-url)
 */
public class TestCommands extends AbstractTestApiBase
{
    static final String SWE_JSON = "?f=application%2Fswe%2Bjson";
    static final String SWE_CSV = "?f=application%2Fswe%2Bcsv";

    TestSystems systemsTest = new TestSystems();
    TestControlStreams controlsTest = new TestControlStreams();


    @Before
    public void setup() throws IOException, SensorHubException
    {
        super.setup();
        systemsTest.apiRootUrl = apiRootUrl;
        controlsTest.apiRootUrl = apiRootUrl;
    }


    /* add a system with 2 control streams and one command in each stream */
    protected void addCommands() throws Exception
    {
        var sysUrl = systemsTest.addFeature(1);
        controlsTest.addControlJson(sysUrl, 0);
        controlsTest.addControlJson(sysUrl, 1);

        // commands are sent to a receiver, so write them to the database directly
        for (var e: db.getCommandStreamStore().entrySet())
        {
            var params = e.getValue().getRecordStructure().createDataBlock();
            params.setDoubleValue(1, 21.5);
            params.setStringValue(2, "12345");

            db.getCommandStore().add(new CommandData.Builder()
                .withCommandStream(e.getKey().getInternalID())
                .withSender("test")
                .withIssueTime(Instant.now())
                .withParams(params)
                .build());
        }
    }


    @Test
    public void testListAllCommands() throws Exception
    {
        addCommands();

        var items = sendGetRequestAndGetItems(CMD_COLLECTION, 2);
        var streamIds = new HashSet<String>();
        for (var item: items)
            streamIds.add(item.get("controlstream@id").getAsString());
        assertEquals(2, streamIds.size());
    }


    @Test
    public void testGetCommandAtBothPaths() throws Exception
    {
        addCommands();

        for (var item: sendGetRequestAndGetItems(CMD_COLLECTION, 2))
        {
            var cmdId = item.get("id").getAsString();
            var csId = item.get("controlstream@id").getAsString();
            var canonicalPath = "/" + CMD_COLLECTION + "/" + cmdId;
            var nestedPath = "/" + CONTROL_COLLECTION + "/" + csId + canonicalPath;

            var canonical = (JsonObject)sendGetRequestAndParseJson(canonicalPath);
            var nested = (JsonObject)sendGetRequestAndParseJson(nestedPath);
            assertEquals(nested, canonical);

            // nested resource has a canonical link to /commands/{id}
            var hrefs = new ArrayList<String>();
            for (var l: nested.getAsJsonArray("links"))
            {
                var link = l.getAsJsonObject();
                if ("canonical".equals(link.get("rel").getAsString()))
                    hrefs.add(link.get("href").getAsString());
            }
            assertEquals(1, hrefs.size());
            assertTrue(hrefs.get(0).endsWith(canonicalPath));

            // sub-resources resolve under the canonical path
            sendGetRequestAndCheckStatus(canonicalPath + "/status", 200);

            // SWE Common formats use the schema of the command stream
            sendGetRequestAndCheckStatus(canonicalPath + SWE_JSON, 200);
            sendGetRequestAndCheckStatus(canonicalPath + SWE_CSV, 200);
        }
    }


    @Test
    public void testSweFormatRejectedOnAllCommands() throws Exception
    {
        addCommands();
        sendGetRequestAndCheckStatus(CMD_COLLECTION + SWE_JSON, 400);
    }


    @Test
    public void testLandingPageLinksToCommands() throws Exception
    {
        var home = (JsonObject)sendGetRequestAndParseJson("");
        var hrefs = new ArrayList<String>();
        for (var l: home.getAsJsonArray("links"))
        {
            var link = l.getAsJsonObject();
            if (CMD_COLLECTION.equals(link.get("rel").getAsString()))
                hrefs.add(link.get("href").getAsString());
        }
        assertEquals(1, hrefs.size());
        assertTrue(hrefs.get(0).endsWith("/" + CMD_COLLECTION));
    }


    @Test
    public void testPostOnAllCommandsRejected() throws Exception
    {
        var resp = sendPostRequest(CMD_COLLECTION, new JsonObject());
        assertEquals(405, resp.statusCode());
    }
}
