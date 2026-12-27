package com.angel.chileprecio

import com.angel.chileprecio.data.MepBanks
import com.angel.chileprecio.data.MepSettings
import com.angel.chileprecio.data.RatesSnapshot
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MepBanksTest {

    @Test
    fun `el catalogo ofrece mercado varios bancos y otro banco sin duplicados`() {
        val labels = MepBanks.dropdownLabels()
        assertEquals(MepBanks.MARKET.name, labels.first())
        assertEquals(MepBanks.OTHER_LABEL, labels.last())
        assertTrue(MepBanks.PRESETS.size >= 15)
        assertTrue(MepBanks.PRESETS.map { it.id }.toSet().size == MepBanks.PRESETS.size)
        assertTrue(MepBanks.PRESETS.map { it.name }.toSet().size == MepBanks.PRESETS.size)
        assertEquals("Santander", MepBanks.byId("santander")?.name)
        assertEquals("Galicia", MepBanks.byId("galicia")?.name)
        assertEquals("BBVA", MepBanks.byId("bbva")?.name)
        assertEquals("Banco Nación", MepBanks.byId("nacion")?.name)

        // Cada etiqueta del desplegable vuelve a su id.
        for (label in labels) {
            val id = MepBanks.idForLabel(label)
            assertTrue("Id desconocido para $label", MepBanks.isKnown(id))
        }
        assertEquals(MepBanks.MARKET_ID, MepBanks.idForLabel(MepBanks.MARKET.name))
        assertEquals(MepBanks.OTHER_ID, MepBanks.idForLabel(MepBanks.OTHER_LABEL))
        assertEquals("galicia", MepBanks.idForLabel("Galicia"))
        assertEquals(MepBanks.MARKET_ID, MepBanks.idForLabel("Etiqueta inexistente"))
        assertFalse(MepBanks.isKnown("banco_inventado"))
    }

    @Test
    fun `otro banco usa el nombre elegido y un badge corto`() {
        val bank = MepBanks.customBank("  Banco Comunitario del Sur  ")
        assertEquals(MepBanks.OTHER_ID, bank.id)
        assertEquals("Banco Comunitario del Sur", bank.name)
        assertTrue(bank.badge.length <= 18)
        assertEquals("BANCO COMUNITARIO", bank.badge)

        assertEquals(MepBanks.OTHER_DEFAULT_NAME, MepBanks.customBank("   ").name)
        assertEquals(MepBanks.OTHER_LABEL, MepBanks.labelFor(bank))
    }

    @Test
    fun `por defecto se usa la referencia de mercado`() {
        val settings = MepSettings()
        assertTrue(settings.isMarket)
        assertEquals(MepBanks.MARKET_ID, settings.activeBank().id)
        assertNull(settings.manualValue())
        assertFalse(settings.usesManual)
        assertNull(settings.savedValue("santander"))
    }

    @Test
    fun `cada banco recuerda su valor y si no tiene vuelve al mercado`() {
        val values = mapOf("santander" to 1900.0)
        val santander = MepSettings(activeBankId = "santander", manualValues = values)
        assertEquals("Santander", santander.activeBank().name)
        assertEquals(1900.0, santander.manualValue()!!, 0.0)
        assertTrue(santander.usesManual)
        assertEquals("SANTANDER", santander.activeBank().badge)

        // Galicia elegido sin valor cargado: se usa el respaldo de mercado.
        val galicia = MepSettings(activeBankId = "galicia", manualValues = values)
        assertEquals("Galicia", galicia.activeBank().name)
        assertNull(galicia.manualValue())
        assertFalse(galicia.usesManual)
        assertEquals(1900.0, galicia.savedValue("santander")!!, 0.0)

        // Al volver a Santander sigue estando su valor guardado.
        val again = galicia.copy(activeBankId = "santander")
        assertEquals(1900.0, again.manualValue()!!, 0.0)

        // El mercado nunca usa un valor manual aunque haya valores guardados.
        val market = santander.copy(activeBankId = MepBanks.MARKET_ID)
        assertNull(market.manualValue())
        assertFalse(market.usesManual)
        assertEquals(1900.0, market.savedValue("santander")!!, 0.0)
    }

    @Test
    fun `la preferencia MEP se guarda y se restaura desde JSON`() {
        val original = MepSettings(
            activeBankId = MepBanks.OTHER_ID,
            customName = "Banco Vecinal",
            manualValues = mapOf("santander" to 1910.0, MepBanks.OTHER_ID to 1895.5),
        )
        val restored = MepSettings.fromJson(original.toJson().toString())!!
        assertEquals(original, restored)
        assertEquals("Banco Vecinal", restored.activeBank().name)
        assertEquals(1895.5, restored.manualValue()!!, 0.0)
        assertEquals(1910.0, restored.savedValue("santander")!!, 0.0)

        // JSON viejo o incompleto: vuelve a mercado; ids y valores inválidos se descartan.
        assertNull(MepSettings.fromJson(null))
        assertNull(MepSettings.fromJson("no es json"))
        val dirty = JSONObject().apply {
            put("activeBankId", "banco_inventado")
            put("customName", "X")
            put("manualValues", JSONObject().apply {
                put("santander", -5.0)
                put("galicia", 1900.0)
                put("desconocido", 1800.0)
                put(MepBanks.MARKET_ID, 1700.0)
            })
        }
        val clean = MepSettings.fromJson(dirty)
        assertTrue(clean.isMarket)
        assertNull(clean.savedValue("santander"))
        assertEquals(1900.0, clean.savedValue("galicia")!!, 0.0)
        assertNull(clean.savedValue("desconocido"))
        assertNull(clean.savedValue(MepBanks.MARKET_ID))

        // "Otro banco" sin nombre no es válido: vuelve a mercado.
        val otherWithoutName = JSONObject().apply {
            put("activeBankId", MepBanks.OTHER_ID)
            put("customName", "   ")
        }
        assertTrue(MepSettings.fromJson(otherWithoutName).isMarket)
    }

    @Test
    fun `el snapshot identifica el banco manual y conserva compatibilidad con Santander`() {
        val base = RatesSnapshot.reference()
        val galicia = base.copy(mepManual = 1850.0, mepManualBank = "Galicia")
        assertEquals("Galicia (manual)", galicia.mepSource)
        assertTrue(galicia.isMepManual)

        val restored = RatesSnapshot.fromJson(galicia.toJson())
        assertEquals("Galicia", restored.mepManualBank)
        assertEquals("Galicia (manual)", restored.mepSource)
        assertEquals(1850.0, restored.usdMep, 0.0)

        // Snapshots anteriores sin "mepManualBank": el banco por defecto era Santander.
        val legacyJson = JSONObject(galicia.toJson().toString()).apply { remove("mepManualBank") }
        val legacy = RatesSnapshot.fromJson(legacyJson)
        assertNull(legacy.mepManualBank)
        assertEquals("Santander (manual)", legacy.mepSource)

        // Sin valor manual se usa la fuente de mercado aunque quede un nombre viejo.
        val automatic = galicia.copy(mepManual = null)
        assertFalse(automatic.isMepManual)
        assertEquals(base.mepMercadoSource, automatic.mepSource)
    }
}
