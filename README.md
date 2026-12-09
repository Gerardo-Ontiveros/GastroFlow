# GastroFlow

Sistema de operación de restaurante que conecta al mesero, la cocina y la sala en tiempo real.


| Dispositivo | Qué hace | Responsable |
|---|---|---|
| **Servidor** (Node + TypeScript + WebSocket) | Pedidos, cola de cocina, inventario, mesas y cuentas | A (pedidos) · B (cuentas, mesas, catálogo) |
| **Smart TV** | Tablero de cocina: Pendiente → En preparación → Listo | A |
| **Smartphone** | Menú, mesas, pedidos, cuenta y cobro simulado | B |
| **Smartwatch** | Tareas, aviso de pedido listo, confirmar entregas | B |

Todos los dispositivos hablan **solo con el servidor**, por WebSocket.
El formato de cada mensaje está en **[PROTOCOL.md](PROTOCOL.md)**: léelo antes de empezar.

---

## Estructura del repo

```
restaurant/
├── server/              ← Node + TypeScript
│   └── src/
│       ├── orders/      ← pedidos, cola, inventario, temporizadores (A)
│       ├── billing/     ← cuentas, mesas, solicitudes y tareas (B)
│       ├── menu/        ← catálogo de platillos (B)
│       └── types/       ← tipos compartidos del protocolo
├── apps/
│   ├── tv/              ← proyecto de Android Studio (A)
│   ├── phone/           ← proyecto de Android Studio (B)
│   └── watch/           ← proyecto de Android Studio (B)
├── PROTOCOL.md
└── README.md
```

Cada app es un **proyecto de Android Studio independiente**. Ábrelos por separado
(`File → Open → apps/phone`), no la carpeta `restaurant/` completa.

---

## Requisitos

- **Node.js** 22 o superior → https://nodejs.org
- **pnpm** → `npm install -g pnpm`
- **Android Studio** (última versión) con:
  - un emulador de **teléfono**
  - un emulador de **Wear OS** (Device Manager → Wear OS)
- **Git**

---

## Primeros pasos

### 1. Clonar

```bash
git clone <url-del-repo>
cd restaurant
```

### 2. Levantar el servidor

```bash
cd server
pnpm install
pnpm dev
```

El servidor queda escuchando en el puerto **3000** y se reinicia solo cada vez que se guarda un archivo.

### 3. Crear las apps de Android (solo la primera vez)

| App | Plantilla en Android Studio | Carpeta | Package |
|---|---|---|---|
| Teléfono | *Phone and Tablet → Empty Activity* | `apps/phone` | `com.gastroflow.phone` |
| Reloj | *Wear OS → Empty Wear App* | `apps/watch` | `com.gastroflow.watch` |

Lenguaje: **Kotlin**.

### 4. Permisos de red (si no, la app no se conecta)

En el `AndroidManifest.xml` de **cada** app:

```xml
<uses-permission android:name="android.permission.INTERNET" />

<application
    android:usesCleartextTraffic="true"
    ... >
```

`usesCleartextTraffic` es necesario porque usamos `ws://` (sin TLS) en la red local.
Sin esa línea, Android bloquea la conexión sin dar un error claro.

### 5. Conectarse al servidor

| Desde | URL |
|---|---|
| Emulador (teléfono o reloj) | `ws://10.0.2.2:3000` |
| Dispositivo físico | `ws://<IP-de-la-compu>:3000` (verla con `ipconfig`) |

> En el emulador, `localhost` apunta al propio emulador, no a la computadora. Usa `10.0.2.2`.

Lo primero que debe mandar cada app al conectarse es el mensaje `registro`
(ver [PROTOCOL.md](PROTOCOL.md#3-registro-lo-primero-al-conectarse)).

Cliente WebSocket recomendado en Kotlin: **OkHttp**.

```kotlin
// build.gradle.kts (app)
implementation("com.squareup.okhttp3:okhttp:4.12.0")
```

---

## Cómo trabajar mientras el servidor no está terminado

1. **Haz las pantallas con datos falsos.** Copia los JSON de ejemplo de `PROTOCOL.md`
   y úsalos como datos fijos para armar el menú, las mesas y la cuenta.
2. **Crea tus `data class`** en Kotlin a partir de los modelos de la sección 5 del protocolo.
3. **Prueba los mensajes a mano** con Postman (*New → WebSocket*): te conectas a
   `ws://localhost:3000` y mandas o recibes JSON sin necesidad de la app.

---

## Git

- **No trabajes directo en `main`.** Crea una rama por tarea:
  ```bash
  git checkout -b phone/menu
  ```
  Nombres de rama: `server/...`, `tv/...`, `phone/...`, `watch/...`
- Antes de empezar a trabajar: `git pull origin main`
- Al terminar algo que funcione: push de la rama y Pull Request a `main`.
- **Si necesitas cambiar `PROTOCOL.md`, avisa primero al otro.** Es lo único que afecta a los dos.

---