package com.angel.chileprecio.data

import android.content.ClipData
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File

object CsvExporter {

    const val FILE_NAME = "registro_precios_chileprecio.csv"
    const val RELATIVE_DIR = "ChilePrecio"
    private const val UTF8_BOM = "\uFEFF"

    data class ExportResult(val ok: Boolean, val message: String)

    fun buildCsv(logs: List<PriceLog>): String = UTF8_BOM + CsvBuilder.build(logs)

    /**
     * Guarda/actualiza la planilla en Descargas/ChilePrecio/registro_precios_chileprecio.csv
     * (Android 10 o superior, sin pedir permisos de almacenamiento).
     */
    fun writeToDownloads(context: Context, logs: List<PriceLog>): ExportResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return ExportResult(false, "El guardado automático en Descargas requiere Android 10 o superior. Usá «Guardar planilla».")
        }
        return runCatching {
            writeToDownloadsQ(context, logs)
        }.getOrElse { e ->
            ExportResult(false, "No se pudo guardar en Descargas: ${e.message ?: "error desconocido"}")
        }
    }

    private fun writeToDownloadsQ(context: Context, logs: List<PriceLog>): ExportResult {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/$RELATIVE_DIR/"
        val projection = arrayOf(MediaStore.Downloads._ID)
        val selection = "(${MediaStore.Downloads.DISPLAY_NAME} = ? OR ${MediaStore.Downloads.DISPLAY_NAME} LIKE ?) " +
            "AND ${MediaStore.Downloads.RELATIVE_PATH} LIKE ?"
        // También incluye variantes renombradas por Android, como "nombre (1).csv".
        val renamedPattern = FILE_NAME.removeSuffix(".csv") + " (%).csv"
        val selectionArgs = arrayOf(FILE_NAME, renamedPattern, "$relativePath%")

        val bytes = buildCsv(logs).toByteArray(Charsets.UTF_8)

        // Puede haber archivos con el mismo nombre de una instalación anterior. Se intenta
        // actualizar primero el más reciente y, si ninguno es escribible, se crea uno nuevo.
        val existingIds = ArrayList<Long>()
        resolver.query(collection, projection, selection, selectionArgs, "${MediaStore.Downloads.DATE_ADDED} DESC")?.use { c ->
            while (c.moveToNext()) existingIds.add(c.getLong(0))
        }
        for (id in existingIds) {
            val candidate = ContentUris.withAppendedId(collection, id)
            val written = runCatching {
                resolver.openOutputStream(candidate, "wt")?.use { out ->
                    out.write(bytes)
                    out.flush()
                } ?: error("sin salida")
            }.isSuccess
            if (written) return ExportResult(true, "Descargas/$RELATIVE_DIR/$FILE_NAME")
        }

        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, FILE_NAME)
            put(MediaStore.Downloads.MIME_TYPE, "text/csv")
            put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: error("No se pudo crear la planilla en Descargas")
        resolver.openOutputStream(uri, "wt")?.use { out ->
            out.write(bytes)
            out.flush()
        } ?: error("No se pudo abrir la planilla para escritura")
        val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
        resolver.update(uri, done, null, null)
        return ExportResult(true, "Descargas/$RELATIVE_DIR/$FILE_NAME")
    }

    /** Para el selector "Guardar planilla" (SAF): el usuario elige carpeta/Drive. */
    fun writeToUri(context: Context, uri: Uri, logs: List<PriceLog>): ExportResult {
        return runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                out.write(buildCsv(logs).toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("No se pudo abrir el archivo elegido")
            ExportResult(true, "Planilla guardada")
        }.getOrElse { e ->
            ExportResult(false, "No se pudo guardar: ${e.message ?: "error desconocido"}")
        }
    }

    /** Crea un archivo temporal y un Intent para compartir la planilla con Sheets, Drive, mail, etc. */
    fun createShareIntent(context: Context, logs: List<PriceLog>): Result<Intent> = runCatching {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, FILE_NAME)
        file.writeText(buildCsv(logs), Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Registro de precios · ChilePrecio")
            putExtra(Intent.EXTRA_TEXT, "Planilla con las consultas de precios, cotizaciones y ubicaciones registradas con ChilePrecio.")
            clipData = ClipData.newRawUri("registro_precios.csv", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        Intent.createChooser(send, "Compartir planilla")
    }
}
