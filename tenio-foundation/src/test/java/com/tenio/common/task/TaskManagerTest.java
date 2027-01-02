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

package com.tenio.common.task;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.common.task.implement.TaskManagerImpl;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.config.Configurator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Exercises task registration, cancellation, clearing and remaining time. */
@DisplayName("Unit Test Cases For Task Manager")
class TaskManagerTest {

    private final TaskManager taskManager;

    /** Initializes isolated task manager state for each test. */
    TaskManagerTest() {
        taskManager = TaskManagerImpl.newInstance();
    }

    /** Ensures every registered fixture is stopped even after a failed assertion. */
    @AfterEach
    void cleanup() {
        taskManager.clear();
    }

    @Test
    @DisplayName("Allow creating a new task")
    void createNewTaskShouldWork() {
        taskManager.create("test-task", new DefaultTask());

        assertTrue(taskManager.getRemainTime("test-task") > 0);
    }

    @Test
    @DisplayName("Allow killing a task")
    void killTaskShouldWork() {
        var task = new DefaultTask();
        taskManager.create("test-task", task);
        taskManager.kill("test-task");

        assertTrue(task.getScheduler().isCancelled());
        assertEquals(-1, taskManager.getRemainTime("test-task"));
    }

    @Test
    @DisplayName("Allow clearing all tasks")
    void clearAllTasksShouldWork() {
        var first = new DefaultTask();
        var second = new DefaultTask();
        taskManager.create("test-task-1", first);
        taskManager.create("test-task-2", second);
        taskManager.clear();

        assertTrue(first.getScheduler().isCancelled());
        assertTrue(second.getScheduler().isCancelled());

        assertEquals(-1, taskManager.getRemainTime("test-task-1"));
        assertEquals(-1, taskManager.getRemainTime("test-task-2"));
    }

    @Test
    @DisplayName("Starting a running task should not throw any exception")
    void startRunningTaskShouldNotThrowException() {
        var original = new DefaultTask();
        var duplicate = new DefaultTask();
        taskManager.create("test-task", original);
        var scheduler = original.getScheduler();
        try {
            taskManager.create("test-task", duplicate);
            assertSame(scheduler, original.getScheduler());
            assertNull(duplicate.getScheduler());
            assertTrue(taskManager.getRemainTime("test-task") > 0);
        } finally {
            duplicate.shutdown();
        }
    }

    @Test
    @DisplayName("Killing a task that does not exist should do nothing")
    void killNonExistentTaskShouldDoNothing() {
        assertDoesNotThrow(() -> taskManager.kill("nonExistent"));
        assertEquals(-1, taskManager.getRemainTime("nonExistent"));
    }

    @Test
    @DisplayName("Task operations should cover logging branches when logging is enabled")
    void taskOperationsWithLoggingEnabled() {
        Configurator.setAllLevels(LogManager.ROOT_LOGGER_NAME, Level.INFO);
        try {
            taskManager.create("t1", new DefaultTask());
            taskManager.kill("t1");
            taskManager.create("t2", new DefaultTask());
            taskManager.create("t2", new DefaultTask());
            taskManager.clear();
        } finally {
            Configurator.setAllLevels(LogManager.ROOT_LOGGER_NAME, Level.OFF);
        }
    }
}
