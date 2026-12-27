package com.angel.chileprecio

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.angel.chileprecio.data.LocationStatus
import com.angel.chileprecio.data.LogSource
import com.angel.chileprecio.data.PriceLog
import com.angel.chileprecio.data.summaryMain
import com.angel.chileprecio.data.summarySecondary
import com.angel.chileprecio.databinding.ItemLogBinding
import com.angel.chileprecio.logic.Fmt

class LogAdapter(
    private val onClick: (PriceLog) -> Unit,
    private val onPurchasedChanged: (PriceLog, Boolean) -> Unit,
) : RecyclerView.Adapter<LogAdapter.LogVH>() {

    private val items = ArrayList<PriceLog>()

    fun submit(newItems: List<PriceLog>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LogVH {
        val binding = ItemLogBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return LogVH(binding)
    }

    override fun onBindViewHolder(holder: LogVH, position: Int) {
        holder.bind(items[position])
    }

    inner class LogVH(private val b: ItemLogBinding) : RecyclerView.ViewHolder(b.root) {

        fun bind(log: PriceLog) {
            val context = b.root.context
            b.tvSource.text = LogSource.label(log.source)
            b.tvDate.text = Fmt.dateTime(log.createdAt)
            b.tvInput.text = Fmt.money(log.inputAmount, log.inputCurrency)
            b.tvMain.text = log.summaryMain()
            b.tvSecondary.text = log.summarySecondary()

            // Tilde de comprada: se actualiza sin disparar el listener al reciclar la vista.
            b.cbPurchased.setOnCheckedChangeListener(null)
            b.cbPurchased.isChecked = log.purchased
            b.cbPurchased.setOnCheckedChangeListener { _, checked ->
                if (checked != log.purchased) onPurchasedChanged(log, checked)
            }

            // La tarjeta comprada se destaca con borde y fondo teal suave.
            val density = context.resources.displayMetrics.density
            if (log.purchased) {
                b.root.strokeColor = ContextCompat.getColor(context, R.color.primary)
                b.root.strokeWidth = (1.5f * density + 0.5f).toInt()
                b.root.setCardBackgroundColor(ContextCompat.getColor(context, R.color.surface_2))
            } else {
                b.root.strokeColor = ContextCompat.getColor(context, R.color.stroke_soft)
                b.root.strokeWidth = (1f * density + 0.5f).toInt()
                b.root.setCardBackgroundColor(ContextCompat.getColor(context, R.color.surface))
            }

            val coords = if (log.hasCoordinates) Fmt.coords(log.lat!!, log.lng!!) else null
            var placeColor = ContextCompat.getColor(context, R.color.text_primary)
            when (log.locationStatus) {
                LocationStatus.RESOLVED -> {
                    b.tvPlace.text = log.placeName ?: log.placeAddress ?: "Lugar identificado"
                    b.tvPlaceSub.text = log.placeAddress ?: coords ?: "Lugar identificado"
                }

                LocationStatus.PENDING -> {
                    b.tvPlace.text = "Buscando nombre del lugar…"
                    b.tvPlaceSub.text = listOfNotNull(coords, "se resuelve al conectarte a Wi-Fi").joinToString(" · ")
                    placeColor = ContextCompat.getColor(context, R.color.warning)
                }

                LocationStatus.NOT_FOUND -> {
                    b.tvPlace.text = "Sin dirección"
                    b.tvPlaceSub.text = listOfNotNull(coords, "solo coordenadas").joinToString(" · ")
                }

                LocationStatus.NO_PERMISSION -> {
                    b.tvPlace.text = "Sin ubicación"
                    b.tvPlaceSub.text = "No se dio permiso de ubicación al guardar"
                    placeColor = ContextCompat.getColor(context, R.color.text_secondary)
                }

                LocationStatus.NO_SIGNAL -> {
                    b.tvPlace.text = "Sin ubicación"
                    b.tvPlaceSub.text = "No hubo señal de ubicación al guardar"
                    placeColor = ContextCompat.getColor(context, R.color.text_secondary)
                }

                else -> {
                    b.tvPlace.text = "Sin ubicación"
                    b.tvPlaceSub.text = coords ?: "—"
                    placeColor = ContextCompat.getColor(context, R.color.text_secondary)
                }
            }
            b.tvPlace.setTextColor(placeColor)

            if (log.barcodeRaw.isNullOrBlank()) {
                b.tvCode.visibility = View.GONE
            } else {
                b.tvCode.visibility = View.VISIBLE
                val fmt = log.barcodeFormat?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""
                b.tvCode.text = "Código: ${log.barcodeRaw}$fmt"
            }

            b.root.setOnClickListener { onClick(log) }
        }
    }
}
