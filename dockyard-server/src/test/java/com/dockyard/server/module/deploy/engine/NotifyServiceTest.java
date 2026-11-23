package com.dockyard.server.module.deploy.engine;

import com.dockyard.server.module.deploy.notify.NotifyChannelFactory;
import com.dockyard.server.module.deploy.service.NotifyChannelManager;
import com.dockyard.server.module.service.repository.DeployServiceRepository;
import com.dockyard.server.domain.entity.DeployTask;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Notification delivery thread-pool tests: notifications must neither occupy the caller thread (the engine
 * thread) nor borrow ForkJoinPool.commonPool (a JVM-wide pool sized by CPU cores; blocking IO filling it
 * slows parallel streams and other async tasks); a saturated queue drops silently instead of throwing, so a
 * stuck downstream IM can never fail a deploy in reverse
 */
class NotifyServiceTest {

    /** Park a worker thread to build up the queue */
    private final CountDownLatch gate = new CountDownLatch(1);
    /** Thread name of the first notification task that actually starts executing */
    private final CountDownLatch workerStarted = new CountDownLatch(1);
    private final AtomicReference<String> workerThreadName = new AtomicReference<>();

    private DeployServiceRepository serviceRepository;
    private NotifyService notifyService;

    @BeforeEach
    void setUp() {
        serviceRepository = mock(DeployServiceRepository.class);
        notifyService = new NotifyService(serviceRepository,
                mock(NotifyChannelFactory.class), mock(NotifyChannelManager.class));
        notifyService.init();
    }

    @AfterEach
    void tearDown() {
        gate.countDown();
        notifyService.shutdown();
    }

    @Test
    void asyncNotifyRunsOnDedicatedPoolAndNeverBlocksCaller() throws Exception {
        blockRepository();
        String callerThread = Thread.currentThread().getName();

        notifyService.onTaskFailedAsync(task(1L), "boom");

        assertTrue(workerStarted.await(5, TimeUnit.SECONDS), "the notification task should be picked up by the dedicated pool");
        assertEquals(callerThread, Thread.currentThread().getName(), "the caller thread stays free");
        assertTrue(workerThreadName.get().startsWith("deploy-notify"),
                "notifications should run on the dedicated pool, actual thread=" + workerThreadName.get());
    }

    @Test
    void saturatedQueueShouldDropSilently() {
        blockRepository();

        // Queue capacity 200 with 2 worker threads: the excess should be dropped (internal warn) rather than throwing RejectedExecutionException
        for (int i = 1; i <= 260; i++) {
            notifyService.onTaskFailedAsync(task((long) i), "boom");
        }
    }

    /** Blocks selectById on the gate: an unresolvable service sends no notification; used only to park a worker thread and record its name */
    private void blockRepository() {
        when(serviceRepository.selectById(any())).thenAnswer(invocation -> {
            workerThreadName.compareAndSet(null, Thread.currentThread().getName());
            workerStarted.countDown();
            gate.await(5, TimeUnit.SECONDS);
            return null;
        });
    }

    private DeployTask task(Long id) {
        DeployTask task = new DeployTask();
        task.setId(id);
        task.setServiceId(id);
        return task;
    }
}
