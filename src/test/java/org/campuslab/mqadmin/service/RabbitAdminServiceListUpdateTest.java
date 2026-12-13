package org.campuslab.mqadmin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.campuslab.mqadmin.dto.BindingResponse;
import org.campuslab.mqadmin.dto.ExchangeSummary;
import org.campuslab.mqadmin.dto.ExchangeType;
import org.campuslab.mqadmin.dto.QueueRequest;
import org.campuslab.mqadmin.dto.QueueResponse;
import org.campuslab.mqadmin.dto.QueueSummary;
import org.campuslab.mqadmin.dto.QueueType;
import org.campuslab.mqadmin.exception.InvalidConfigurationException;
import org.campuslab.mqadmin.exception.ResourceConflictException;
import org.campuslab.mqadmin.exception.ResourceNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueInformation;
import org.springframework.amqp.rabbit.core.ChannelCallback;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

/** Listado, consulta de exchanges y modificación de colas, con AmqpAdmin y la API de management simulados. */
class RabbitAdminServiceListUpdateTest {

    private final AmqpAdmin amqpAdmin = mock(AmqpAdmin.class);
    private final RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
    private final RabbitManagementClient management = mock(RabbitManagementClient.class);
    private RabbitAdminService service;

    @BeforeEach
    void setUp() {
        service = new RabbitAdminService(amqpAdmin, rabbitTemplate, management);
    }

    private static QueueRequest request(String name, Integer ttl, String dlx) {
        return new QueueRequest(name, null, null, null, ttl, null, dlx, null);
    }

    private void queueInfo(String name, int messages, int consumers) {
        when(amqpAdmin.getQueueInfo(name)).thenReturn(new QueueInformation(name, messages, consumers));
    }

    // ---------- Listados ----------

    @Test
    void listaLasColasDelBroker() {
        List<QueueSummary> queues = List.of(
                new QueueSummary("q.a", true, false, QueueType.QUORUM, null, null, null, null, 0, 2));
        when(management.queues()).thenReturn(queues);

        assertThat(service.listQueues()).isEqualTo(queues);
    }

    @Test
    void listaLosExchangesDelBroker() {
        List<ExchangeSummary> exchanges = List.of(new ExchangeSummary("cmd.direct", ExchangeType.DIRECT, true, false));
        when(management.exchanges()).thenReturn(exchanges);

        assertThat(service.listExchanges()).isEqualTo(exchanges);
    }

    @Test
    void consultaUnExchangeExistente() {
        ExchangeSummary exchange = new ExchangeSummary("cmd.topic", ExchangeType.TOPIC, true, false);
        when(management.exchange("cmd.topic")).thenReturn(Optional.of(exchange));

        assertThat(service.getExchange("cmd.topic")).isEqualTo(exchange);
    }

    @Test
    void consultarUnExchangeInexistenteLanzaNotFound() {
        when(management.exchange("nada")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getExchange("nada"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("El exchange 'nada' no existe");
    }

    // ---------- Modificar una cola ----------

    @Test
    void modificaUnaColaVaciaRecreandolaYConservandoSusBindings() {
        queueInfo("q.cmd.email", 0, 0);
        when(management.queueBindings("q.cmd.email")).thenReturn(List.of(
                new BindingResponse("q.cmd.email", "cmd.direct", "email.send"),
                new BindingResponse("q.cmd.email", "cmd.topic", "email.*")));

        QueueResponse updated = service.updateQueue("q.cmd.email", request("q.cmd.email", 60000, null));

        InOrder order = inOrder(amqpAdmin);
        order.verify(amqpAdmin).deleteQueue("q.cmd.email");
        ArgumentCaptor<Queue> queue = ArgumentCaptor.forClass(Queue.class);
        order.verify(amqpAdmin).declareQueue(queue.capture());
        assertThat(queue.getValue().getArguments()).containsEntry("x-message-ttl", 60000);

        ArgumentCaptor<Binding> bindings = ArgumentCaptor.forClass(Binding.class);
        verify(amqpAdmin, times(2)).declareBinding(bindings.capture());
        assertThat(bindings.getAllValues()).extracting(Binding::getExchange, Binding::getRoutingKey)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("cmd.direct", "email.send"),
                        org.assertj.core.groups.Tuple.tuple("cmd.topic", "email.*"));
        assertThat(updated.messageTtlMs()).isEqualTo(60000);
        assertThat(updated.name()).isEqualTo("q.cmd.email");
    }

    @Test
    void noModificaUnaColaConMensajes() {
        queueInfo("q.cmd.email", 5, 0);

        assertThatThrownBy(() -> service.updateQueue("q.cmd.email", request("q.cmd.email", 60000, null)))
                .isInstanceOf(ResourceConflictException.class)
                .hasMessageContaining("5 mensajes");
        verify(amqpAdmin, never()).deleteQueue(any());
        verify(amqpAdmin, never()).declareQueue(any());
    }

    @Test
    void noModificaUnaColaConConsumidores() {
        queueInfo("q.cmd.email", 0, 2);

        assertThatThrownBy(() -> service.updateQueue("q.cmd.email", request("q.cmd.email", 60000, null)))
                .isInstanceOf(ResourceConflictException.class)
                .hasMessageContaining("2 consumidores");
        verify(amqpAdmin, never()).deleteQueue(any());
    }

    @Test
    void modificarUnaColaInexistenteLanzaNotFound() {
        when(amqpAdmin.getQueueInfo("q.nada")).thenReturn(null);

        assertThatThrownBy(() -> service.updateQueue("q.nada", request("q.nada", null, null)))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(amqpAdmin, never()).deleteQueue(any());
    }

    @Test
    void rechazaUnNombreDeCuerpoDistintoAlDeLaRutaSinTocarElBroker() {
        assertThatThrownBy(() -> service.updateQueue("q.a", request("q.b", null, null)))
                .isInstanceOf(InvalidConfigurationException.class)
                .hasMessageContaining("no coincide");
        verify(amqpAdmin, never()).deleteQueue(any());
    }

    @Test
    void siElDeadLetterExchangeNoExisteNoEliminaLaCola() {
        queueInfo("q.cmd.email", 0, 0);
        when(rabbitTemplate.execute(any(ChannelCallback.class))).thenThrow(
                new org.springframework.amqp.AmqpIOException(new java.io.IOException(
                        new com.rabbitmq.client.ShutdownSignalException(false, false,
                                new com.rabbitmq.client.impl.AMQImpl.Channel.Close(404, "NOT_FOUND", 0, 0), null))));

        assertThatThrownBy(() -> service.updateQueue("q.cmd.email", request("q.cmd.email", null, "dlx.nada")))
                .isInstanceOf(InvalidConfigurationException.class)
                .hasMessageContaining("dlx.nada");
        verify(amqpAdmin, never()).deleteQueue(any());
        verify(management, never()).queueBindings(any());
    }
}
