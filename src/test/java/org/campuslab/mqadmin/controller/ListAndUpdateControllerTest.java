package org.campuslab.mqadmin.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.campuslab.mqadmin.dto.ExchangeSummary;
import org.campuslab.mqadmin.dto.ExchangeType;
import org.campuslab.mqadmin.dto.QueueResponse;
import org.campuslab.mqadmin.dto.QueueSummary;
import org.campuslab.mqadmin.dto.QueueType;
import org.campuslab.mqadmin.exception.BrokerUnavailableException;
import org.campuslab.mqadmin.exception.InvalidConfigurationException;
import org.campuslab.mqadmin.exception.ResourceConflictException;
import org.campuslab.mqadmin.exception.ResourceNotFoundException;
import org.campuslab.mqadmin.security.SecurityConfig;
import org.campuslab.mqadmin.service.RabbitAdminService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Listado de colas y exchanges, consulta de un exchange y modificación de una cola (capa web, servicio simulado). */
@WebMvcTest({QueueController.class, ExchangeController.class})
@Import({SecurityConfig.class, FakeJwtDecoderConfig.class})
class ListAndUpdateControllerTest {

    private static final String BODY = "{\"name\":\"q.cmd.email\",\"messageTtlMs\":60000}";

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private RabbitAdminService service;

    private static RequestPostProcessor admin() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    }

    // ---------- GET /api/mq/queues ----------

    @Test
    void listaLasColasConSuConfiguracionYEstado() throws Exception {
        when(service.listQueues()).thenReturn(List.of(
                new QueueSummary("q.cmd.email", true, false, QueueType.CLASSIC, 30000, 1000,
                        "cmd.dead.dlx", "email.dlq", 4, 1)));

        mockMvc.perform(get("/api/mq/queues").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("q.cmd.email"))
                .andExpect(jsonPath("$[0].type").value("CLASSIC"))
                .andExpect(jsonPath("$[0].deadLetterExchange").value("cmd.dead.dlx"))
                .andExpect(jsonPath("$[0].messageCount").value(4))
                .andExpect(jsonPath("$[0].consumerCount").value(1));
    }

    @Test
    void sinColasResponde200ConUnaListaVacia() throws Exception {
        when(service.listQueues()).thenReturn(List.of());

        mockMvc.perform(get("/api/mq/queues").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void sinTokenListarColasEsUn401YConUnRolSinPermisoUn403() throws Exception {
        mockMvc.perform(get("/api/mq/queues")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/mq/queues").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    void siLaApiDeManagementNoResponde503() throws Exception {
        when(service.listQueues()).thenThrow(new BrokerUnavailableException("RabbitMQ no responde", null));

        mockMvc.perform(get("/api/mq/queues").with(admin()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503));
    }

    // ---------- PUT /api/mq/queues/{name} ----------

    @Test
    void modificaUnaColaYResponde200ConLaNuevaConfiguracion() throws Exception {
        when(service.updateQueue(eq("q.cmd.email"), any())).thenReturn(
                new QueueResponse("q.cmd.email", true, false, QueueType.CLASSIC, 60000, null, null, null));

        mockMvc.perform(put("/api/mq/queues/q.cmd.email").with(admin())
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("q.cmd.email"))
                .andExpect(jsonPath("$.messageTtlMs").value(60000));
        verify(service).updateQueue(eq("q.cmd.email"), any());
    }

    @Test
    void modificarUnaColaInexistenteEsUn404() throws Exception {
        when(service.updateQueue(any(), any())).thenThrow(new ResourceNotFoundException("La cola 'q.cmd.email' no existe"));

        mockMvc.perform(put("/api/mq/queues/q.cmd.email").with(admin())
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isNotFound());
    }

    @Test
    void modificarUnaColaConMensajesOConsumidoresEsUn409() throws Exception {
        when(service.updateQueue(any(), any())).thenThrow(new ResourceConflictException("La cola tiene 3 mensajes"));

        mockMvc.perform(put("/api/mq/queues/q.cmd.email").with(admin())
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict());
    }

    @Test
    void unNombreDelCuerpoDistintoAlDeLaRutaEsUn422() throws Exception {
        when(service.updateQueue(any(), any())).thenThrow(new InvalidConfigurationException("El nombre no coincide"));

        mockMvc.perform(put("/api/mq/queues/q.otra").with(admin())
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void modificarConDatosInvalidosEsUn400QueNoLlegaAlServicio() throws Exception {
        mockMvc.perform(put("/api/mq/queues/q.cmd.email").with(admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"q.cmd.email\",\"messageTtlMs\":-5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.messageTtlMs").value("messageTtlMs debe ser mayor que 0"));
        verifyNoInteractions(service);
    }

    @Test
    void modificarUnaColaExigeElRolAdmin() throws Exception {
        mockMvc.perform(put("/api/mq/queues/q.cmd.email")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER")))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    // ---------- GET /api/mq/exchanges ----------

    @Test
    void listaLosExchanges() throws Exception {
        when(service.listExchanges()).thenReturn(List.of(
                new ExchangeSummary("cmd.direct", ExchangeType.DIRECT, true, false),
                new ExchangeSummary("cmd.topic", ExchangeType.TOPIC, true, false)));

        mockMvc.perform(get("/api/mq/exchanges").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[1].name").value("cmd.topic"))
                .andExpect(jsonPath("$[1].type").value("TOPIC"));
    }

    @Test
    void consultaUnExchangePorNombre() throws Exception {
        when(service.getExchange("cmd.direct")).thenReturn(new ExchangeSummary("cmd.direct", ExchangeType.DIRECT, true, false));

        mockMvc.perform(get("/api/mq/exchanges/cmd.direct").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("DIRECT"))
                .andExpect(jsonPath("$.durable").value(true));
    }

    @Test
    void consultarUnExchangeInexistenteEsUn404() throws Exception {
        when(service.getExchange("nada")).thenThrow(new ResourceNotFoundException("El exchange 'nada' no existe"));

        mockMvc.perform(get("/api/mq/exchanges/nada").with(admin()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("El exchange 'nada' no existe"));
    }

    @Test
    void unNombreDeExchangeConCaracteresNoPermitidosEsUn400() throws Exception {
        mockMvc.perform(get("/api/mq/exchanges/mal$nombre").with(admin()))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
}
