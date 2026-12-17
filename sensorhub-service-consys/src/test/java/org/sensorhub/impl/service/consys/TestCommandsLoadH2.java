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

import static org.junit.Assume.assumeTrue;
import java.io.File;
import org.junit.After;
import org.junit.BeforeClass;
import org.junit.Test;
import org.sensorhub.api.database.IObsSystemDatabase;
import org.sensorhub.api.module.IModule;
import org.sensorhub.api.module.ModuleEvent.ModuleState;
import org.sensorhub.impl.database.system.SystemDriverDatabaseConfig;
import org.sensorhub.impl.datastore.h2.MVObsSystemDatabaseConfig;


/**
 * <p>
 * Same command load scenarios as {@link TestCommandsLoad}, but with the test
 * sensor mapped to a dedicated H2 (MVStore) database, so that commands and
 * command status reports are persisted to H2 like in a real deployment.
 * </p><p>
 * Additional scenarios write observations to the same database while commands
 * are being sent, to measure the impact of a shared write load.
 * </p><p>
 * This test is disabled by default, enable it with -Dloadtest.h2=true
 * </p><p>
 * Extra parameters (system properties):
 * <ul>
 * <li>loadtest.obsRate: observations per second written during the
 *     "WithObsLoad" scenarios (default 5000)</li>
 * <li>loadtest.obsRecordSize: number of fields per observation (default 20)</li>
 * <li>loadtest.h2.autoCommitBufferSize: MVStore auto-commit buffer size in KB
 *     (default 1024, same as the database default)</li>
 * </ul>
 * </p>
 *
 * @author Alex Robin
 * @since Dec 17, 2026
 */
public class TestCommandsLoadH2 extends TestCommandsLoad
{
    static final boolean RUN_H2 = Boolean.getBoolean("loadtest.h2");
    static final int OBS_RATE = Integer.getInteger("loadtest.obsRate", 5000);
    static final int H2_AUTOCOMMIT_BUFFER_KB = Integer.getInteger("loadtest.h2.autoCommitBufferSize", 1024);
    static final int DRIVER_DB_NUM = 3;

    File driverDbFile;
    IObsSystemDatabase driverDb;


    @BeforeClass
    public static void checkEnabled()
    {
        assumeTrue("H2 load test disabled (use -Dloadtest.h2=true)", RUN_H2);
    }
    
    
    @Override
    protected void setupDriverDatabase() throws Exception
    {
        driverDbFile = File.createTempFile("cmd-loadtest-db-", ".dat");
        driverDbFile.deleteOnExit();

        var mvCfg = new MVObsSystemDatabaseConfig();
        mvCfg.storagePath = driverDbFile.getAbsolutePath();
        mvCfg.autoCommitBufferSize = H2_AUTOCOMMIT_BUFFER_KB;
        mvCfg.readOnly = false;

        var dbCfg = new SystemDriverDatabaseConfig();
        dbCfg.name = "Command Load Test H2 Database";
        dbCfg.databaseNum = DRIVER_DB_NUM;
        dbCfg.dbConfig = mvCfg;
        dbCfg.systemUIDs.add(SENSOR_UID);
        dbCfg.autoStart = true;

        driverDb = (IObsSystemDatabase)hub.getModuleRegistry().loadModule(dbCfg, TIMEOUT);
        ((IModule<?>)driverDb).waitForState(ModuleState.STARTED, TIMEOUT);
        log.info("Test sensor handled by H2 database {} (autoCommitBufferSize={}KB)",
            driverDbFile, H2_AUTOCOMMIT_BUFFER_KB);
    }


    @After
    public void logDatabaseStats()
    {
        if (driverDb != null)
        {
            log.info("H2 database: {} commands, {} status reports, {} observations, file size {} KB",
                driverDb.getCommandStore().getNumRecords(),
                driverDb.getCommandStore().getStatusReports().getNumRecords(),
                driverDb.getObservationStore().getNumRecords(),
                driverDbFile.length() / 1024);
        }
    }


    @Override
    public void cleanup()
    {
        super.cleanup();
        if (driverDbFile != null)
            driverDbFile.delete();
    }


    @Test
    public void testParallelReceiverWithObsLoad() throws Exception
    {
        startObsLoad(OBS_RATE);
        doParallelReceiverTest("Parallel receiver + " + OBS_RATE + " obs/s");
    }


    @Test
    public void testSequentialReceiverWithObsLoad() throws Exception
    {
        startObsLoad(OBS_RATE);
        doSequentialReceiverTest("Sequential receiver + " + OBS_RATE + " obs/s");
    }
}
