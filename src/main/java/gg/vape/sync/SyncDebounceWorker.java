package gg.vape.sync;

import gg.vape.Vape;
import gg.vape.utils.SleepUtil;

public class SyncDebounceWorker
implements Runnable {
    private static final long DEBOUNCE_MILLIS = 150L;
    private long lastChangeTime;

    @Override
    public void run() {
        while (true) {
            this.processPendingSave();
        }
    }

    public void markChanged() {
        this.lastChangeTime = System.currentTimeMillis();
    }

    private void processPendingSave() {
        try {
            SleepUtil.sleep(50L);
            if (Vape.INSTANCE == null || Vape.INSTANCE.getPublicProfileSettings() == null) {
                return;
            }
            if (Vape.INSTANCE.getSyncThread() != null && Vape.INSTANCE.getSyncThread().hasPendingSave()) {
                long observedChangeTime = this.lastChangeTime;
                SleepUtil.sleep(DEBOUNCE_MILLIS);
                if (this.lastChangeTime == observedChangeTime || (System.currentTimeMillis() - this.lastChangeTime >= DEBOUNCE_MILLIS)) {
                    Vape.INSTANCE.getSyncThread().requestSave();
                }
            }
        }
        catch (Exception exception) {
            Vape.logThrowable(exception);
        }
    }
}
