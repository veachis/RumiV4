package gg.vape.sync;

import gg.vape.Vape;
import java.util.concurrent.atomic.AtomicBoolean;

public class SyncStoreRequestWorker
implements Runnable {
    private final AtomicBoolean saveRequested = new AtomicBoolean();

    public void requestSave() {
        this.saveRequested.set(true);
    }

    @Override
    public void run() {
        while (true) {
            try {
                Thread.sleep(25L);
            }
            catch (InterruptedException interruptedException) {
                interruptedException.printStackTrace();
            }
            if (!this.saveRequested.getAndSet(false)) continue;
            Vape.INSTANCE.getSyncThread().saveSettings();
        }
    }
}

