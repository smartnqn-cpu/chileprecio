package com.angel.chileprecio

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.angel.chileprecio.data.MepBanks
import com.angel.chileprecio.data.RatesRepository
import com.angel.chileprecio.data.RatesSnapshot
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Persistencia real (SharedPreferences) de la elección de banco MEP en el teléfono. */
@RunWith(AndroidJUnit4::class)
class MepRepositoryInstrumentedTest {

    private lateinit var context: Context
    private val ratesPrefs by lazy { context.getSharedPreferences("rates_prefs", Context.MODE_PRIVATE) }
    private val mepPrefs by lazy { context.getSharedPreferences("mep_prefs", Context.MODE_PRIVATE) }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        ratesPrefs.edit().clear().commit()
        mepPrefs.edit().clear().commit()
    }

    @After
    fun tearDown() {
        ratesPrefs.edit().clear().commit()
        mepPrefs.edit().clear().commit()
    }

    @Test
    fun elBancoElegidoYSuValorSeConservanEntreReinicios() {
        val repo = RatesRepository(context)
        val market = repo.snapshot().usdMepMercado
        assertTrue(repo.mepSettings().isMarket)
        assertFalse(repo.snapshot().isMepManual)
        assertEquals(market, repo.snapshot().usdMep, 1e-9)

        // Galicia con valor manual.
        repo.setMepBank("galicia", null, 1950.0)
        assertEquals(1950.0, repo.snapshot().usdMep, 1e-9)
        assertEquals("Galicia (manual)", repo.snapshot().mepSource)
        assertEquals("Galicia", repo.snapshot().mepManualBank)

        // Simula reinicio: una instancia nueva lee la misma preferencia.
        val restarted = RatesRepository(context)
        assertEquals(1950.0, restarted.snapshot().usdMep, 1e-9)
        assertEquals("Galicia (manual)", restarted.snapshot().mepSource)
        assertEquals("galicia", restarted.mepSettings().activeBankId)
        assertEquals(1950.0, restarted.mepSettings().savedValue("galicia")!!, 1e-9)

        // Otro banco sin valor: vuelve a la referencia de mercado, recordando la elección.
        restarted.setMepBank("bbva", null, null)
        assertFalse(restarted.snapshot().isMepManual)
        assertEquals(market, restarted.snapshot().usdMep, 1e-9)
        assertEquals(market, restarted.snapshot().usdMepMercado, 1e-9)
        assertEquals("bbva", restarted.mepSettings().activeBankId)
        assertEquals(1950.0, restarted.mepSettings().savedValue("galicia")!!, 1e-9)

        // Galicia conserva su valor guardado al volver a elegirla.
        restarted.setMepBank("galicia", null, restarted.mepSettings().savedValue("galicia"))
        assertEquals(1950.0, restarted.snapshot().usdMep, 1e-9)

        // Banco personalizado.
        restarted.setMepBank(MepBanks.OTHER_ID, "Banco Vecinal", 2000.0)
        assertEquals("Banco Vecinal (manual)", restarted.snapshot().mepSource)
        assertEquals(2000.0, restarted.snapshot().usdMep, 1e-9)
        assertEquals("Banco Vecinal", restarted.mepSettings().activeBank().name)
        assertEquals("BANCO VECINAL", restarted.mepSettings().activeBank().badge)

        val againCustom = RatesRepository(context)
        assertEquals("Banco Vecinal (manual)", againCustom.snapshot().mepSource)
        assertEquals(2000.0, againCustom.snapshot().usdMep, 1e-9)

        // Volver a la referencia de mercado (los valores por banco quedan guardados).
        againCustom.setMepBank(MepBanks.MARKET_ID, null, null)
        assertFalse(againCustom.snapshot().isMepManual)
        assertEquals(market, againCustom.snapshot().usdMep, 1e-9)
        assertEquals(1950.0, againCustom.mepSettings().savedValue("galicia")!!, 1e-9)
        assertEquals(2000.0, againCustom.mepSettings().savedValue(MepBanks.OTHER_ID)!!, 1e-9)
    }

    @Test
    fun elValorMepDeSantanderDeLaVersionAnteriorSeMigraAEleccionDeBanco() {
        // Snapshot del formato 1.3: mepManual sin mepManualBank y sin preferencia mep_prefs.
        val legacy = RatesSnapshot.reference().copy(
            isReference = false,
            fetchedAt = 1_798_370_000_000L,
            mepManual = 1900.0,
        )
        ratesPrefs.edit().putString("snapshot_json", legacy.toJson().toString()).commit()
        mepPrefs.edit().clear().commit()

        val repo = RatesRepository(context)
        assertTrue(repo.snapshot().isMepManual)
        assertEquals(1900.0, repo.snapshot().usdMep, 1e-9)
        assertEquals("Santander (manual)", repo.snapshot().mepSource)
        assertEquals("santander", repo.mepSettings().activeBankId)
        assertEquals(1900.0, repo.mepSettings().savedValue("santander")!!, 1e-9)

        // Se persistió la migración: una nueva instancia mantiene Santander.
        val restarted = RatesRepository(context)
        assertEquals("santander", restarted.mepSettings().activeBankId)
        assertEquals(1900.0, restarted.snapshot().usdMep, 1e-9)

        // Y se puede cambiar a otro banco o al mercado.
        restarted.setMepBank(MepBanks.MARKET_ID, null, null)
        assertNull(restarted.mepSettings().manualValue())
        assertFalse(restarted.snapshot().isMepManual)
    }

    @Test
    fun losDatosInvalidosDelBancoSeRechazan() {
        val repo = RatesRepository(context)
        var rejected = false
        try {
            repo.setMepBank("banco_inventado", null, 1900.0)
        } catch (e: IllegalArgumentException) {
            rejected = true
        }
        assertTrue("Debe rechazar un banco desconocido", rejected)

        rejected = false
        try {
            repo.setMepBank("galicia", null, 5.0)
        } catch (e: IllegalArgumentException) {
            rejected = true
        }
        assertTrue("Debe rechazar un valor fuera de rango", rejected)

        rejected = false
        try {
            repo.setMepBank(MepBanks.OTHER_ID, "   ", 1900.0)
        } catch (e: IllegalArgumentException) {
            rejected = true
        }
        assertTrue("Debe exigir nombre para Otro banco", rejected)
        assertTrue(repo.mepSettings().isMarket)
        assertNull(repo.mepSettings().manualValue())

        // El JSON persistido es válido y no contiene basura.
        repo.setMepBank("galicia", null, 1900.0)
        val saved = JSONObject(mepPrefs.getString("mep_settings_json", null)!!)
        assertEquals("galicia", saved.getString("activeBankId"))
        assertEquals(1900.0, saved.getJSONObject("manualValues").getDouble("galicia"), 1e-9)
    }
}
