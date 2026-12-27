package com.angel.chileprecio.location

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface GeocodeResult {
    data class Found(val placeName: String, val address: String) : GeocodeResult
    data object NotFound : GeocodeResult
    data object Retry : GeocodeResult
}

/**
 * Convierte coordenadas en un lugar legible usando el geocodificador del sistema.
 * El geocodificador inverso de Android necesita conexión a internet, por eso se reintenta
 * cuando hay Wi-Fi.
 */
object GeocodeHelper {

    suspend fun reverse(context: Context, lat: Double, lng: Double): GeocodeResult {
        if (!Geocoder.isPresent()) return GeocodeResult.NotFound
        val geocoder = Geocoder(context.applicationContext, Locale("es", "CL"))
        val addresses: List<Address>? = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                withTimeoutOrNull(10_000L) { geocodeAsync(geocoder, lat, lng) }
            } else {
                withContext(Dispatchers.IO) {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocation(lat, lng, 1)
                }
            }
        } catch (e: IOException) {
            return GeocodeResult.Retry
        } catch (e: IllegalArgumentException) {
            return GeocodeResult.NotFound
        } catch (e: Exception) {
            return GeocodeResult.Retry
        }

        val first = addresses?.firstOrNull() ?: return GeocodeResult.NotFound
        val (place, address) = describe(first)
        return GeocodeResult.Found(placeName = place, address = address)
    }

    private suspend fun geocodeAsync(geocoder: Geocoder, lat: Double, lng: Double): List<Address>? =
        suspendCancellableCoroutine { cont ->
            try {
                geocoder.getFromLocation(lat, lng, 1, object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) {
                        if (cont.isActive) cont.resume(addresses)
                    }

                    override fun onError(errorMessage: String?) {
                        if (cont.isActive) cont.resumeWithException(IOException(errorMessage ?: "Geocoder sin respuesta"))
                    }
                })
            } catch (e: Exception) {
                if (cont.isActive) cont.resumeWithException(e)
            }
        }

    private fun describe(address: Address): Pair<String, String> {
        val feature = address.featureName?.trim().orEmpty()
        val street = address.thoroughfare?.trim().orEmpty()
        val venue = feature.takeIf {
            it.length >= 3 &&
                !it.equals(street, ignoreCase = true) &&
                !it.matches(Regex("[0-9]+"))
        }
        val locality = sequenceOf(address.locality, address.subAdminArea, address.adminArea)
            .mapNotNull { it?.trim() }
            .firstOrNull { it.isNotEmpty() }
        val fullAddress = address.getAddressLine(0)?.trim().orEmpty().ifEmpty {
            listOfNotNull(
                address.thoroughfare,
                address.subThoroughfare,
                address.locality,
                address.adminArea,
                address.countryName,
            ).joinToString(", ")
        }.trim()
        val place = listOfNotNull(venue, locality).distinctBy { it.lowercase() }.joinToString(", ")
            .ifBlank { fullAddress.ifBlank { "Ubicación registrada" } }
        return place to fullAddress
    }
}
