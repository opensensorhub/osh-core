package org.sensorhub.impl.datastore.mem;

import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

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
    private volatile IFeatureStore featureStore;
    private volatile InMemoryFeatureStore scratchPad;
    private final ReentrantLock lock = new ReentrantLock();
    private final int COMMIT_TIMEOUT = 2;
    private final int TRANSACTION_TIMEOUT = 2;

    public InMemoryFeatureDatabase()
    {
        this(0);
    }


    public InMemoryFeatureDatabase(int databaseNum)
    {
        this.databaseNum = databaseNum;
        this.featureStore = new InMemoryFeatureStore(databaseNum);
        this.scratchPad = new InMemoryFeatureStore(databaseNum);
    }

    @Override
    protected void doInit() throws SensorHubException
    {
        if (config.databaseNum != null)
            this.databaseNum = config.databaseNum;

        this.featureStore = new InMemoryFeatureStore(databaseNum);
        this.scratchPad = new InMemoryFeatureStore(databaseNum);
    }

    /**
     * Returns the scratchpad to a thread in the middle of a transaction (the
     * thread holding the lock), and the committed store to all other threads.
     */
    @Override
    public IFeatureStore getFeatureStore()
    {
        return lock.isHeldByCurrentThread() ? this.scratchPad : this.featureStore;
    }


    @Override
    public Integer getDatabaseNum()
    {
        return databaseNum;
    }


    @Override
    public <T> T executeTransaction(Callable<T> transaction) throws Exception
    {
        if(!lock.tryLock(TRANSACTION_TIMEOUT, TimeUnit.SECONDS)) {
            return null;
        }
        try {
            var snapshot = scratchPad.clone();
            try {
                return transaction.call();
            } catch (Exception e) {
                scratchPad = snapshot;
                throw e;
            }
        } finally {
            lock.unlock();
        }
    }


    @Override
    public void commit()
    {
        boolean isLockAcquired = false;
        try {
            isLockAcquired = lock.tryLock(COMMIT_TIMEOUT, TimeUnit.SECONDS);
            if(!isLockAcquired) {
                throw new IllegalStateException("Timed out waiting for lock to commit feature store");
            }
            this.featureStore = this.scratchPad;
            this.scratchPad = this.scratchPad.clone();
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        } finally {
            if(isLockAcquired) {
                lock.unlock();
            }
        }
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
