package com.angel.chileprecio.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.angel.chileprecio.logic.Currency

class LogDb(context: Context) : SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE (
                $C_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $C_CREATED INTEGER NOT NULL,
                $C_SOURCE TEXT NOT NULL,
                $C_PURCHASED INTEGER NOT NULL DEFAULT 0,
                $C_CURRENCY TEXT NOT NULL,
                $C_AMOUNT REAL NOT NULL,
                $C_CLP REAL,
                $C_USD REAL,
                $C_ARS_TARJETA REAL,
                $C_ARS_OFICIAL REAL,
                $C_ARS_MEP REAL,
                $C_CLP_TARJETA REAL,
                $C_CLP_OFICIAL REAL,
                $C_CLP_MEP REAL,
                $C_USD_TARJETA REAL,
                $C_USD_OFICIAL REAL,
                $C_USD_MEP REAL,
                $C_RATE_CLP REAL NOT NULL,
                $C_RATE_OFICIAL REAL NOT NULL,
                $C_RATE_TARJETA REAL NOT NULL,
                $C_RATE_MEP REAL NOT NULL DEFAULT 0,
                $C_MEP_SOURCE TEXT,
                $C_RATES_AT INTEGER NOT NULL,
                $C_RATES_SOURCE TEXT NOT NULL,
                $C_CODE_RAW TEXT,
                $C_CODE_FORMAT TEXT,
                $C_LAT REAL,
                $C_LNG REAL,
                $C_ACCURACY REAL,
                $C_LOC_TIME INTEGER,
                $C_PLACE TEXT,
                $C_ADDRESS TEXT,
                $C_GEOCODED_AT INTEGER,
                $C_LOC_STATUS TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_logs_created ON $TABLE ($C_CREATED DESC)")
        db.execSQL("CREATE INDEX idx_logs_pending ON $TABLE ($C_LOC_STATUS)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            // Migración 1.1 -> 1.2: columnas para el dólar MEP (las filas viejas quedan con 0 / NULL).
            db.execSQL("ALTER TABLE $TABLE ADD COLUMN $C_ARS_MEP REAL")
            db.execSQL("ALTER TABLE $TABLE ADD COLUMN $C_CLP_MEP REAL")
            db.execSQL("ALTER TABLE $TABLE ADD COLUMN $C_USD_MEP REAL")
            db.execSQL("ALTER TABLE $TABLE ADD COLUMN $C_RATE_MEP REAL NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE $TABLE ADD COLUMN $C_MEP_SOURCE TEXT")
        }
        if (oldVersion < 3) {
            // Migración 1.2 -> 1.3: tildar consultas como compradas.
            db.execSQL("ALTER TABLE $TABLE ADD COLUMN $C_PURCHASED INTEGER NOT NULL DEFAULT 0")
        }
    }

    fun insert(log: PriceLog): Long {
        val values = ContentValues().apply {
            put(C_CREATED, log.createdAt)
            put(C_SOURCE, log.source)
            put(C_PURCHASED, if (log.purchased) 1 else 0)
            put(C_CURRENCY, log.inputCurrency.code)
            put(C_AMOUNT, log.inputAmount)
            put(C_CLP, log.clp)
            put(C_USD, log.usd)
            put(C_ARS_TARJETA, log.arsTarjeta)
            put(C_ARS_OFICIAL, log.arsOficial)
            put(C_ARS_MEP, log.arsMep)
            put(C_CLP_TARJETA, log.clpTarjeta)
            put(C_CLP_OFICIAL, log.clpOficial)
            put(C_CLP_MEP, log.clpMep)
            put(C_USD_TARJETA, log.usdTarjeta)
            put(C_USD_OFICIAL, log.usdOficial)
            put(C_USD_MEP, log.usdMep)
            put(C_RATE_CLP, log.rateUsdClp)
            put(C_RATE_OFICIAL, log.rateOficial)
            put(C_RATE_TARJETA, log.rateTarjeta)
            put(C_RATE_MEP, log.rateMep)
            put(C_MEP_SOURCE, log.mepSource)
            put(C_RATES_AT, log.ratesFetchedAt)
            put(C_RATES_SOURCE, log.ratesSource)
            put(C_CODE_RAW, log.barcodeRaw)
            put(C_CODE_FORMAT, log.barcodeFormat)
            put(C_LAT, log.lat)
            put(C_LNG, log.lng)
            put(C_ACCURACY, log.accuracy)
            put(C_LOC_TIME, log.locationTime)
            put(C_PLACE, log.placeName)
            put(C_ADDRESS, log.placeAddress)
            put(C_GEOCODED_AT, log.geocodedAt)
            put(C_LOC_STATUS, log.locationStatus)
        }
        return writableDatabase.insertOrThrow(TABLE, null, values)
    }

    fun getAll(): List<PriceLog> {
        val result = ArrayList<PriceLog>()
        readableDatabase.query(TABLE, null, null, null, null, null, "$C_CREATED DESC, $C_ID DESC").use { c ->
            while (c.moveToNext()) result.add(c.toLog())
        }
        return result
    }

    fun pendingGeocode(limit: Int): List<PriceLog> {
        val result = ArrayList<PriceLog>()
        readableDatabase.query(
            TABLE, null,
            "$C_LAT IS NOT NULL AND $C_LNG IS NOT NULL AND $C_LOC_STATUS = ?",
            arrayOf(LocationStatus.PENDING), null, null, "$C_CREATED ASC", limit.toString()
        ).use { c ->
            while (c.moveToNext()) result.add(c.toLog())
        }
        return result
    }

    fun countPendingGeocode(): Int {
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM $TABLE WHERE $C_LAT IS NOT NULL AND $C_LNG IS NOT NULL AND $C_LOC_STATUS = ?",
            arrayOf(LocationStatus.PENDING)
        ).use { c -> return if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    fun updateGeocode(id: Long, status: String, placeName: String?, address: String?, geocodedAt: Long?) {
        val values = ContentValues().apply {
            put(C_LOC_STATUS, status)
            put(C_PLACE, placeName)
            put(C_ADDRESS, address)
            put(C_GEOCODED_AT, geocodedAt)
        }
        writableDatabase.update(TABLE, values, "$C_ID = ?", arrayOf(id.toString()))
    }

    fun updatePurchased(id: Long, purchased: Boolean) {
        val values = ContentValues().apply { put(C_PURCHASED, if (purchased) 1 else 0) }
        writableDatabase.update(TABLE, values, "$C_ID = ?", arrayOf(id.toString()))
    }

    fun delete(id: Long) {
        writableDatabase.delete(TABLE, "$C_ID = ?", arrayOf(id.toString()))
    }

    fun clear() {
        writableDatabase.delete(TABLE, null, null)
    }

    private fun Cursor.toLog(): PriceLog = PriceLog(
        id = getLong(getColumnIndexOrThrow(C_ID)),
        createdAt = getLong(getColumnIndexOrThrow(C_CREATED)),
        source = getString(getColumnIndexOrThrow(C_SOURCE)),
        purchased = getInt(getColumnIndexOrThrow(C_PURCHASED)) != 0,
        inputCurrency = Currency.fromCode(getString(getColumnIndexOrThrow(C_CURRENCY))),
        inputAmount = getDouble(getColumnIndexOrThrow(C_AMOUNT)),
        clp = getNullableDouble(C_CLP),
        usd = getNullableDouble(C_USD),
        arsTarjeta = getNullableDouble(C_ARS_TARJETA),
        arsOficial = getNullableDouble(C_ARS_OFICIAL),
        arsMep = getNullableDouble(C_ARS_MEP),
        clpTarjeta = getNullableDouble(C_CLP_TARJETA),
        clpOficial = getNullableDouble(C_CLP_OFICIAL),
        clpMep = getNullableDouble(C_CLP_MEP),
        usdTarjeta = getNullableDouble(C_USD_TARJETA),
        usdOficial = getNullableDouble(C_USD_OFICIAL),
        usdMep = getNullableDouble(C_USD_MEP),
        rateUsdClp = getDouble(getColumnIndexOrThrow(C_RATE_CLP)),
        rateOficial = getDouble(getColumnIndexOrThrow(C_RATE_OFICIAL)),
        rateTarjeta = getDouble(getColumnIndexOrThrow(C_RATE_TARJETA)),
        rateMep = getDouble(getColumnIndexOrThrow(C_RATE_MEP)),
        mepSource = getNullableString(C_MEP_SOURCE),
        ratesFetchedAt = getLong(getColumnIndexOrThrow(C_RATES_AT)),
        ratesSource = getString(getColumnIndexOrThrow(C_RATES_SOURCE)),
        barcodeRaw = getNullableString(C_CODE_RAW),
        barcodeFormat = getNullableString(C_CODE_FORMAT),
        lat = getNullableDouble(C_LAT),
        lng = getNullableDouble(C_LNG),
        accuracy = getNullableDouble(C_ACCURACY)?.toFloat(),
        locationTime = getNullableLong(C_LOC_TIME),
        placeName = getNullableString(C_PLACE),
        placeAddress = getNullableString(C_ADDRESS),
        geocodedAt = getNullableLong(C_GEOCODED_AT),
        locationStatus = getString(getColumnIndexOrThrow(C_LOC_STATUS)),
    )

    private fun Cursor.getNullableDouble(col: String): Double? {
        val i = getColumnIndexOrThrow(col)
        return if (isNull(i)) null else getDouble(i)
    }

    private fun Cursor.getNullableLong(col: String): Long? {
        val i = getColumnIndexOrThrow(col)
        return if (isNull(i)) null else getLong(i)
    }

    private fun Cursor.getNullableString(col: String): String? {
        val i = getColumnIndexOrThrow(col)
        return if (isNull(i)) null else getString(i)
    }

    companion object {
        private const val DB_NAME = "chileprecio_logs.db"
        private const val DB_VERSION = 3
        private const val TABLE = "logs"

        private const val C_ID = "id"
        private const val C_CREATED = "created_at"
        private const val C_SOURCE = "source"
        private const val C_PURCHASED = "purchased"
        private const val C_CURRENCY = "input_currency"
        private const val C_AMOUNT = "input_amount"
        private const val C_CLP = "clp"
        private const val C_USD = "usd"
        private const val C_ARS_TARJETA = "ars_tarjeta"
        private const val C_ARS_OFICIAL = "ars_oficial"
        private const val C_ARS_MEP = "ars_mep"
        private const val C_CLP_TARJETA = "clp_tarjeta"
        private const val C_CLP_OFICIAL = "clp_oficial"
        private const val C_CLP_MEP = "clp_mep"
        private const val C_USD_TARJETA = "usd_tarjeta"
        private const val C_USD_OFICIAL = "usd_oficial"
        private const val C_USD_MEP = "usd_mep"
        private const val C_RATE_CLP = "rate_usd_clp"
        private const val C_RATE_OFICIAL = "rate_oficial"
        private const val C_RATE_TARJETA = "rate_tarjeta"
        private const val C_RATE_MEP = "rate_mep"
        private const val C_MEP_SOURCE = "mep_source"
        private const val C_RATES_AT = "rates_fetched_at"
        private const val C_RATES_SOURCE = "rates_source"
        private const val C_CODE_RAW = "barcode_raw"
        private const val C_CODE_FORMAT = "barcode_format"
        private const val C_LAT = "lat"
        private const val C_LNG = "lng"
        private const val C_ACCURACY = "accuracy"
        private const val C_LOC_TIME = "location_time"
        private const val C_PLACE = "place_name"
        private const val C_ADDRESS = "place_address"
        private const val C_GEOCODED_AT = "geocoded_at"
        private const val C_LOC_STATUS = "location_status"
    }
}
