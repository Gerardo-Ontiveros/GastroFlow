# GastroFlow — Sistema de diseño

> Una sola identidad para la TV, el teléfono y el reloj.
> Cada app implementa estos tokens en su `ui/theme/`. Si algo no está aquí, se decide
> siguiendo el espíritu de este documento, no los valores por defecto de Material.

---

## 1. Concepto: "Comanda"

GastroFlow se inspira en la **cocina mexicana contemporánea**: barro, comal, maíz,
papel de comanda. Es cálido y artesanal, pero preciso como una cocina profesional.

- **Elegante, no folclórico.** Nada de sombreros, papel picado ni clichés.
  Lo mexicano se nota en los colores y los materiales, no en adornos.
- **Tranquilo bajo presión.** La cocina y el mesero trabajan rápido: la jerarquía tiene
  que ser obvia en medio segundo.
- **El ticket como motivo.** Los pedidos se ven como comandas de cocina: tipografía
  monoespaciada para ids y tiempos, bordes perforados y líneas punteadas.

---

## 2. Color

### Paleta base

| Token | Hex | Uso |
|---|---|---|
| `noche` | `#14110F` | Fondo oscuro (TV) |
| `carbon` | `#1F1A17` | Superficies sobre fondo oscuro |
| `carbon2` | `#2A231F` | Superficie elevada / hover / foco |
| `hairline` | `#3A302A` | Bordes de 1 px sobre oscuro |
| `masa` | `#F3EADF` | Texto principal sobre oscuro · fondo claro (phone) |
| `masaMuted` | `#B8AA9A` | Texto secundario sobre oscuro |
| `tinta` | `#1E1915` | Texto principal sobre claro |
| `tintaMuted` | `#6E6258` | Texto secundario sobre claro |
| `papel` | `#FBF6EF` | Superficies sobre fondo claro |
| `hairlineLight` | `#E4D8CA` | Bordes de 1 px sobre claro |

### Acentos

| Token | Hex | Significado |
|---|---|---|
| `achiote` | `#D9623B` | Color de marca · acción principal · "en preparación" |
| `maiz` | `#E8B04A` | "Pendiente" · prioridad alta |
| `agave` | `#7FA88A` | "Listo" · éxito · mesa libre |
| `chile` | `#D64545` | Atrasado · error · cancelar |
| `azulTalavera` | `#4F7CAC` | Información · solicitudes de mesa |

### Estados (en todas las apps significan lo mismo)

| Estado | Color | Ícono |
|---|---|---|
| `pending` | `maiz` | reloj de arena |
| `preparing` | `achiote` | flama |
| `ready` | `agave` | campana |
| `delivered` | `masaMuted` / `tintaMuted` | check |
| `cancelled` | `chile` al 60 % + texto tachado | x |
| atrasado | `chile` | alerta |

| Mesa | Color |
|---|---|
| `free` | `agave` |
| `occupied` | `achiote` |
| `awaiting_bill` | `maiz` |

**Reglas:**
- El color **nunca** es la única señal: siempre va con ícono y texto.
- Los acentos van en **pequeñas dosis** (barras, puntos, chips, bordes). Las superficies
  grandes son neutras.
- Contraste mínimo WCAG AA (4.5:1 en texto normal).

---

## 3. Tipografía

| Rol | Fuente | Notas |
|---|---|---|
| Display | **Fraunces** (variable, opsz) | Títulos, números de mesa, totales. Peso 600, `SOFT` 50. |
| Texto / UI | **Manrope** | Todo lo demás. Pesos 400 / 600 / 700. |
| Ticket | **DM Mono** | Ids de pedido, temporizadores, precios en la comanda. Cifras tabulares. |

Todas son de Google Fonts (licencia OFL); se incluyen en `res/font/`.

### Escala

| Token | Phone | TV (×1.6 aprox.) | Watch |
|---|---|---|---|
| `displayL` | 40 sp | 64 sp | — |
| `displayM` | 28 sp | 44 sp | 24 sp |
| `title` | 20 sp | 32 sp | 16 sp |
| `body` | 16 sp | 24 sp | 14 sp |
| `label` | 13 sp | 20 sp | 12 sp |
| `mono` | 14 sp | 22 sp | 13 sp |

- En el **reloj** no se usa Fraunces en textos largos; solo en el número de mesa.
- Las etiquetas en MAYÚSCULAS llevan `letterSpacing` de +0.08em.

---

## 4. Forma, espacio y profundidad

- **Espaciado:** múltiplos de 4 (4, 8, 12, 16, 24, 32, 48).
- **Radios:** tarjetas 20 · chips y botones 12 · diálogos 28 · píldoras 999.
- **Profundidad sin sombras genéricas:** se separan las capas con bordes `hairline`
  de 1 px y cambios de superficie (`carbon` → `carbon2`). Las sombras solo van en
  diálogos y son suaves y cálidas (`#000` al 30 %, blur 24).
- **Textura:** grano sutil (ruido al 3 % de opacidad) sobre `noche` y `papel`,
  para que no se vea plano y digital.

---

## 5. El motivo de la comanda

Las tarjetas de pedido (sobre todo en la TV) parecen un ticket de cocina:

```
┌ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ┐   ← borde superior perforado (semicírculos)
  O-0007            12:04 ▲     ← DM Mono: id · tiempo transcurrido
  MESA 4 · waiter-1             ← label en mayúsculas
 ┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄   ← línea punteada
  2×  Tacos al pastor
      sin cebolla               ← notas en itálica, masaMuted
  1×  Agua de horchata
 ┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄
  ▌ ALTA                         ← barra lateral de 4 px del color del estado
```

- Barra lateral izquierda de 4 px con el color del estado.
- Prioridad alta: chip `maiz` con texto `noche`.
- Atrasado: el borde completo pasa a `chile`, con "+N min" en DM Mono y un pulso suave
  cada 2 s (no un parpadeo agresivo).

---

## 6. Íconos e imágenes

- **Íconos:** Material Symbols **Rounded**, peso 300, sin relleno.
  Nunca emojis como íconos.
- **Fotos de platillos:** proporción 4:3, tono cálido, recorte lleno. Si el nombre va
  encima, lleva un degradado inferior de `noche` al 70 % → transparente.
- **Placeholder sin foto:** superficie `carbon2` / `papel` con la inicial del platillo en
  Fraunces grande, en `achiote` al 40 %. Nunca un ícono genérico de imagen rota.

---

## 7. Movimiento

- Duraciones: 150 ms (microinteracciones) · 250 ms (cambios de estado) ·
  400 ms (entradas de pantalla).
- Curva: ease-out enfatizada (`cubic-bezier(0.2, 0, 0, 1)`). **Sin rebotes.**
- Pedido nuevo: entra deslizándose desde arriba y hace un brillo `achiote` una sola vez.
- Cambio de columna (TV): la tarjeta se anima a su nueva posición; no aparece de golpe.
- Foco (TV): escala 1.04 + borde `masa` de 2 px + superficie `carbon2`. Tiene que verse
  claramente desde 3 metros.

---

## 8. Voz

- Español, corto y cálido. Hablarle al mesero de tú.
- Sí: "Listo para servir", "Mesa 4 pide la cuenta", "Se acabó el pozole".
- No: "Operación completada exitosamente", "Error 409".
- Los errores dicen **qué pasó y qué hacer**: "No alcanza la carne para 2 órdenes.
  Prueba con 1."

---

## 9. Por dispositivo

### Smart TV (cocina)
- Tema **oscuro** (`noche`). Se ve a 3 metros: textos grandes, mucho aire.
- Tres columnas tipo riel de comandas. El encabezado de cada columna lleva el nombre en
  Fraunces y un contador grande.
- Barra superior: logotipo "GastroFlow" en Fraunces, reloj en DM Mono y un punto de
  conexión (agave / maiz / chile).

### Teléfono (mesero)
- Tema **claro** (`papel` / `masa`) por defecto, porque se usa en el salón con luz.
  Tema oscuro opcional con los tokens de la TV.
- Mesas: plano del salón en cuadrícula, con los números grandes en Fraunces y el estado
  como anillo de color alrededor.
- Menú: tarjetas con foto protagonista, precio en DM Mono y alérgenos como chips pequeños
  con ícono.
- Cuenta: diseño de ticket impreso (DM Mono, línea punteada y total en Fraunces).

### Reloj (mesero)
- Fondo **negro puro** (`#000`, ahorra batería en OLED) y acentos de la paleta.
- Una tarea por pantalla: número de mesa enorme en Fraunces y una línea de contexto.
- Pedido listo = borde de pantalla `agave`. Solicitud de mesa = borde `azulTalavera`.
- Botones grandes de una sola acción.

---

## 10. Lo que NO hacemos

- ❌ Colores por defecto de Material (morado, `#6200EE`) ni Roboto como fuente principal.
- ❌ Sombras grises genéricas en todo.
- ❌ Todo centrado y todas las tarjetas iguales sin jerarquía.
- ❌ Degradados de colores fuertes, neón o arcoíris.
- ❌ Clichés mexicanos (sombreros, papel picado, cactus caricatura).
- ❌ Emojis como íconos.
- ❌ Pantallas vacías sin estado: cada lista vacía tiene un mensaje con intención
  ("Sin comandas. Cocina tranquila.").

---

## 11. Implementación

Cada app tiene `ui/theme/` con:
- `Color.kt`: los tokens de este documento, con los mismos nombres.
- `Type.kt`: fuentes y escala.
- `Shape.kt`, `Spacing.kt` y `Motion.kt`.
- `GastroFlowTheme`, que envuelve a `MaterialTheme` y sobrescribe TODO
  (`colorScheme`, `typography`, `shapes`).

Los componentes compartidos (tarjeta-ticket, chip de estado, indicador de conexión)
se ven igual en las tres apps, aunque cada una tenga su propio código.
