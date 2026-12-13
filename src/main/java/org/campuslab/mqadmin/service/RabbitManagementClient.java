package org.campuslab.mqadmin.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import com.fasterxml.jackson.databind.JsonNode;
import org.campuslab.mqadmin.dto.BindingResponse;
import org.campuslab.mqadmin.dto.ExchangeSummary;
import org.campuslab.mqadmin.dto.ExchangeType;
import org.campuslab.mqadmin.dto.QueueSummary;
import org.campuslab.mqadmin.dto.QueueType;
import org.campuslab.mqadmin.exception.BrokerOperationException;
import org.campuslab.mqadmin.exception.BrokerUnavailableException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Lectura de la API HTTP de management de RabbitMQ (puerto 15672). Por AMQP no se pueden listar
 * colas ni exchanges ni leer su configuración; la API de management sí. Solo se usa para LEER:
 * toda escritura sigue pasando por AmqpAdmin en {@link RabbitAdminService}.
 */
@Component
public class RabbitManagementClient {

    private final RestClient client;
    private final String vhost;

    public RabbitManagementClient(
            RestClient.Builder builder,
            @Value("${campuslab.rabbitmq.management-url:http://localhost:15672}") String baseUrl,
            @Value("${spring.rabbitmq.username}") String username,
            @Value("${spring.rabbitmq.password}") String password,
            @Value("${spring.rabbitmq.virtual-host:/}") String vhost) {
        this.vhost = vhost;
        this.client = builder
                .baseUrl(baseUrl)
                .defaultHeaders(headers -> headers.setBasicAuth(username, password))
                .defaultHeader(HttpHeaders.ACCEPT, "application/json")
                .build();
    }

    public List<QueueSummary> queues() {
        return call(() -> {
            JsonNode body = client.get().uri("/api/queues/{vhost}", vhost).retrieve().body(JsonNode.class);
            List<QueueSummary> result = new ArrayList<>();
            if (body != null) {
                body.forEach(node -> result.add(toQueue(node)));
            }
            return result;
        });
    }

    /** Exchanges propios del usuario: se omiten el exchange por defecto ("") y los de fábrica (amq.*). */
    public List<ExchangeSummary> exchanges() {
        return call(() -> {
            JsonNode body = client.get().uri("/api/exchanges/{vhost}", vhost).retrieve().body(JsonNode.class);
            List<ExchangeSummary> result = new ArrayList<>();
            if (body != null) {
                body.forEach(node -> {
                    String name = node.path("name").asText("");
                    if (!name.isEmpty() && !name.startsWith("amq.")) {
                        toExchange(node).ifPresent(result::add);
                    }
                });
            }
            return result;
        });
    }

    /** Un exchange concreto (incluidos los amq.*); vacío si no existe. */
    public Optional<ExchangeSummary> exchange(String name) {
        return call(() -> {
            try {
                JsonNode body = client.get().uri("/api/exchanges/{vhost}/{name}", vhost, name)
                        .retrieve().body(JsonNode.class);
                return body == null ? Optional.<ExchangeSummary>empty() : toExchange(body);
            } catch (HttpClientErrorException ex) {
                if (ex.getStatusCode() == HttpStatus.NOT_FOUND) {
                    return Optional.<ExchangeSummary>empty();
                }
                throw ex;
            }
        });
    }

    /** Bindings de una cola, sin el implícito del exchange por defecto (que RabbitMQ crea solo). */
    public List<BindingResponse> queueBindings(String queue) {
        return call(() -> {
            JsonNode body = client.get().uri("/api/queues/{vhost}/{queue}/bindings", vhost, queue)
                    .retrieve().body(JsonNode.class);
            List<BindingResponse> result = new ArrayList<>();
            if (body != null) {
                body.forEach(node -> {
                    String source = node.path("source").asText("");
                    if (!source.isEmpty()) {
                        result.add(new BindingResponse(queue, source, node.path("routing_key").asText("")));
                    }
                });
            }
            return result;
        });
    }

    // ---------- Conversión ----------

    private static QueueSummary toQueue(JsonNode node) {
        JsonNode args = node.path("arguments");
        String declaredType = args.path("x-queue-type").asText(node.path("type").asText("classic"));
        return new QueueSummary(
                node.path("name").asText(),
                node.path("durable").asBoolean(),
                node.path("auto_delete").asBoolean(),
                "quorum".equalsIgnoreCase(declaredType) ? QueueType.QUORUM : QueueType.CLASSIC,
                intOrNull(args, "x-message-ttl"),
                intOrNull(args, "x-max-length"),
                textOrNull(args, "x-dead-letter-exchange"),
                textOrNull(args, "x-dead-letter-routing-key"),
                node.path("messages").asInt(0),
                node.path("consumers").asInt(0));
    }

    /** Vacío si el tipo no es de los cuatro estándar (por ejemplo, exchanges de plugins). */
    private static Optional<ExchangeSummary> toExchange(JsonNode node) {
        try {
            ExchangeType type = ExchangeType.valueOf(node.path("type").asText().toUpperCase());
            return Optional.of(new ExchangeSummary(node.path("name").asText(), type,
                    node.path("durable").asBoolean(), node.path("auto_delete").asBoolean()));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    private static Integer intOrNull(JsonNode args, String key) {
        return args.hasNonNull(key) ? args.get(key).asInt() : null;
    }

    private static String textOrNull(JsonNode args, String key) {
        return args.hasNonNull(key) ? args.get(key).asText() : null;
    }

    // ---------- Errores ----------

    private <T> T call(Supplier<T> operation) {
        try {
            return operation.get();
        } catch (ResourceAccessException ex) {
            throw new BrokerUnavailableException("No se pudo conectar con la API de management de RabbitMQ", ex);
        } catch (HttpClientErrorException ex) {
            HttpStatusCode status = ex.getStatusCode();
            if (status == HttpStatus.UNAUTHORIZED || status == HttpStatus.FORBIDDEN) {
                throw new BrokerUnavailableException(
                        "RabbitMQ rechazó las credenciales de la API de management", ex);
            }
            throw new BrokerOperationException("La API de management de RabbitMQ respondió " + status.value(), ex);
        } catch (RestClientException ex) {
            throw new BrokerOperationException("Falló la consulta a la API de management de RabbitMQ", ex);
        }
    }
}
