package org.campuslab.mqadmin.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** Una cola tal como la lista RabbitMQ: su configuración y su estado actual. */
@Schema(description = "Cola existente en el broker, con su configuración y estado")
public record QueueSummary(
        String name,
        boolean durable,
        boolean autoDelete,
        QueueType type,
        Integer messageTtlMs,
        Integer maxLength,
        String deadLetterExchange,
        String deadLetterRoutingKey,
        @Schema(description = "Mensajes pendientes") int messageCount,
        @Schema(description = "Consumidores conectados") int consumerCount
) {
}
