# Herramientas para generar los PDF de `docs/`

Convierte un `.md` (con diagramas Mermaid y código) en un PDF con portada, índice,
diagramas como imágenes y código con resaltado. **Es independiente de `server/`**:
tiene su propio `package.json` y no agrega nada a las dependencias del servidor.

## Requisitos

- Node 20 o superior y pnpm (o npm).
- Microsoft Edge o Google Chrome instalado. Se detectan solos en Windows, macOS y Linux;
  si el tuyo está en otro lugar, define `BROWSER_PATH` con la ruta del ejecutable.

## Instalar (una sola vez)

```bash
cd docs/tools
pnpm install
```

> No se descarga ningún navegador: se usa el que ya tienes.

## Regenerar un PDF

Desde `docs/tools/`:

```bash
node build.mjs ../paso-2-websocket.md ../paso-2-websocket.pdf
node build.mjs ../bloque-2-pedidos.md ../bloque-2-pedidos.pdf
node build.mjs ../bloque-b1-cuentas.md ../bloque-b1-cuentas.pdf
node build.mjs ../bloque-b3-reloj.md ../bloque-b3-reloj.pdf
```

Con otro navegador:

```bash
# PowerShell
$env:BROWSER_PATH = "C:\ruta\a\chrome.exe"; node build.mjs ../mi-doc.md ../mi-doc.pdf
```

Opciones (opcionales): `--badge "Texto sobre el título"` y `--meta "Texto al pie de la portada"`.

## Cómo debe estar escrito el `.md`

- Primera línea: `# Título — Subtítulo`. El texto antes de ` — ` es el título grande de la
  portada y el resto el subtítulo. El **primer párrafo** debajo del `#` es la frase de portada;
  si le sigue una línea `---`, se descarta.
- Cada sección grande es un `## N. Título`: va al índice y empieza en página nueva.
- Diagramas: bloques ` ```mermaid `. Se renderizan a imagen con Mermaid CLI.
  Evita `<` y `>` dentro de las etiquetas de los nodos (usa palabras).
- Código: bloques con lenguaje (` ```ts `, ` ```json `, ` ```bash `) para el resaltado.
- Imágenes: `![texto](img/carpeta/archivo.png)` o `<img src="img/...">`, con la ruta **relativa
  al `.md`**. Se incrustan en el PDF; si un archivo no existe, la generación falla y dice cuál.
  Para una galería de capturas: `<div class="shots"><figure><img src="..."><figcaption>…</figcaption></figure>…</div>`.

## Cómo funciona (por si algo falla)

1. Cada bloque `mermaid` se guarda en una carpeta temporal y `mermaid-cli` lo convierte a PNG.
2. `marked` convierte el Markdown a HTML y `highlight.js` colorea el código.
3. `puppeteer-core` abre ese HTML en Edge/Chrome y lo imprime a PDF (A4).

`style.css` controla el diseño y `mm.json` los colores de los diagramas.

Siempre revisa el PDF resultante (diagramas completos, sin texto cortado) antes de entregarlo.
