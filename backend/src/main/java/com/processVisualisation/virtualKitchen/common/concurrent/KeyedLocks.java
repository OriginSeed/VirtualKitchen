package com.processVisualisation.virtualKitchen.common.concurrent;

/**
 * A lock per key (a user, a kitchen), for changes that read something and write it back and must not run at the same
 * time for the same key. A fixed number of locks is shared by all keys, so it never grows: two keys may now and then
 * wait for each other. Holds within this server. Don't take a second lock while holding one.
 */
public final class KeyedLocks {

    private final Object[] locks = new Object[256];

    public KeyedLocks() {
        for (int i = 0; i < locks.length; i++) {
            locks[i] = new Object();
        }
    }

    public Object of(Object key) {
        int hash = key.hashCode();
        return locks[Math.floorMod(hash ^ (hash >>> 16), locks.length)];
    }
}
