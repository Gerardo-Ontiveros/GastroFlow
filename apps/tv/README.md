# GastroFlow TV: tablero de cocina

App de Android TV (Kotlin + Compose for TV). Muestra los pedidos en tres columnas
(**Pendiente · En preparación · Listo**) y deja que la cocina los mueva con el control remoto.

## Cómo correrla

Requisitos: Android Studio (trae el JDK 17+ y el SDK) y el servidor corriendo (`pnpm dev` en `server/`).

```bash
cd apps/tv
./gradlew testDebugUnitTest     # 61 pruebas unitarias
./gradlew assembleDebug         # APK en app/build/outputs/apk/debug/
```

- **Emulador de TV:** funciona sin tocar nada (`ws://10.0.2.2:3000`).
- **TV física:** abre **Ajustes** (arriba a la derecha), escribe la IP de la compu (`ipconfig`) y el puerto, y guarda.

> Si `gradlew` falla con `Unable to delete directory ... build`, es OneDrive bloqueando la carpeta `build/`.
> Borra `apps/tv/app/build` y `apps/tv/.gradle` y vuelve a correr.

## Arquitectura

```
data/protocol/    DTOs @Serializable = PROTOCOL.md (Envelope, Order, ...) y ProtocolCodec
data/ws/          GastroSocket: conecta, register, sync, reconexión 1-2-4-8-15 s, requests con ack/error (5 s)
data/repository/  OrdersRepository: StateFlow del tablero
data/settings/    IP y puerto + deviceId persistente (DataStore)
domain/           reduce(state, event): función pura, columnas, canTransition, acciones
ui/               BoardViewModel + pantallas (tablero, diálogo, ajustes)
```

El flujo de un evento: `WebSocket → ProtocolCodec.decode → OrdersRepository → reduce → StateFlow → UI`.

## Decisiones que el protocolo no dice

- **Conectado = llegó el `sync`**, no solo abrir el socket: así sabemos que el `register` funcionó.
- **`order:status` antes de `order:new`:** ambos traen el pedido completo, así que los dos hacen "upsert". Un pedido nunca
  retrocede de estado, y si ya salió del tablero (`delivered`/`cancelled`) un evento tardío no lo revive.
- **`sync` reemplaza todo**, pero conserva la marca de atraso de los pedidos que siguen en `preparing`, porque el servidor
  avisa `order:late` una sola vez y no lo repite tras reconectar.
- **La marca de atraso se quita** cuando el pedido pasa a `ready`.
- **Tras mandar `order:status` el tablero no cambia por sí solo:** espera el evento `order:status` del servidor
  (la tarjeta muestra "Enviando…" hasta el `ack`).
- **Pantalla de 960×540 dp:** las TV cuentan así aunque sean 4K, por eso los tamaños de letra se ven pequeños en el código.
