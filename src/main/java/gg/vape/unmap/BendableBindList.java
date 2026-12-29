package gg.vape.unmap;

import gg.vape.unmap.Bendable;
import java.util.concurrent.CopyOnWriteArrayList;

class BendableBindList
extends CopyOnWriteArrayList<Integer> {
    final Bendable owner;

    BendableBindList(Bendable owner) {
        this.owner = owner;
    }

    @Override
    public boolean add(Integer bindId) {
        boolean result = super.add(bindId);
        if (result && gg.vape.Vape.INSTANCE != null) {
            gg.vape.Vape.INSTANCE.saveAndStop();
        }
        return result;
    }

    @Override
    public boolean remove(Object o) {
        boolean result = super.remove(o);
        if (result && gg.vape.Vape.INSTANCE != null) {
            gg.vape.Vape.INSTANCE.saveAndStop();
        }
        return result;
    }

    @Override
    public void clear() {
        boolean hadItems = !this.isEmpty();
        super.clear();
        if (hadItems && gg.vape.Vape.INSTANCE != null) {
            gg.vape.Vape.INSTANCE.saveAndStop();
        }
    }
}
