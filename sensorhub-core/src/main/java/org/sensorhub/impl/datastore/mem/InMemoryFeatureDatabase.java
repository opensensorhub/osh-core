package org.sensorhub.impl.datastore.mem;

import java.util.concurrent.Callable;
import org.sensorhub.api.common.SensorHubException;
import org.sensorhub.api.database.DatabaseConfig;
import org.sensorhub.api.database.IFeatureDatabase;
import org.sensorhub.api.datastore.feature.IFeatureStore;
import org.sensorhub.impl.module.AbstractModule;


/**
 * <p>
 * In-memory implementation of a feature database, backed by an
 * {@link InMemoryFeatureStore}. Only the latest version of each feature
 * is kept (no history), and all content is lost when the module is unloaded.
 * </p>
 */
public class InMemoryFeatureDatabase extends AbstractModule<DatabaseConfig> implements IFeatureDatabase
{
    int databaseNum = 0;
    IFeatureStore featureStore;


    public InMemoryFeatureDatabase()
    {
        this(0);
    }


    public InMemoryFeatureDatabase(int databaseNum)
    {
        this.databaseNum = databaseNum;
        this.featureStore = new InMemoryFeatureStore(databaseNum);
    }


    @Override
    public IFeatureStore getFeatureStore()
    {
        return featureStore;
    }


    @Override
    public Integer getDatabaseNum()
    {
        return databaseNum;
    }


    @Override
    public <T> T executeTransaction(Callable<T> transaction) throws Exception
    {
        throw new UnsupportedOperationException();
    }


    @Override
    public void commit()
    {
    }


    @Override
    protected void doStart() throws SensorHubException
    {
    }


    @Override
    protected void doStop() throws SensorHubException
    {
    }


    @Override
    public boolean isOpen()
    {
        return true;
    }


    @Override
    public boolean isReadOnly()
    {
        return false;
    }

}
