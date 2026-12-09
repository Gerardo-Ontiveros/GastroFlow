# GastroFlow Phone: la app del mesero

App de Android (Kotlin + Jetpack Compose + Material 3) para el mesero. Ve el salón, toma pedidos,
llama al reloj, cobra la cuenta y recibe avisos cuando la cocina termina.

## Cómo correrla

Requisitos: Android Studio (trae el JDK 17+ y el SDK) y el servidor corriendo (`pnpm dev` en `server/`).

```bash
cd apps/phone
./gradlew testDebugUnitTest     # pruebas unitarias
./gradlew assembleDebug         # APK en app/build/outputs/apk/debug/
```

- **Emulador:** deja el servidor como viene (`ws://10.0.2.2:3000`).
- **Teléfono real:** en la pantalla de inicio escribe `ws://IP-de-la-compu:3000` (la IP sale con `ipconfig`).
- **Fotos:** van en `app/src/main/assets/menu/` con el nombre del campo `photo` (ver `LEEME.txt` ahí).

> Si `gradlew` falla con `Unable to delete directory ... build`, es OneDrive bloqueando la carpeta `build/`.
> Borra `apps/phone/app/build` y `apps/phone/.gradle` y vuelve a correr.

## Arquitectura (la misma de la TV)

```
data/protocol/    DTOs @Serializable = PROTOCOL.md y ProtocolCodec
data/ws/          GastroSocket: register como phone, sync, reconexión 1-2-4-8-15 s, request() con ack/error (5 s)
data/repository/  FloorRepository (StateFlow del salón, avisos) y OrderOutbox (reintento idempotente)
data/settings/    mesero, servidor, tema, deviceId y bandeja de salida (DataStore)
domain/           reduce(state, event) puro, carrito, dinero, textos (voz de DESIGN.md), avisos
ui/theme/         tokens de DESIGN.md: Color, Type, Shape, Spacing, Motion y GastroFlowTheme
ui/components/    ticket, chips, indicador de conexión, botones, estado vacío, foto, grano
ui/screens/       inicio, mesas, mesa, menú, pedido, cuenta
```

El flujo de un evento: `WebSocket → ProtocolCodec.decode → FloorRepository → reduce → StateFlow → UI`.

## Decisiones que el protocolo no dice

- **Reintento idempotente:** cada `order:new` entra a una bandeja de salida guardada en disco **antes** de enviarse,
  con un `clientOrderId` nuevo (`deviceId-fecha-contador`). Solo sale con el `ack` o con un error real del servidor.
  Si se cae el wifi, se reenvía con el **mismo** id justo después del `sync` de la reconexión.
- **El reintento espera al `sync`:** si fuera antes, ese `sync` (más viejo que el pedido) lo borraría de la pantalla.
- **El `ack` de `order:new` agrega el pedido:** el servidor no le reenvía `order:new` a los phones.
- **Pedidos entregados:** se quedan en la mesa hasta que se libera (para ver toda la visita).
- **`inventory:depleted` reemplaza la lista**; al inicio la disponibilidad sale de `available` del menú.
- **La cuenta se recalcula** con `bill:create` cada vez que cambias propina o personas (mismo id; pausa de 300 ms).
  Si al cobrar llega `INVALID_TRANSITION` (cuenta desactualizada), se recalcula y se avisa.
- **Propina personalizada de 0 a 30 %** (límite del protocolo). Propina sugerida: 10 %.
- **No se puede cambiar de mesero con pedidos por enviar:** se mandarían a nombre del otro.

## Licencias

- Fuentes Fraunces, Manrope y DM Mono: SIL Open Font License 1.1 (`licenses/`).
- Íconos Material Symbols Rounded: Apache 2.0.
