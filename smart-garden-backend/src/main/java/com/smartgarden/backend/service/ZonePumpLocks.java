package com.smartgarden.backend.service;

import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

@Component
public class ZonePumpLocks {

    private final Map<Long, Entry> locks = new HashMap<>();

    public <T> T run(Long zoneId, Supplier<T> action) {
        Entry entry;
        synchronized (locks) {
            entry = locks.computeIfAbsent(zoneId, ignored -> new Entry());
            entry.users++;
        }
        entry.lock.lock();
        try {
            return action.get();
        } finally {
            entry.lock.unlock();
            synchronized (locks) {
                if (--entry.users == 0) {
                    locks.remove(zoneId);
                }
            }
        }
    }

    public void run(Long zoneId, Runnable action) {
        run(zoneId, () -> {
            action.run();
            return null;
        });
    }

    private static final class Entry {
        private final ReentrantLock lock = new ReentrantLock();
        private int users;
    }
}
