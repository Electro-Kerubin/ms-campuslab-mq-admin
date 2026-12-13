# ms-campuslab-mq-admin

Microservicio **administrador de RabbitMQ** de CampusLab. Expone una API REST para crear, consultar y eliminar **colas, exchanges y bindings** sin entrar a la Management UI. No consume ni publica mensajes de negocio.

- Spring Boot 3.3.3 · Java 21 · Spring AMQP (`AmqpAdmin`)
- Seguridad: JWT de Azure AD, **solo rol `ADMIN`** (igual que `bookings` y `catalog`)
- Documentación interactiva: **http://localhost:8085/swagger-ui.html** (OpenAPI en `/v3/api-docs`)

## Estructura

```
controller/   QueueController · ExchangeController · BindingController   (REST, no conocen RabbitMQ)
service/      RabbitAdminService                                        (único que usa AmqpAdmin)
              BrokerErrorTranslator                                     (errores AMQP -> excepciones de dominio)
dto/          QueueRequest · ExchangeRequest · BindingRequest · *Response (validación con Bean Validation)
exception/    ResourceNotFound · ResourceConflict · InvalidConfiguration · BrokerUnavailable · BrokerOperation
              GlobalExceptionHandler                                    (formato de error único)
security/     SecurityConfig                                            (JWT + roles)
```

## Endpoints

Base: `/api/mq` · todos requieren `Authorization: Bearer <JWT>` con el rol `ADMIN`.

| Verbo | Ruta | Qué hace | Éxito | Errores |
|---|---|---|---|---|
| `GET` | `/queues` | Lista las colas con su configuración (tipo, TTL, dead letter...) y estado | `200` | `503` |
| `POST` | `/queues` | Crea una cola | `201` + `Location` | `400` datos inválidos · `409` ya existe · `422` DLX inexistente |
| `PUT` | `/queues/{name}` | Reemplaza la configuración de la cola (la recrea conservando sus bindings; solo si está vacía y sin consumidores) | `200` | `400` · `404` · `409` tiene mensajes o consumidores · `422` nombre del cuerpo distinto al de la ruta o DLX inexistente |
| `GET` | `/queues/{name}` | Mensajes pendientes y consumidores | `200` | `404` |
| `DELETE` | `/queues/{name}` | Elimina la cola | `204` | `404` |
| `DELETE` | `/queues/{name}/messages` | Vacía la cola sin eliminarla | `200` (`purgedMessages`) | `404` |
| `GET` | `/exchanges` | Lista los exchanges propios (sin el por defecto ni los `amq.*`) | `200` | `503` |
| `GET` | `/exchanges/{name}` | Tipo y opciones de un exchange | `200` | `400` · `404` |
| `POST` | `/exchanges` | Crea un exchange (`DIRECT`, `TOPIC`, `FANOUT`, `HEADERS`) | `201` + `Location` | `400` · `409` |
| `DELETE` | `/exchanges/{name}` | Elimina el exchange (no los `amq.*`) | `204` | `400` · `404` |
| `POST` | `/bindings` | Enlaza cola ↔ exchange con una routing key (idempotente) | `201` | `400` · `404` cola/exchange inexistente |
| `DELETE` | `/bindings?queue=&exchange=&routingKey=` | Elimina el binding (idempotente: si ya no existe, también `204`) | `204` | `400` · `404` cola/exchange inexistente |

Sin token `401`; con token sin rol `ADMIN` `403`; RabbitMQ caído `503`. Errores del cliente que detecta Spring: tipo de contenido que no es JSON `415`, verbo no permitido `405`, ruta inexistente `404` (nunca un `500`).

> Por AMQP RabbitMQ **no permite listar** colas ni exchanges ni leer su configuración, así que los `GET` de listado y de exchange usan la **API HTTP de management** (`:15672`, mismas credenciales; `RabbitManagementClient`, solo lectura). Toda escritura sigue pasando por AMQP en `RabbitAdminService`.
>
> `PUT` no existe para exchanges ni bindings: el tipo de un exchange no se puede cambiar y un binding no tiene atributos que modificar (se elimina y se crea otro). Para una cola, RabbitMQ tampoco permite cambiar los argumentos de una ya declarada, por eso el `PUT` la recrea; se rechaza con `409` si tiene mensajes o consumidores, para no perder datos.

### Ejemplos

```bash
TOKEN=<JWT con rol ADMIN>
H="Authorization: Bearer $TOKEN"

# Crear la cola principal con TTL y dead letter (el exchange de DLX debe existir antes)
curl -X POST localhost:8085/api/mq/exchanges -H "$H" -H 'Content-Type: application/json' \
     -d '{"name":"cmd.dead.dlx","type":"DIRECT"}'
curl -X POST localhost:8085/api/mq/queues -H "$H" -H 'Content-Type: application/json' \
     -d '{"name":"q.cmd.email","messageTtlMs":30000,"maxLength":1000,
          "deadLetterExchange":"cmd.dead.dlx","deadLetterRoutingKey":"email.dlq"}'

# Enlazarla, consultarla y vaciarla
curl -X POST localhost:8085/api/mq/bindings -H "$H" -H 'Content-Type: application/json' \
     -d '{"queue":"q.cmd.email","exchange":"cmd.direct","routingKey":"email.send"}'
curl localhost:8085/api/mq/queues/q.cmd.email -H "$H"
curl -X DELETE localhost:8085/api/mq/queues/q.cmd.email/messages -H "$H"

# Desenlazar y eliminar
curl -X DELETE "localhost:8085/api/mq/bindings?queue=q.cmd.email&exchange=cmd.direct&routingKey=email.send" -H "$H"
curl -X DELETE localhost:8085/api/mq/queues/q.cmd.email -H "$H"
```

## Exchanges `direct` y `topic`: cuándo se usa cada uno

CampusLab usa los dos tipos, cada uno para lo que mejor resuelve:

| | `cmd.direct` (DIRECT) | `cmd.topic` (TOPIC) |
|---|---|---|
| Regla de enrutamiento | La routing key del mensaje debe ser **igual** a la del binding | La routing key se compara con un **patrón**: `*` = exactamente una palabra, `#` = cero o más |
| Caso de uso en CampusLab | **Comandos punto a punto**: un solo destino por mensaje | **Familias de mensajes con subtipos**, que pueden interesar a más de una cola |
| Quién publica | `ms-campuslab-bookings`: email y preparación | `ms-campuslab-bookings`: voucher |
| Rutas | `email.send` → `q.cmd.email` · `prep.ticket` → `q.cmd.prep` · `voucher.gen` → `q.cmd.voucher` | `voucher.*` → `q.cmd.voucher` · `prep.#` → `q.cmd.prep` · `email.*` → `q.cmd.email` |

**Ejemplo real (voucher).** Al pasar una reserva a *EN USO* se publica `voucher.retiro` y al devolverla `voucher.devolucion`, ambas al exchange `cmd.topic`.
La cola `q.cmd.voucher`, enlazada con `voucher.*`, recibe las dos y notify genera el PDF correspondiente. Si además alguien necesita guardar
solo las actas, se crea otra cola enlazada **únicamente** a `voucher.devolucion`: la misma publicación llega a las dos colas y el `voucher.retiro` solo a la primera.
Con un exchange `direct` habría que publicar el mensaje dos veces.

Todo se arma con esta API, sin tocar el código de bookings:

```bash
curl -X POST localhost:8085/api/mq/queues   -H "$H" -H 'Content-Type: application/json' -d '{"name":"q.actas.archivo"}'
curl -X POST localhost:8085/api/mq/bindings -H "$H" -H 'Content-Type: application/json'      -d '{"queue":"q.actas.archivo","exchange":"cmd.topic","routingKey":"voucher.devolucion"}'
```

Cómo se comporta cada patrón (comprobado contra el clúster de AWS):

| Exchange | Routing key publicada | ¿Se enruta? | Por qué |
|---|---|---|---|
| direct | `email.send` | sí | clave exacta |
| direct | `email.otra` | **no** | direct no admite patrones |
| topic | `prep.ticket` · `prep.sala.urgente` | sí | `prep.#` cubre una o varias palabras |
| topic | `voucher.retiro` | sí, a `voucher.*` | `*` = una palabra |
| topic | `voucher.devolucion` | sí, a **dos** colas | `voucher.*` y `voucher.devolucion` coinciden |
| topic | `voucher.a.b` | **no** | `*` no cubre dos palabras |

## Validación de la entrada

Nada llega al broker sin pasar por estas reglas (respuesta `400` con el detalle por campo):

| Campo | Regla |
|---|---|
| `name` (cola/exchange) | Obligatorio, ≤ 255, solo letras, números y `. _ : -`, empieza con letra o número, **no** puede usar el prefijo reservado `amq.` |
| `messageTtlMs`, `maxLength` | Si se envían, mayores que 0 |
| `deadLetterExchange` | Solo caracteres válidos, y **debe existir** (si no, `422`) |
| `deadLetterRoutingKey` | Solo se acepta junto con `deadLetterExchange` |
| `type` (cola) | `CLASSIC` (por defecto) o `QUORUM`; una `QUORUM` debe ser durable y no `autoDelete` |
| `type` (exchange) | Obligatorio: `DIRECT`, `TOPIC`, `FANOUT` o `HEADERS` |
| `queue`, `exchange` (binding) | Obligatorios; la routing key admite `*` y `#` y puede ir vacía (fanout) |

Valores por defecto seguros: cola durable, sin `autoDelete`, clásica, sin TTL ni tope.

Formato de error (igual al del resto de los microservicios):

```json
{ "timestamp": "2026-10-18T20:00:00", "status": 400, "message": "La petición tiene datos inválidos",
  "errors": { "name": "El nombre de la cola es obligatorio" } }
```

## Ejecutar

Requiere un RabbitMQ accesible (`campuslab-infra/mq`: `docker compose up -d`).

```bash
mvn spring-boot:run
```

| Variable | Por defecto | Uso |
|---|---|---|
| `RABBITMQ_HOST` / `RABBITMQ_PORT` | `localhost` / `5672` | Broker |
| `RABBITMQ_USER` / `RABBITMQ_PASS` | `campuslab` / `campuslab` | Credenciales (AMQP y management) |
| `RABBITMQ_MGMT_URL` | `http://localhost:15672` | API de management, para los listados |
| `RABBITMQ_VHOST` | `/` | Virtual host |
| `SPRING_RABBITMQ_ADDRESSES` | — | Clúster: `localhost:5672,localhost:5673` (reemplaza host/port) |
| `TENANT_ID` | `changeme` | Tenant de Azure AD que emite el JWT |
| `SERVER_PORT` | `8085` | Puerto HTTP |

Docker: `docker build -t ms-campuslab-mq-admin .` y `docker run -p 8085:8085 -e RABBITMQ_HOST=<host> ms-campuslab-mq-admin`.

## Tests

```bash
mvn test
```

Los tests unitarios y de capa web no necesitan broker. `RabbitAdminBrokerTest` prueba la API contra un RabbitMQ real y se omite solo si no hay uno en `localhost:5672` (`docker compose up -d` en `campuslab-infra/mq`).
# ms-campuslab-mq-admin

## Documentación de la entrega

- [Matriz de funcionalidades](docs/matriz-funcionalidades.md): estado, componente y evidencia de cada funcionalidad del proyecto.
- [Resultado de pruebas](docs/resultado-pruebas.md)
