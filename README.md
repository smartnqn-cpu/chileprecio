# ChilePrecio

**Conversor de precios para viajar a Chile, con escáner, OCR, registro de compras y resumen en PDF vertical.**

ChilePrecio es una app Android gratuita y de código abierto que pasa precios en **pesos chilenos (CLP)** a **dólar tarjeta**, **dólar oficial**, **dólar MEP** y **pesos argentinos (ARS)**. Permite escanear códigos y QR, leer precios desde una foto (OCR), registrar cada consulta con su ubicación, **tildar lo que finalmente compraste**, definir las **fechas del viaje**, hacer **sumatorias temporales** sin borrar el resumen final y compartir todo en un **PDF A4 vertical** o en una planilla **CSV**.

> Desarrollada por **Angel** ([smartnqn-cpu](https://github.com/smartnqn-cpu)) junto al asistente de IA **DeepSeek V4.1 Flash** en **OpenCode**, que escribió el código y la documentación bajo su dirección. Ver [CREDITS.md](CREDITS.md).

[![Versión](https://img.shields.io/badge/versi%C3%B3n-1.4-2dd4bf)](https://github.com/smartnqn-cpu/chileprecio/releases/latest)
[![Android](https://img.shields.io/badge/Android-8.0%2B-3ddc84)](https://developer.android.com/)
[![Licencia](https://img.shields.io/badge/licencia-MIT-fbbf24)](LICENSE)
[![Kotlin](https://img.shields.io/badge/Kotlin-1.9.22-7f52ff)](https://kotlinlang.org/)

## Descargar

- **Última versión (APK):** [GitHub Releases · ChilePrecio 1.4](https://github.com/smartnqn-cpu/chileprecio/releases/latest)
- **Página de descarga con guía paso a paso:** [tienda.smartnqn.workers.dev/chileprecio](https://tienda.smartnqn.workers.dev/chileprecio/)
- **¿Te sirve la app?** Podés [invitarme un cafecito ☕ en Cafecito](https://cafecito.app/originalsmartnqn) para apoyar su mantenimiento.

| Dato | Valor |
|---|---|
| Versión | 1.4 (versionCode 5) |
| Archivo | `ChilePrecio-1.4.apk` |
| Tamaño | 35.397.912 bytes (35,4 MB) |
| SHA-256 | `5D24E21279819226A1F778A4921F865B83C8C70BAB2C4B0F33B34F1C8A553179` |
| Paquete | `com.angel.chileprecio` |
| Android | 8.0 o superior (minSdk 26, targetSdk 34) |
| Arquitecturas | ARM (`arm64-v8a` y `armeabi-v7a`) |
| Licencia | MIT |

El APK se distribuye **fuera de Google Play**, firmado con la clave de depuración de Android (esquema v2) para instalación directa y uso personal. Android va a mostrar el aviso normal de «origen desconocido» o «Play Protect»; la página de descarga explica qué tocar en cada paso.

## Capturas

| Conversor y MEP del banco | Elegí tu banco para el MEP | Resumen del viaje y PDF |
|---|---|---|
| <img src="docs/img/captura-conversor.png" width="240" alt="Conversor con tarjeta, oficial y MEP de Galicia"> | <img src="docs/img/captura-mep.png" width="240" alt="Diálogo para elegir el banco del dólar MEP"> | <img src="docs/img/captura-resumen.png" width="240" alt="Resumen de compras del viaje con sumatoria temporal"> |

Más capturas e información en la [página de descarga](https://tienda.smartnqn.workers.dev/chileprecio/).

## Qué hace

### Conversión

Elegís la moneda de entrada (**CLP**, **USD** o **ARS**), escribís un monto o tocás un importe rápido, y ves todo en tiempo real:

```
USD          = CLP ÷ USD/CLP (dólar en Chile)
ARS tarjeta  = USD × dólar tarjeta (venta)
ARS oficial  = USD × dólar oficial (venta)
ARS MEP      = USD × dólar MEP (venta o el de tu banco)
```

- Entradas en **USD**: CLP, ARS tarjeta, ARS oficial y ARS MEP.
- Entradas en **ARS**: CLP y USD equivalentes según tarjeta, oficial y MEP.
- Al cambiar de moneda, convierte el monto para conservar la equivalencia.

### Dólar MEP y elección de banco

Cada banco muestra su cotización MEP dentro de su **home banking** (por ejemplo, en *Inversiones → Dólar MEP*) y pide usuario y contraseña. Por eso la app **no puede leer el MEP de tu banco automáticamente y nunca se conecta a tu banco ni pide credenciales**.

En **Cotizaciones → «Elegir banco»** (o tocando la tarjeta azul del MEP):

- Hay una lista con **Referencia de mercado**, **Santander**, **Galicia**, **BBVA**, **Banco Nación**, **Banco Macro**, **ICBC**, **Banco Provincia**, **Banco Ciudad**, **HSBC**, **Banco Credicoop**, **Banco Supervielle**, **Banco Hipotecario**, **Banco Patagonia**, **Banco Provincia del Neuquén (BPN)**, **Brubank**, **Ualá**, **Mercado Pago** y **«Otro banco…»** para escribir un nombre propio.
- Elegís tu banco y cargás el **valor de venta que ves en tu home banking**. Queda guardado **por banco** y se aplica a todas las conversiones (la tarjeta MEP muestra el badge del banco, por ejemplo `MEP GALICIA`, y el CSV/PDF guardan esa fuente).
- Si cambiás de banco y volvés, cada uno recuerda su último valor.
- Si no cargás ningún valor, o elegís **Referencia de mercado / «Usar la referencia de mercado»**, se usa el **MEP de mercado de DolarHoy.com** y, si falta, **DolarAPI** (`/v1/dolares/bolsa`).
- Las versiones anteriores (1.2 y 1.3) tenían solo un valor manual para Santander. Al actualizar a 1.4, ese valor se migra automáticamente al banco **Santander**.

### Cotizaciones

- **DolarHoy.com**: oficial, tarjeta y MEP de mercado (venta).
- **DolarHoy.cl**: dólar en Chile (USD/CLP).
- **Respaldos automáticos**: DolarAPI (oficial, tarjeta, MEP), mindicador.cl y open.er-api.com para USD/CLP.
- Se actualiza al detectar **Wi-Fi**, al abrir la app, al reiniciar el teléfono y cada **15 minutos** con Wi-Fi mediante `WorkManager`; también hay un botón de actualización manual.
- Sin conexión conserva la última cotización descargada. Si nunca se actualizó, usa valores de referencia claramente marcados.

### Escáner de códigos y QR

- Cámara trasera con **CameraX** y **ML Kit Barcode Scanning** (modelo incluido, funciona sin internet).
- Formatos: QR, EAN-13, EAN-8, UPC-A, UPC-E, Code 39/93/128, ITF, Codabar, Data Matrix, PDF417 y Aztec.
- Si el código contiene un precio (`$12.990`, `total=15990`, JSON de boleta, etc.), lo aplica como CLP y registra la consulta.
- Si es un código de producto (EAN/UPC), avisa que no incluye precio y permite copiarlo.

### Precio desde una foto (OCR)

- Analiza la foto **en el teléfono** con ML Kit Text Recognition (sin enviar imágenes a ningún servidor).
- Detecta precios con `$`, separadores de miles y confusiones típicas de OCR (`O/0`, `l/I/1`, `S/5`, `B/8`).
- Si aparece OFERTA/PROMO/AHORA, marca la oferta primero; si aparece ANTES/NORMAL/REGULAR, marca el precio normal.
- Detecta también el código de barras del producto si está en la foto.
- Formatos: JPG, PNG, WebP y AVIF en Android 12 o superior.

### Registro, compras tildadas y resumen del viaje

Cada consulta (manual, escaneada o por OCR) se guarda en una base **SQLite local** con fecha, origen, monto, moneda, conversiones, cotizaciones usadas, código detectado, coordenadas y lugar/dirección (geocodificación inversa de Android; opcional).

En **Ver registro**:

- Cada tarjeta tiene una casilla **«Comprada»** (también en el detalle) para tildar lo que finalmente se compró. Se guarda en SQLite y se actualiza al instante el resumen y el CSV.
- **Definir viaje / Cambiar / Quitar**: elegís el día de inicio y de fin del viaje; las fechas quedan guardadas en el teléfono.
- **Resumen final**: suma solo las compras tildadas dentro del período (si no hay fechas, suma todas las tildadas). Muestra total en **CLP**, **USD** y **ARS con tarjeta, MEP y oficial**, la cantidad de compras y un aviso si hay compras tildadas fuera del período.
- **Sumatoria temporal**: consultás cualquier otro rango de fechas (un día, una semana, etc.) sin modificar ni borrar el resumen final. Es una consulta a demanda de la pantalla y se puede quitar.
- **PDF A4 vertical (no apaisado)** con período, totales, equivalencias, cotizaciones usadas, sumatoria temporal consultada y detalle de compras tildadas (fecha, lugar, origen, código y monto). Se comparte con **«Compartir PDF»**; si hay muchas compras, continúa en varias páginas.
- **CSV** con la columna **«Comprada»** (Sí/No), que se actualiza automáticamente en `Descargas/ChilePrecio/registro_precios_chileprecio.csv` en Android 10+; también se puede **compartir** o **guardar** con el selector de archivos.
- El detalle de cada consulta permite ver el texto completo, abrir el lugar en el mapa, tildar compra o eliminar.

### Privacidad y permisos

- No hay cuentas, publicidad, analíticas ni servidores propios.
- Las consultas, coordenadas, fechas del viaje, valores MEP por banco y la planilla quedan solo en el teléfono. Las fotos se procesan localmente.
- Conexiones salen únicamente hacia DolarHoy (y respaldos de cotizaciones) y el servicio de geocodificación de Android.
- La app **no se conecta a home banking** ni pide usuario ni contraseña de ningún banco.
- Permisos: Internet/red, Cámara (solo en el escáner), Ubicación opcional (se puede guardar sin lugar), Vibración y los permisos internos de WorkManager. **No pide permiso de almacenamiento**: usa el selector de fotos de Android y MediaStore para Descargas.

## Instalación

1. Descargá el APK desde [GitHub Releases](https://github.com/smartnqn-cpu/chileprecio/releases/latest) o desde la [página de descarga](https://tienda.smartnqn.workers.dev/chileprecio/) y pasalo al teléfono.
2. Abrilo desde Archivos/Descargas y permití «Instalar apps desconocidas» para esa app si Android lo pide.
3. Si Play Protect avisa que la app no es verificada, tocá **Más detalles → Instalar de todos modos**.
4. Abrila y, si querés, cargá el valor MEP de tu banco en **Cotizaciones → «Elegir banco»**.

La guía ilustrada está en [la página de descarga](https://tienda.smartnqn.workers.dev/chileprecio/) y en [`guia-instalar-chileprecio.pdf`](https://tienda.smartnqn.workers.dev/chileprecio/guia-instalar-chileprecio.pdf).

## Compilar y probar

Requisitos: **JDK 17 o superior** (el proyecto se probó con JDK 21), **Android SDK Platform 34** y **Build-Tools 34.0.0**. Configurá `ANDROID_HOME` (o `local.properties` con `sdk.dir=...`) y `JAVA_HOME`.

```bash
# Pruebas unitarias JVM (no requieren dispositivo)
./gradlew testDebugUnitTest

# Pruebas instrumentadas (requieren teléfono o emulador ARM con ADB)
./gradlew connectedDebugAndroidTest

# APK de depuración
./gradlew assembleDebug

# APK release firmado con la clave de depuración (instalación directa)
./gradlew assembleRelease
# salida: app/build/outputs/apk/release/app-release.apk
```

En Windows usar `gradlew.bat`. Si querés publicar con una firma propia, creá una keystore y configurá `signingConfigs.release` en `app/build.gradle.kts`; no subas la keystore ni sus contraseñas al repositorio.

### Pruebas realizadas

- **37 pruebas unitarias JVM** (`app/src/test`): parseo de las páginas reales de DolarHoy y respaldos, conversión en CLP/USD/ARS con tarjeta/oficial/MEP, MEP manual y persistencia JSON, formato es-AR, interpretación de montos, precios en QR/URL/JSON, CSV de 34 columnas con «Comprada», OCR de precios, cálculo de compras y sumatorias temporales, y catálogo/persistencia de bancos MEP (`MepBanksTest`).
- **11 pruebas instrumentadas** en un Samsung Galaxy S21 FE (SM-G990E, Android 16):
  - lectura real de códigos QR/Code128 y OCR real sobre fotos PNG y AVIF de una etiqueta Falabella;
  - generación de un **PDF A4 vertical** de varias páginas verificado con `PdfRenderer` (595 × 842 puntos);
  - **repositorio MEP real** con `SharedPreferences`: persistencia entre instancias, valor por banco, banco personalizado, rechazo de datos inválidos y migración del valor Santander de la 1.3 (`MepRepositoryInstrumentedTest`).
- **Pruebas manuales en dispositivo real:** elección de Galicia, Santander, «Otro banco» y referencia de mercado; valor recordado por banco; respaldo de mercado al dejar vacío; migración desde 1.3; tildes de compra; fechas de viaje; sumatoria temporal distinta al resumen final; PDF vertical generado y compartido; CSV; actualización desde 1.2 a 1.3 (base SQLite v2 → v3); e instalación limpia.

El proyecto se puede compilar y probar localmente con los comandos anteriores; no requiere servicios externos ni credenciales.

## Estructura del proyecto

```
ChilePrecio/
├─ app/
│  ├─ build.gradle.kts
│  └─ src/
│     ├─ main/java/com/angel/chileprecio/
│     │  ├─ MainActivity.kt          Conversor, cotizaciones, red/Wi-Fi y diálogo de banco MEP
│     │  ├─ ScannerActivity.kt       Cámara + ML Kit + panel de resultado
│     │  ├─ ImagePriceActivity.kt    Elegir foto, OCR de precios y selección
│     │  ├─ LogActivity.kt           Registro, tildes, viaje, sumatoria temporal, PDF/CSV
│     │  ├─ LogAdapter.kt            Lista de consultas con casilla «Comprada»
│     │  ├─ data/
│     │  │  ├─ MepBanks.kt           Catálogo de bancos MEP y preferencia (valor por banco)
│     │  │  ├─ Rates.kt              RatesSnapshot, RatesState y MEP manual/banco
│     │  │  ├─ RatesRepository.kt    DolarHoy/DolarAPI y persistencia de cotizaciones/MEP
│     │  │  ├─ LogModels.kt          PriceLog, orígenes y estados de ubicación
│     │  │  ├─ LogDb.kt              SQLite v3 (migraciones 1.1 → 1.2 → 1.3)
│     │  │  ├─ LogRepository.kt      Altas/bajas, export automático y geocodificación
│     │  │  ├─ CsvBuilder.kt         CSV de 34 columnas y detalle de texto
│     │  │  ├─ CsvExporter.kt        MediaStore, SAF y FileProvider
│     │  │  ├─ PurchaseSummary.kt    Cálculos de compras/rango y fechas del viaje
│     │  │  └─ PurchasePdfExporter.kt PDF A4 vertical y FileProvider
│     │  ├─ location/                Ubicación, geocodificación inversa y Worker
│     │  ├─ logic/                   Conversión, formatos, precios y OcrPriceParser
│     │  └─ scanner/                 Vista del marco de escaneo
│     ├─ main/res/                   Layouts, temas, íconos, ícono adaptativo
│     ├─ test/                       Pruebas unitarias y fixtures HTML de DolarHoy
│     └─ androidTest/                Pruebas ML Kit, PDF vertical y repositorio MEP
├─ docs/img/                         Capturas usadas en este README
├─ gradle/                           Gradle Wrapper 8.7
├─ build.gradle.kts / settings.gradle.kts / gradle.properties
├─ CREDITS.md
└─ LICENSE (MIT)
```

## Limitaciones y notas

- **Cotizaciones orientativas:** el banco o emisor de la tarjeta puede aplicar un tipo de cambio distinto; el dólar tarjeta incluye percepciones e impuestos vigentes. Verificá siempre con tu resumen. La app no es asesoramiento financiero.
- **MEP de cada banco:** los bancos muestran su MEP dentro del home banking; la app no lo lee automáticamente. El valor se carga a mano y se recuerda por banco. Si no se carga, se usa el MEP de mercado de DolarHoy/DolarAPI.
- **Sumas y conversiones:** el resumen convierte el total en CLP con las cotizaciones vigentes de la app (no con la cotización histórica de cada consulta) y lo aclara en pantalla y en el PDF. Las entradas en ARS se suman por su equivalente en CLP vía tarjeta.
- **Sumatoria temporal:** no se guarda entre reinicios; es una consulta a demanda de la pantalla. Las fechas del viaje sí quedan guardadas (se pierden si se desinstala la app).
- **Planilla CSV:** si existiera un archivo previo de otra instalación con el mismo nombre, Android puede negar su sobrescritura; la app crea/actualiza una variante (`… (1).csv`) y sigue usando esa. No borra archivos ajenos de Descargas.
- **OCR:** funciona mejor con fotos nítidas y sin reflejos; conviene revisar la lista de precios detectados antes de usar uno. En Android 8–11 usar JPG/PNG (AVIF desde Android 12).
- **Segundo plano:** Android limita la frecuencia de trabajos periódicos a 15 minutos y puede retrasarlos con ahorro de energía.
- **Tamaño del APK:** ~35 MB por los modelos de OCR/códigos y las librerías ARM; no incluye x86/x86_64 para no duplicar el tamaño.
- **Firma:** el APK publicado usa la clave de depuración de Android por ser un proyecto personal fuera de Play Store. Para tiendas o distribución masiva conviene generar una keystore propia y firmar con ella.

## Apoyá el proyecto

ChilePrecio es **gratis, sin publicidad y de código abierto**. Si te resulta útil y querés ayudar a que siga recibiendo mantenimiento y mejoras, podés invitarme un cafecito:

[![Invitame un cafecito](https://img.shields.io/badge/%E2%98%95_Invitame_un_cafecito-cafecito.app%2Foriginalsmartnqn-fbbf24?style=for-the-badge)](https://cafecito.app/originalsmartnqn)

👉 **[cafecito.app/originalsmartnqn](https://cafecito.app/originalsmartnqn)**

Es totalmente opcional: la app y el código siguen siendo gratuitos y abiertos, con o sin cafecito. ¡Gracias!

## Créditos y licencia

- Idea, dirección, decisiones, pruebas en teléfono real y publicación: **Angel** ([smartnqn-cpu](https://github.com/smartnqn-cpu)).
- Desarrollo y documentación: **DeepSeek V4.1 Flash (OpenCode)**, trabajando junto a Angel.
- Detalles y tecnologías de terceros: [CREDITS.md](CREDITS.md).

Código publicado bajo **MIT**; ver [LICENSE](LICENSE).
