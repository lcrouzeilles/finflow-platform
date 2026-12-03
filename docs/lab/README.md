# FinFlow Lab: guía de ejercicios

FinFlow es un sistema de pagos que ya implementa los patrones de la
[Guía visual de sistemas fintech](https://claude.ai/artifact/HF1b4Jw2pa8ykzj8WnMS53).
Con el laboratorio los podés romper uno por uno, en un entorno parecido al de
producción, y ver qué pasa en el resto del sistema.

Cada caso de la guía se divide en **breakpoints**. Un breakpoint es un punto
concreto del flujo que se puede cambiar del comportamiento de producción a la
variante rota que describe la guía. Los breakpoints son independientes y se
pueden combinar. Todo lo apagado es el código de producción: el lab nunca
"simula" el arreglo, usa el real.

## Levantarlo

```bash
lab/lab.sh up          # Docker Compose: el stack + Stripe y banco simulados + Toxiproxy + exporters + Loki
lab/lab.sh status      # contenedores, breakpoints activos y URLs
lab/lab.sh reset       # todo vuelve a producción (breakpoints y fallas de red); los datos quedan
lab/lab.sh down        # apagar (lab/lab.sh wipe también borra los datos)

TARGET=k8s lab/lab.sh up   # lo mismo en el clúster local (OVERLAY=lab k8s/deploy.sh)
```

| Qué | Compose | Kubernetes |
|---|---|---|
| Consola del lab | http://localhost:8090 | http://localhost:8190 |
| Grafana | http://localhost:3000 (carpeta **FinFlow Lab**) | `kubectl -n finflow port-forward svc/grafana 3000:3000` |
| API (gateway) | http://localhost:8080 | http://localhost:8180 |
| Toxiproxy | http://localhost:8474/proxies | dentro del clúster |

**Memoria.** El lab completo son unos 20 contenedores. En Windows, la VM de
Docker Desktop necesita al menos 12 GB (`memory=` en `~/.wslconfig`). Con
8 GB, y Ollama corriendo al lado, se quedó sin memoria y el engine se trabó.

## Cómo se hace un ejercicio

1. **Tráfico de fondo.** En la consola, *Iniciar tráfico* con 10–20 req/s.
   Mezcla transferencias, retiros, depósitos, transferencias externas,
   lecturas y reintentos, así el efecto de cada breakpoint se ve en vivo.
2. **Línea base.** En *Daño medido*, *Dar por visto el daño actual*. El daño
   queda en los datos aunque apagues el breakpoint, así que cada ejercicio
   arranca desde cero.
3. **Romper.** Cargá el preset del caso, o prendé breakpoints sueltos desde la
   consola o desde el dashboard **FinFlow Lab - control** de Grafana. Cada
   cambio queda como anotación en todos los gráficos.
4. **Observar.** Abrí el dashboard del caso (**FinFlow Lab - case N**) y
   corré el escenario guiado desde la página del caso. Los checks del
   escenario describen el comportamiento correcto: si fallan, es el daño del
   caso (DAMAGED), no un error del escenario.
5. **Arreglar.** *Reset* y volvé a correr el escenario: con el código de
   producción da CORRECT.

Desde la terminal:

```bash
lab/run-scenario.sh case5-concurrent-withdrawals case-5-lost-update   # roto
lab/run-scenario.sh case5-concurrent-withdrawals reset                # arreglado
```

## Los diez casos

| Caso | Breakpoints | Preset roto | Escenario | Daño medido | Arreglo de producción |
|---|---|---|---|---|---|
| **1. Mensajes perdidos** | `outbox.bypass`, `dualwrite.crash-pct`, `crash.next-commit`, `relay.paused` | `case-1-dual-write`, `case-1-relay-paused` | `case1-lost-events`, `case1-crash-after-commit` | `lost_events` | Outbox transaccional y relay con reintentos |
| **2. Mensajes duplicados** | `consumer.no-dedup`, `consumer.crash-before-ack`, `consumer.no-dlq` | `case-2-duplicates`, `case-2-poison-blocks` | `case2-redelivery`, `case2-poison-message` | `duplicate_payouts` | Consumidor idempotente (ids procesados y clave estable al banco) y dead letter topic |
| **3. Sagas** | `saga.no-compensation`, `saga.compensation-not-idempotent`, `saga.crash-after-refund` | `case-3-no-compensation`, `case-3-double-refund` | `case3-saga` | `stuck_debits`, `unrefunded_failures`, `double_refunds` | Saga orquestada y persistida; compensación atómica con su cambio de estado; timeout que reenvía el pago |
| **4. Idempotencia en la API** | `api.idempotency-off`, `api.response-delay-ms` | `case-4-no-idempotency` | `case4-retry-after-timeout`, `case4-double-click` | `duplicate_operations` | Idempotency-Key con respuesta guardada, 409 en curso y 422 con otro cuerpo |
| **5. Concurrencia** | `withdraw.lock-strategy`, `transfer.unordered-locks`, `concurrency.race-delay-ms` | `case-5-lost-update`, `case-5-deadlock` | `case5-concurrent-withdrawals`, `case5-crossed-transfers` | `negative_balances`, `balance_drift` | `SELECT ... FOR UPDATE` (alternativas: UPDATE condicional, versión optimista); locks en orden fijo |
| **6. Ledger** | `ledger.skip-entries`, `ledger.admin-direct-adjust` | `case-6-mutable-balance` | `case6-explain-balance`, `case6-manual-correction` | `ledger_discrepancies`, `unbalanced_journals` | Doble entrada, ajustes como asientos con autor y motivo, conciliación con alerta |
| **7. Resiliencia** | `db.latency-ms`, `redis.latency-ms`, `stripe.latency-ms`, `bank.latency-ms`, `stripe.call-inside-tx`, `stripe.no-circuit-breaker` | `case-7-cascade` | `case7-slow-dependency` | `connection_pool_waits` | Timeouts, retry con backoff, circuit breaker, y nunca esperar a un tercero con una conexión tomada |
| **8. Webhooks** | `webhook.no-signature`, `webhook.no-inbox`, `webhook.last-write-wins` | `case-8-trusting-webhooks` | `case8-bank-notifications` | `forged_webhooks_accepted`, `status_regressions` | Firma HMAC con ventana de tiempo, inbox por event id y máquina de estados que solo avanza |
| **9. Performance** | `movements.pagination`, `movements.n-plus-1`, `movements.index-dropped`, `movements.cache-off` | `case-9-slow-listing` | `case9-deep-pages` | `slow_movement_pages` | Paginación keyset sobre un índice compuesto, sin N+1 y con la primera página en caché |
| **10. Observabilidad** | `trace.drop-propagation`, `logs.no-correlation` | `case-10-blind` | `case10-find-the-transfer` | `untraced_publications` | traceparent y correlation id que viajan por el outbox, Kafka y los pasos de la saga; trace etiquetado con el id del movimiento; alertas |

Los breakpoints de latencia (`*.latency-ms`) son latencia real de red: la
consola los convierte en toxics de Toxiproxy entre el servicio y su
dependencia.

## Combinaciones que vale la pena probar

- **`stripe.latency-ms=8000` + `stripe.call-inside-tx`** con tráfico de fondo.
  En el dashboard del caso 7 se ve el pool de Hikari agotado y cómo las
  transferencias, que nunca llaman a Stripe, también se frenan.
- **`crash.next-commit` con y sin `outbox.bypass`.** El proceso muere de
  verdad y Docker o Kubernetes lo reinician. Con outbox el evento llega
  después del reinicio; con dual write se pierde.
- **`saga.crash-after-refund` solo (`case-3-crash-but-atomic`) contra `case-3-double-refund`.**
  La misma caída, con y sin compensación atómica.
- **`consumer.no-dlq`** y una transferencia a una cuenta `POISON-…`. El lag de
  Kafka crece y nada detrás de ese mensaje avanza.
- **`trace.drop-propagation`** y después el dashboard **transfer finder** con
  el id de una transferencia externa. Fijate dónde se corta el trace.

## Seguridad

Todo el código roto vive en `com.finflow.transaction_service.lab`:
- existe solo con el perfil `lab` y `finflow.lab.enabled=true`;
- el servicio no arranca si la propiedad aparece sin el perfil, o si el perfil
  convive con `prod`;
- CI falla si el perfil se activa fuera de `docker-compose.lab.yml` o
  `k8s/overlays/lab`;
- un test de ArchUnit falla si el código de producción depende del paquete
  `lab`;
- la API `/lab/**` exige el rol `LAB_ADMIN`.

## Si algo no anda

| Síntoma | Causa y solución |
|---|---|
| La consola da 401 o 403 contra `/lab` o `/admin` | El realm de Keycloak se importó antes del lab. `lab/lab.sh up` crea el rol, el cliente y el usuario `lab-admin`; si no, `docker exec -i finflow-keycloak bash -s < lab/keycloak-lab-users.sh`. |
| Un breakpoint de latencia no hace efecto | Toxiproxy no cargó un proxy nuevo. `docker restart finflow-toxiproxy` (`lab/lab.sh up` ya lo hace). |
| Los invariantes no vuelven a 0 al apagar el breakpoint | El daño queda en los datos. *Dar por visto el daño actual*, o `lab/lab.sh wipe`. |
| Docker Desktop queda en "Starting the Docker Engine…" | La VM de WSL se quedó sin memoria. Cerrá Docker Desktop, reiniciá Windows si `wsl --shutdown` no responde, y subí `memory=` en `~/.wslconfig`. |
