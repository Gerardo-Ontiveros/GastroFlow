# GastroFlow Watch: el reloj del mesero

App de Wear OS (Kotlin + Compose para Wear OS, Material 3) para el mesero. Vibra cuando la cocina
termina un pedido (`order:ready`) o una mesa lo llama (`table:request`), muestra una tarea por
pantalla y le deja **Aceptar** (`task:accepted`) y **Confirmar entrega** (`delivery:confirmed`).
Es independiente: no necesita un teléfono emparejado.

Guía completa: [`docs/bloque-b3-reloj.md`](../../docs/bloque-b3-reloj.md) (y su PDF).

## Cómo correrla

Requisitos: Android Studio (trae el JDK 17+ y el SDK), un emulador de **Wear OS** (Device Manager →
Wear OS → *Large Round*) y el servidor corriendo (`pnpm dev` en `server/`).

```bash
cd apps/watch
./gradlew testDebugUnitTest     # 63 pruebas unitarias
./gradlew assembleDebug         # APK en app/build/outputs/apk/debug/
```

- **Emulador:** deja el servidor como viene (`ws://10.0.2.2:3000`).
- **Reloj real:** en *Servidor* escribe `ws://IP-de-la-compu:3000`, con el wifi del reloj encendido.
- **Sin teléfono ni TV:** `demo/demo.mjs` hace de los dos contra el servidor real (Node 22+, sin dependencias):

  ```bash
  node demo/demo.mjs order            # un pedido listo: el reloj vibra
  node demo/demo.mjs request 4 bill   # la mesa 4 pide la cuenta
  node demo/demo.mjs full             # pedido → aceptar y entregar en el reloj → cobrar
  ```

- **Vibraciones** (el emulador no vibra): `adb shell dumpsys vibrator_manager`.
- **Corona:** `adb shell input rotaryencoder scroll --axis SCROLL,-1.5`.

## Arquitectura (la misma del teléfono)

```
data/protocol/    DTOs @Serializable (solo lo que usa el reloj) y ProtocolCodec
data/ws/          GastroSocket: register como watch, sync, reconexión 1-2-4-8-15 s, request() con ack/error (5 s)
data/repository/  TaskRepository: StateFlow de tareas, conexión y "arrivals" (lo nuevo, para vibrar)
data/settings/    mesero, servidor y deviceId (DataStore)
data/device/      Buzzer: VibratorManager con el patrón de cada tarea
domain/           reduce(state, event) puro, patrones de vibración, textos (voz de DESIGN.md)
ui/theme/         tokens de DESIGN.md (columna Watch) sobre negro puro
ui/components/    TaskCard, ScreenRing (borde agave / azulTalavera), ActionScaffold (EdgeButton fijo)
ui/screens/       Start, Server, Tasks (lista con corona), Task (una tarea por pantalla)
```

## Decisiones

- **Aceptar una solicitud de mesa la cierra**: el protocolo no tiene un segundo paso para solicitudes.
  Un pedido aceptado queda "En camino" hasta **Confirmar entrega**.
- **El `sync` es la fuente de verdad**: trae las solicitudes pendientes, los pedidos "En camino" y la hora del servidor
  (`serverTime`), así que reiniciar la app no pierde nada. Otro reloj del mismo mesero que acepta una tarea
  (`task:accepted`) o una mesa que se cobra (`table:status` libre) la quitan de la lista sin vibrar.
- **Una vibración por lote**: si llegan varias tareas juntas (un `sync`), vibra una vez; gana el patrón de pedido.
- **Sin grano y sin animaciones en reposo**, por batería (OLED).
- Fuentes Fraunces, Manrope y DM Mono con licencia OFL en `licenses/`.
