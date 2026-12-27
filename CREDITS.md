# Créditos

**ChilePrecio** nació como una idea y una necesidad real de **Angel** para su viaje a Chile: entender cuánto cuesta realmente lo que ve en pesos chilenos al pagarlo con tarjeta argentina, y llevar un registro de lo comprado.

- **Idea, dirección, decisiones de producto, pruebas en teléfono real y publicación:** Angel ([smartnqn-cpu](https://github.com/smartnqn-cpu)).
- **Desarrollo de la app Android, diseño de la interfaz, pruebas automáticas y documentación:** asistente de IA **DeepSeek V4.1 Flash** en **OpenCode**, trabajando junto a Angel y bajo su dirección. Se acordó explícitamente incluir este crédito al publicar el proyecto.

## Cómo se hizo

El proyecto se desarrolló en sesiones de trabajo conversacionales con el asistente:

1. **Versión 1.0:** conversor CLP → dólar tarjeta/oficial/ARS, escáner de códigos y QR, registro con ubicación y planilla CSV.
2. **Versión 1.1:** lectura de precios desde fotos con OCR (ML Kit), soporte AVIF y mejoras de registro.
3. **Versión 1.2:** dólar MEP de mercado (DolarHoy / DolarAPI) y valor MEP manual de Santander.
4. **Versión 1.3:** compras tildadas, fechas del viaje, resumen final, sumatorias temporales a demanda, PDF A4 vertical y CSV con columna «Comprada».
5. **Versión 1.4:** elección de banco para el valor MEP (bancos predefinidos, banco personalizado y referencia de mercado), con un valor recordado por banco y migración automática desde la 1.3.

## Tecnologías y servicios de terceros

- [Kotlin](https://kotlinlang.org/) y [Android Jetpack](https://developer.android.com/jetpack) (AndroidX, Material Components, RecyclerView, Lifecycle, WorkManager).
- [CameraX](https://developer.android.com/media/camera/camerax) para la vista previa de cámara.
- [ML Kit Barcode Scanning](https://developers.google.com/ml-kit/vision/barcode-scanning) y [ML Kit Text Recognition](https://developers.google.com/ml-kit/vision/text-recognition) de Google para leer códigos y texto en fotos, con modelos incluidos en la app.
- [Jsoup](https://jsoup.org/) para leer el HTML de DolarHoy.
- [Coroutines](https://kotlinlang.org/docs/coroutines-overview.html) de Kotlin.
- Cotizaciones públicas de [DolarHoy.com](https://dolarhoy.com/), [DolarHoy.cl](https://www.dolarhoy.cl/), [DolarAPI](https://dolarapi.com/), [mindicador.cl](https://mindicador.cl/) y [open.er-api.com](https://open.er-api.com/).
- Geocodificación inversa del servicio de Android del teléfono.

Los nombres de bancos y marcas mencionados pertenecen a sus respectivos titulares. ChilePrecio no está afiliado a ningún banco, a DolarHoy ni a Google, y no constituye asesoramiento financiero.

## Licencia

El código se publica bajo licencia **MIT**; ver [`LICENSE`](LICENSE).
