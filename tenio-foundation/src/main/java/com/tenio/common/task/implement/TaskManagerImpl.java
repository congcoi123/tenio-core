/*
The MIT License

Copyright (c) 2016-2027 kong <congcoi123@gmail.com>

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in
all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
THE SOFTWARE.
*/

package com.tenio.common.task.implement;

import com.tenio.common.exception.RunningScheduledTaskException;
import com.tenio.common.logger.SystemLogger;
import com.tenio.common.task.Task;
import com.tenio.common.task.TaskManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * This class uses Java scheduler ({@link ScheduledFuture}) to manage your
 * tasks. The scheduler is used to schedule a thread or task that executes at a
 * certain period of time or periodically at a fixed interval. It's useful when
 * you want to create a time counter before starting a match or send messages
 * periodically for one player.
 *
 * @see TaskManager
 */
public final class TaskManagerImpl extends SystemLogger implements TaskManager {

    /**
     * A list of tasks in the server.
     */
    private final Map<String, Registration> tasks;
    private final Object lifecycleLock;
    private final Map<String, Object> startingTasks;

    /** Maximum completed-task candidates examined on each new registration. */
    private static final int CLEANUP_BATCH = 16;

    /** Weakly consistent traversal, guarded by lifecycleLock; never used for application callbacks. */
    private Iterator<Map.Entry<String, Registration>> cleanupCursor;

    private TaskManagerImpl() {
        tasks = new ConcurrentHashMap<>();
        lifecycleLock = new Object();
        startingTasks = new HashMap<>();
        cleanupCursor = tasks.entrySet().iterator();
    }

    /**
     * Creates a new instance for task manager.
     *
     * @return an instance in {@link TaskManager} type
     */
    public static TaskManager newInstance() {
        return new TaskManagerImpl();
    }

    @Override
    public void create(String id, Task task) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(task, "task");

        retireCompleted();
        var registration = new Object();
        final Registration previous;
        synchronized (lifecycleLock) {
            if (startingTasks.containsKey(id) || isActive(tasks.get(id))) {
                if (isErrorEnabled()) {
                    error(new RunningScheduledTaskException(), "task id: ", id);
                }
                return;
            }
            previous = tasks.remove(id);
            startingTasks.put(id, registration);
        }

        ScheduledFuture<?> scheduler;
        boolean installed = false;
        boolean started = false;
        try {
            if (previous != null) {
                previous.task.shutdown();
            }
            started = true;
            task.run();
            scheduler = Objects.requireNonNull(task.getScheduler(),
                    "A task must expose its scheduler after run()");
            synchronized (lifecycleLock) {
                if (startingTasks.get(id) == registration) {
                    tasks.put(id, new Registration(task, scheduler));
                    installed = true;
                }
            }
        } catch (RuntimeException | Error failure) {
            try {
                if (started) {
                    task.shutdown();
                }
            } catch (RuntimeException | Error shutdownFailure) {
                if (shutdownFailure != failure) {
                    failure.addSuppressed(shutdownFailure);
                }
            }
            throw failure;
        } finally {
            synchronized (lifecycleLock) {
                startingTasks.remove(id, registration);
            }
        }
        if (!installed) {
            task.shutdown();
            return;
        }
        if (isInfoEnabled()) {
            info("RUN TASK", buildgen(id, " >Time left> ", scheduler.getDelay(TimeUnit.SECONDS), " seconds"));
        }
    }

    @Override
    public void kill(String id) {
        Objects.requireNonNull(id, "id");
        final Registration registration;
        synchronized (lifecycleLock) {
            startingTasks.remove(id);
            registration = tasks.remove(id);
        }
        if (registration != null) {
            registration.task.shutdown();
            if (isInfoEnabled()) {
                info("KILLED TASK", id);
            }
        }
    }

    @Override
    public void clear() {
        final Map<String, Registration> tasksToStop;
        synchronized (lifecycleLock) {
            startingTasks.clear();
            tasksToStop = new HashMap<>(tasks);
            tasks.clear();
            cleanupCursor = tasks.entrySet().iterator();
        }
        Throwable failure = null;
        for (var entry : tasksToStop.entrySet()) {
            try {
                entry.getValue().task.shutdown();
                if (isInfoEnabled()) {
                    info("KILLED TASK", entry.getKey());
                }
            } catch (RuntimeException | Error cause) {
                if (failure == null) {
                    failure = cause;
                } else if (failure != cause) {
                    failure.addSuppressed(cause);
                }
            }
        }
        if (failure instanceof RuntimeException exception) {
            throw exception;
        }
        if (failure instanceof Error error) {
            throw error;
        }
    }

    @Override
    public int getRemainTime(String id) {
        Objects.requireNonNull(id, "id");
        var registration = tasks.get(id);
        if (registration == null) {
            return -1;
        }
        if (registration.scheduler.isDone()) {
            if (tasks.remove(id, registration)) {
                registration.task.shutdown();
            }
            return -1;
        }
        long seconds = registration.scheduler.getDelay(TimeUnit.SECONDS);
        return (int) Math.clamp(seconds, Integer.MIN_VALUE, Integer.MAX_VALUE);
    }

    /**
     * Retire a bounded batch of completed entries on each create, without a background
     * thread or repeated full scans. Exact removal is the sole cleanup authority.
     */
    private void retireCompleted() {
        ArrayList<Registration> completed = null;
        synchronized (lifecycleLock) {
            if (!cleanupCursor.hasNext()) {
                cleanupCursor = tasks.entrySet().iterator();
            }
            for (int i = 0; i < CLEANUP_BATCH && cleanupCursor.hasNext(); i++) {
                var entry = cleanupCursor.next();
                var registration = entry.getValue();
                if (registration.scheduler.isDone() && tasks.remove(entry.getKey(), registration)) {
                    if (completed == null) {
                        completed = new ArrayList<>();
                    }
                    completed.add(registration);
                }
            }
        }
        if (completed == null) {
            return;
        }
        for (var registration : completed) {
            try {
                registration.task.shutdown();
            } catch (RuntimeException failure) {
                // A failed cleanup must not prevent retirement of unrelated registrations.
                if (isErrorEnabled()) {
                    error(failure, "Completed task cleanup failed");
                }
            }
        }
    }

    private static boolean isActive(Registration registration) {
        return registration != null && !registration.scheduler.isDone();
    }

    /**
     * Identity-owned registration. Never use user-defined Task or Future equality
     * to decide which lifetime a concurrent cleanup may retire.
     */
    private static final class Registration {

        private final Task task;
        private final ScheduledFuture<?> scheduler;

        private Registration(Task task, ScheduledFuture<?> scheduler) {
            this.task = task;
            this.scheduler = scheduler;
        }
    }
}
