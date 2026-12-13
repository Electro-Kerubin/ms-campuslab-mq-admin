# Matriz de funcionalidades — CampusLab

Sistematización del alcance del proyecto (Evaluación Parcial 3, indicador 9). El alcance sale de la sección 3 de `context/CONTEXT.md` (reservas, catálogo, notificaciones, reportería, auditoría) más los dos administradores de mensajería (RabbitMQ y Kafka), la seguridad y el frontend.

**Criterio.** *Implementada* = existe en el código, está conectada de punta a punta y tiene evidencia verificable (endpoint, prueba o archivo). *Parcial* = existe pero simula parte del trabajo o devuelve datos fijos. *No implementada* = no existe. Las parciales **no** cuentan como implementadas.

**Fecha de verificación:** 05-12-2026 · **Pruebas:** ver la sección «Resultado de pruebas» al final.

## Matriz

| # | Funcionalidad | Estado | Componente responsable | Evidencia |
|---|---|---|---|---|
| **Reservas** | | | | |
| 1 | Crear reserva | Implementada | `ms-campuslab-bookings`, vía BFF | `POST /api/bookings` · `BookingController`, `BookingService` |
| 2 | Consultar una reserva y listar reservas | Implementada | `ms-campuslab-bookings` | `GET /api/bookings`, `GET /api/bookings/{id}` |
| 3 | Cambio de estado con reglas (`SOLICITADA→APROBADA→EN_PREPARACION→EN_USO→DEVUELTA/CANCELADA`, sin saltos) | Implementada | `ms-campuslab-bookings` | `PUT /api/bookings/{id}/status` · mapa de transiciones en `BookingService` líneas 45-58 · pruebas del servicio |
| 4 | Aprobar, rechazar y cancelar una reserva | Implementada | `ms-campuslab-bff` | `POST /api/bookings/{id}/approve`, `/reject`, `DELETE /api/bookings/{id}` · `BookingApiController` |
| 5 | Publicar eventos de reserva en Kafka | Implementada | `ms-campuslab-bookings` | `BookingEventProducer` · `bookings.events` |
| 6 | Enviar comandos asíncronos a RabbitMQ | Implementada | `ms-campuslab-bookings` | `BookingCommandProducer` · topología en `RabbitTopologyConfig` |
| **Catálogo** | | | | |
| 7 | CRUD de laboratorios | Implementada | `ms-campuslab-catalog` | `/api/catalog/labs` (GET, GET id, POST, PUT, DELETE) · `LabController` |
| 8 | CRUD de equipos e insumos | Implementada | `ms-campuslab-catalog` | `/api/catalog/resources` · `ResourceController` |
| 9 | Ajuste de stock y descuento al aprobar la reserva | Implementada | `ms-campuslab-catalog` | `PUT /resources/{id}/stock`, `POST/DELETE /resources/{id}/booking-stock/{bookingId}` |
| 10 | Listado de categorías | Implementada | `ms-campuslab-catalog` | `GET /api/catalog/categories` |
| **Notificaciones** | | | | |
| 11 | Consumir comandos de email, preparación y voucher (por dominio, ACK manual) | Implementada | `ms-campuslab-notify` | `EmailConsumer`, `PrepTicketConsumer`, `VoucherConsumer` · `AbstractCommandConsumer` |
| 12 | Reintentos con backoff, idempotencia y DLQ | Implementada | `ms-campuslab-notify` | `ConsumerRetryConfig`, `ConsumerSupport`, colas `*.dlq` en `RabbitMQConfig` |
| 13 | Monitoreo de la DLQ y alerta en el frontend | Implementada | `ms-campuslab-notify`, BFF | `DlqMonitor`, `GET /api/notify/dlq` (`DlqStatusController`, `NotifyClient`) |
| 14 | Envío real del email al estudiante | **Parcial** | `ms-campuslab-notify` | `EmailNotificationService.send` solo registra en el log; no hay servidor de correo |
| 15 | Generación real del ticket de preparación y del voucher PDF | **Parcial** | `ms-campuslab-notify` | `PrepTicketService` y `PdfGeneratorService` solo registran en el log |
| **Reportería** | | | | |
| 16 | KPIs de reservas por hora | Implementada | `ms-campuslab-report` | `GET /api/report/kpis` |
| 17 | Recursos más usados y tiempo de ciclo | Implementada | `ms-campuslab-report` | `GET /api/report/top-resources`, `/cycle-time` |
| 18 | Consumo de eventos Kafka para los KPIs | Implementada | `ms-campuslab-report` | `BookingEventConsumer`, `AuditTimelineConsumer` |
| 19 | Uso por hora y estado de equipos para el dashboard | Implementada | `ms-campuslab-bff` | `GET /api/report/usage-by-hour`, `/equipment-status` · `ReportApiController` |
| **Auditoría** | | | | |
| 20 | Consumir eventos de reserva y persistirlos | Implementada | `ms-campuslab-audit` | `BookingEventConsumer` · migraciones Flyway V1-V3 |
| 21 | Consultar el timeline (solo lectura) | Implementada | `ms-campuslab-audit`, BFF | `GET /api/audit/events`, `/bookings/{id}/events` |
| 22 | Publicar el timeline en Kafka | Implementada | `ms-campuslab-audit` | `AuditTimelineProducer` · `audit.timeline` |
| **Administración de mensajería** | | | | |
| 23 | Administrar colas (listar, crear, consultar, modificar, vaciar, eliminar) | Implementada | `ms-campuslab-mq-admin` | `/api/mq/queues` · `QueueController`, `RabbitAdminService` · `ListAndUpdateControllerTest`, `QueueControllerTest` |
| 24 | Administrar exchanges (listar, consultar, crear, eliminar) | Implementada | `ms-campuslab-mq-admin` | `/api/mq/exchanges` · `ExchangeController`, `RabbitManagementClient` |
| 25 | Administrar bindings (crear y eliminar) | Implementada | `ms-campuslab-mq-admin` | `/api/mq/bindings` · `BindingController` |
| 26 | Validación de entrada y errores claros del administrador | Implementada | `ms-campuslab-mq-admin` | `RequestValidationTest` (36 casos), `GlobalExceptionHandler` |
| 27 | Administrar tópicos, grupos de consumo y clúster de Kafka | Implementada | `ms-campuslab-kafka-admin` | `/api/kafka/topics`, `/consumer-groups`, `/cluster` |
| **Seguridad** | | | | |
| 28 | Login con Microsoft Entra ID (MSAL), guards e interceptor | Implementada | Frontend | `msal-config.ts`, `msal-interceptor-config.ts`, `app.routes.ts` · `msal-*.spec.ts` |
| 29 | Validación del JWT y control por roles | Implementada | BFF y microservicios | `SecurityConfig` de cada servicio · `@PreAuthorize` · `AUTHORIZATION_GUIDE.md` |
| 30 | API Gateway con política de validación | Implementada | Azure APIM | `campuslab-infra/apim/` · `GUIA_APIM_CAMPUSLAB.md` |
| **Frontend** | | | | |
| 31 | Pantallas de dashboard, reservas, catálogo, reportes y auditoría conectadas al BFF | Implementada | `CampusLab---Frontend` | `app.routes.ts`, `data.service.ts` · 18 archivos `*.spec.ts` |
| **Endpoints de demostración del BFF** | | | | |
| 32 | Administración de usuarios, estadísticas y reinicio de base de datos | **Parcial** | `ms-campuslab-bff` | `AdminController` devuelve datos fijos (por ejemplo `usuarios_totales: 1250`); `/reset-database` no borra nada |
| 33 | Generación del reporte de auditoría | **Parcial** | `ms-campuslab-bff` | `AuditorController.generarReporte` devuelve un reporte fijo `REP-2024-001` |
| 34 | Consulta de cursos del estudiante | **Parcial** | `ms-campuslab-bff` | `EstudianteController` devuelve cursos fijos; no existe el dominio de cursos |

## Resumen

| Estado | Cantidad |
|---|---|
| Implementada | 29 |
| Parcial | 5 |
| No implementada | 0 |
| **Total del alcance** | **34** |

**Porcentaje implementado y operativo:** 29 ÷ 34 × 100 = **85,3%**.

> Las funcionalidades 14, 15, 32, 33 y 34 están en estado parcial y no cuentan. Pasarlas a implementadas llevaría el total sobre el 90% que pide el nivel «Muy buen desempeño» (se necesitan al menos 31 de 34).

## Resultado de pruebas

Ver `resultado-pruebas.md` en esta carpeta.
