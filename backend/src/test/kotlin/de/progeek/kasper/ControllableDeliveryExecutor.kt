package de.progeek.kasper

import de.progeek.kasper.notification.OutboxDeliveryExecutor
import java.util.concurrent.CopyOnWriteArrayList

class ControllableDeliveryExecutor : OutboxDeliveryExecutor {

    private val deferred = CopyOnWriteArrayList<Runnable>()

    @Volatile
    var deferring = false

    override fun execute(task: Runnable) {
        if (deferring) deferred.add(task) else task.run()
    }

    fun pendingTasks(): Int = deferred.size

    fun runDeferred(): Int {
        val tasks = deferred.toList()
        deferred.removeAll(tasks.toSet())
        tasks.forEach { it.run() }
        return tasks.size
    }

    fun reset() {
        deferring = false
        deferred.clear()
    }
}
