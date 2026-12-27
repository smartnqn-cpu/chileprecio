package com.angel.chileprecio

import android.app.Application
import com.angel.chileprecio.data.LogRepository
import com.angel.chileprecio.data.RatesRepository
import com.angel.chileprecio.data.UpdateScheduler

class ChilePrecioApp : Application() {

    lateinit var ratesRepository: RatesRepository
        private set
    lateinit var logRepository: LogRepository
        private set

    override fun onCreate() {
        super.onCreate()
        ratesRepository = RatesRepository(this)
        logRepository = LogRepository(this)
        UpdateScheduler.ensureScheduled(this)
    }
}
