package org.campuslab.mqadmin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.util.List;

import org.campuslab.mqadmin.dto.BindingResponse;
import org.campuslab.mqadmin.dto.ExchangeSummary;
import org.campuslab.mqadmin.dto.ExchangeType;
import org.campuslab.mqadmin.dto.QueueSummary;
import org.campuslab.mqadmin.dto.QueueType;
import org.campuslab.mqadmin.exception.BrokerOperationException;
import org.campuslab.mqadmin.exception.BrokerUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Traducción de las respuestas JSON de la API de management de RabbitMQ (servidor HTTP simulado). */
class RabbitManagementClientTest {

    private static final String BASE = "http://rabbit:15672";

    private MockRestServiceServer server;
    private RabbitManagementClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new RabbitManagementClient(builder, BASE, "campuslab", "secreto", "/");
    }

    @Test
    void traduceLasColasConSusArgumentosYContadores() {
        server.expect(requestTo(BASE + "/api/queues/%2F"))
                .andExpect(header("Authorization", "Basic Y2FtcHVzbGFiOnNlY3JldG8="))
                .andRespond(withSuccess("""
                        [{"name":"q.cmd.email","durable":true,"auto_delete":false,"messages":4,"consumers":1,
                          "arguments":{"x-message-ttl":30000,"x-max-length":1000,
                                       "x-dead-letter-exchange":"cmd.dead.dlx","x-dead-letter-routing-key":"email.dlq"}},
                         {"name":"q.ha","durable":true,"auto_delete":false,"messages":0,"consumers":0,
                          "arguments":{"x-queue-type":"quorum"}}]""", MediaType.APPLICATION_JSON));

        List<QueueSummary> queues = client.queues();

        assertThat(queues).containsExactly(
                new QueueSummary("q.cmd.email", true, false, QueueType.CLASSIC, 30000, 1000,
                        "cmd.dead.dlx", "email.dlq", 4, 1),
                new QueueSummary("q.ha", true, false, QueueType.QUORUM, null, null, null, null, 0, 0));
        server.verify();
    }

    @Test
    void listaSoloLosExchangesPropiosYDeTiposEstandar() {
        server.expect(requestTo(BASE + "/api/exchanges/%2F"))
                .andRespond(withSuccess("""
                        [{"name":"","type":"direct","durable":true,"auto_delete":false},
                         {"name":"amq.direct","type":"direct","durable":true,"auto_delete":false},
                         {"name":"cmd.direct","type":"direct","durable":true,"auto_delete":false},
                         {"name":"cmd.topic","type":"topic","durable":true,"auto_delete":false},
                         {"name":"x.hash","type":"x-consistent-hash","durable":true,"auto_delete":false}]""",
                        MediaType.APPLICATION_JSON));

        assertThat(client.exchanges()).containsExactly(
                new ExchangeSummary("cmd.direct", ExchangeType.DIRECT, true, false),
                new ExchangeSummary("cmd.topic", ExchangeType.TOPIC, true, false));
    }

    @Test
    void consultaUnExchangeYDevuelveVacioSiNoExiste() {
        server.expect(requestTo(BASE + "/api/exchanges/%2F/cmd.direct"))
                .andRespond(withSuccess("{\"name\":\"cmd.direct\",\"type\":\"direct\",\"durable\":true,\"auto_delete\":false}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/api/exchanges/%2F/nada"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.exchange("cmd.direct")).contains(new ExchangeSummary("cmd.direct", ExchangeType.DIRECT, true, false));
        assertThat(client.exchange("nada")).isEmpty();
    }

    @Test
    void losBindingsOmitenElDelExchangePorDefecto() {
        server.expect(requestTo(BASE + "/api/queues/%2F/q.cmd.email/bindings"))
                .andRespond(withSuccess("""
                        [{"source":"","destination":"q.cmd.email","routing_key":"q.cmd.email","destination_type":"queue"},
                         {"source":"cmd.direct","destination":"q.cmd.email","routing_key":"email.send","destination_type":"queue"}]""",
                        MediaType.APPLICATION_JSON));

        assertThat(client.queueBindings("q.cmd.email"))
                .containsExactly(new BindingResponse("q.cmd.email", "cmd.direct", "email.send"));
    }

    @Test
    void credencialesRechazadasSeTraducenA503() {
        server.expect(requestTo(BASE + "/api/queues/%2F")).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThatThrownBy(() -> client.queues())
                .isInstanceOf(BrokerUnavailableException.class)
                .hasMessageContaining("credenciales");
    }

    @Test
    void unaRespuesta500DelBrokerSeTraduceA502() {
        server.expect(requestTo(BASE + "/api/queues/%2F")).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatThrownBy(() -> client.queues()).isInstanceOf(BrokerOperationException.class);
    }

    @Test
    void sinConexionConElBrokerSeTraduceA503() {
        server.expect(requestTo(BASE + "/api/queues/%2F")).andRespond(request -> {
            throw new IOException("Connection refused");
        });

        assertThatThrownBy(() -> client.queues()).isInstanceOf(BrokerUnavailableException.class);
    }
}
