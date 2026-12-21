package com.mee.meetrena

import android.content.Context
import android.content.Intent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.RecyclerView
import com.mee.meetrena.databinding.ActivityHistoryBinding
import com.mee.meetrena.databinding.ItemHeaderBinding
import com.mee.meetrena.databinding.ItemMeasurementBinding
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Histórico agrupado por data. Apagar e compartilhar como texto. */
class HistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHistoryBinding
    private val store by lazy { MeasurementStore(this) }
    private val adapter by lazy { HistoryAdapter(::shareMeasurement, ::confirmDeleteOne) }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.recycler.adapter = adapter
        binding.recycler.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(this)
        binding.backButton.setOnClickListener { finish() }
        binding.settingsButton.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        binding.deleteAllButton.setOnClickListener {
            confirm(R.string.history_delete_all_confirm) {
                store.clear()
                reload()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    private fun reload() {
        val rows = buildRows(this, store.all())
        adapter.setUnit(AppPrefs.displayUnit(this))
        adapter.submit(rows)
        binding.emptyText.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        binding.deleteAllButton.visibility = if (rows.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun confirmDeleteOne(m: Measurement) {
        confirm(R.string.history_delete_one_confirm) {
            store.delete(m.id)
            reload()
        }
    }

    private fun shareMeasurement(m: Measurement) {
        val text = shareText(this, m)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.history_share_title)))
    }

    private fun confirm(messageRes: Int, onYes: () -> Unit) {
        AlertDialog.Builder(this)
            .setMessage(messageRes)
            .setPositiveButton(R.string.history_delete) { _, _ -> onYes() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /* ----------------------------------- Linhas e formato ----------------------------------- */

    sealed interface Row {
        data class Header(val title: String) : Row
        data class Item(val measurement: Measurement) : Row
    }

    class HistoryAdapter(
        private val onShare: (Measurement) -> Unit,
        private val onDelete: (Measurement) -> Unit,
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        private var rows: List<Row> = emptyList()
        private var unit: MeasureDisplayUnit = MeasureDisplayUnitMeter(1)

        fun submit(newRows: List<Row>) {
            rows = newRows
            notifyDataSetChanged()
        }

        fun setUnit(u: MeasureDisplayUnit) {
            unit = u
        }

        override fun getItemViewType(position: Int) = when (rows[position]) {
            is Row.Header -> TYPE_HEADER
            is Row.Item -> TYPE_ITEM
        }

        override fun getItemCount() = rows.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return if (viewType == TYPE_HEADER) {
                HeaderHolder(ItemHeaderBinding.inflate(inflater, parent, false))
            } else {
                ItemHolder(ItemMeasurementBinding.inflate(inflater, parent, false))
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val row = rows[position]) {
                is Row.Header -> (holder as HeaderHolder).bind(row.title)
                is Row.Item -> (holder as ItemHolder).bind(row.measurement, unit, onShare, onDelete)
            }
        }

        private class HeaderHolder(val b: ItemHeaderBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(title: String) {
                b.root.text = title
            }
        }

        private class ItemHolder(val b: ItemMeasurementBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(
                m: Measurement,
                unit: MeasureDisplayUnit,
                onShare: (Measurement) -> Unit,
                onDelete: (Measurement) -> Unit,
            ) {
                val time = DateTimeFormatter.ofPattern("HH:mm")
                    .withZone(ZoneId.systemDefault())
                    .format(Instant.ofEpochMilli(m.createdAt))
                b.itemTime.text = time
                b.itemValue.text = unit.format(m.meters)
                b.itemDetail.text = detailText(b.root.context, m)
                b.itemShare.setOnClickListener { onShare(m) }
                b.itemDelete.setOnClickListener { onDelete(m) }
            }
        }

        companion object {
            private const val TYPE_HEADER = 0
            private const val TYPE_ITEM = 1
        }
    }

    companion object {
        /** Linhas do histórico, com cabeçalho por data (mais recente primeiro). */
        fun buildRows(context: Context, measurements: List<Measurement>): List<Row> {
            val zone = ZoneId.systemDefault()
            val dateFormat = DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM 'de' yyyy", Locale.forLanguageTag("pt-BR"))
            val rows = mutableListOf<Row>()
            var currentDate: LocalDate? = null
            for (m in measurements) {
                val date = Instant.ofEpochMilli(m.createdAt).atZone(zone).toLocalDate()
                if (date != currentDate) {
                    currentDate = date
                    rows.add(Row.Header(dateFormat.format(date).replaceFirstChar { it.uppercase() }))
                }
                rows.add(Row.Item(m))
            }
            return rows
        }

        /** Texto para compartilhar uma medição. */
        fun shareText(context: Context, m: Measurement): String {
            val unit = AppPrefs.displayUnit(context)
            val stamp = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
                .withZone(ZoneId.systemDefault())
                .format(Instant.ofEpochMilli(m.createdAt))
            return buildString {
                append("meeTrena · ").append(stamp).append('\n')
                append("Medida: ").append(unit.format(m.meters)).append('\n')
                append(detailText(context, m))
            }
        }

        private fun detailText(context: Context, m: Measurement): String {
            val real = m.realCm ?: return context.getString(R.string.history_real_none)
            val errCm = MeasureMath.errorCm(m.meters, real)
            val errPct = MeasureMath.errorPercent(m.meters, real) ?: 0.0
            return String.format(
                Locale.forLanguageTag("pt-BR"),
                "Trena: %.0f cm · erro %+.1f cm (%+.2f %%)",
                real, errCm, errPct
            )
        }
    }
}
