package de.progeek.kasper.notification

import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.task.TaskExecutor

fun interface OutboxDeliveryExecutor {
    fun execute(task: Runnable)
}

@Configuration(proxyBeanMethods = false)
class OutboxDeliveryConfig {

    @Bean
    fun outboxDeliveryExecutor(@Qualifier(APPLICATION_TASK_EXECUTOR) executor: TaskExecutor): OutboxDeliveryExecutor =
        OutboxDeliveryExecutor(executor::execute)

    private companion object {
        const val APPLICATION_TASK_EXECUTOR = "applicationTaskExecutor"
    }
}
