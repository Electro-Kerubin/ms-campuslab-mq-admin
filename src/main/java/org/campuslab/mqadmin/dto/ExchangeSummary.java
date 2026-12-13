package org.campuslab.mqadmin.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** Un exchange existente en el broker. */
@Schema(description = "Exchange existente en el broker")
public record ExchangeSummary(String name, ExchangeType type, boolean durable, boolean autoDelete) {
}
