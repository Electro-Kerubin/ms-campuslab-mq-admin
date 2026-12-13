# Resultado de pruebas — 05-12-2026

Comando en cada servicio: `mvn -o test`. Todas las ejecuciones terminaron con éxito (código 0).

| Servicio | Pruebas | Fallos | Errores | Omitidas |
|---|---|---|---|---|
| `ms-campuslab-bookings` | 89 | 0 | 0 | 0 |
| `ms-campuslab-notify` | 57 | 0 | 0 | 0 |
| `ms-campuslab-catalog` | 43 | 0 | 0 | 0 |
| `ms-campuslab-report` | 46 | 0 | 0 | 0 |
| `ms-campuslab-audit` | 44 | 0 | 0 | 0 |
| `ms-campuslab-kafka-admin` | 79 | 0 | 0 | 1 |
| `ms-campuslab-bff` | 55 | 0 | 0 | 0 |
| `ms-campuslab-mq-admin` | 136 | 0 | 0 | 0 |
| **Total** | **549** | **0** | **0** | **1** |

**No ejecutado:** las pruebas del frontend (`npm run test:ci`, requieren Chrome headless) y las pruebas contra un RabbitMQ o Kafka reales (`RabbitAdminBrokerTest` se omite sin broker; la infraestructura de AWS está apagada).
