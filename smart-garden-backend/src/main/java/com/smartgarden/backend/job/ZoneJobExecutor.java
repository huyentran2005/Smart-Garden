package com.smartgarden.backend.job;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

@Component
public class ZoneJobExecutor {

    private static final Logger log = LoggerFactory.getLogger(ZoneJobExecutor.class);
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final Set<Task> pending = ConcurrentHashMap.newKeySet();

    public void submit(Long zoneId, Job job, Runnable action) {
        Task task = new Task(zoneId, job);
        if (!pending.add(task)) {
            return;
        }
        try {
            executor.execute(() -> {
                try {
                    action.run();
                } catch (RuntimeException e) {
                    log.warn("{} failed for zone {}", job, zoneId, e);
                } finally {
                    pending.remove(task);
                }
            });
        } catch (RejectedExecutionException e) {
            pending.remove(task);
            throw e;
        }
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    public enum Job { MONITOR, SCHEDULE }

    private record Task(Long zoneId, Job job) {}
}
