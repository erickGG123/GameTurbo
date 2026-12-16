package com.gameturbo.app

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton

class GamePickerActivity : AppCompatActivity() {

    data class AppEntry(
        val label: String,
        val packageName: String,
        val isGame: Boolean,
        var selected: Boolean
    )

    private lateinit var adapter: AppsAdapter
    private lateinit var tvLoading: TextView
    private lateinit var rvApps: RecyclerView
    private lateinit var etSearch: EditText
    private val allApps = mutableListOf<AppEntry>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_game_picker)

        tvLoading = findViewById(R.id.tvLoading)
        rvApps = findViewById(R.id.rvApps)
        etSearch = findViewById(R.id.etSearch)
        val btnSave = findViewById<MaterialButton>(R.id.btnSaveGames)

        adapter = AppsAdapter(mutableListOf())
        rvApps.layoutManager = LinearLayoutManager(this)
        rvApps.adapter = adapter

        btnSave.setOnClickListener { saveSelection() }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                filterApps(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        loadApps()
    }

    private fun loadApps() {
        tvLoading.visibility = View.VISIBLE
        Thread {
            val pm = packageManager
            val selected = Prefs.getSelectedGames(this)
            val intent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolved = pm.queryIntentActivities(intent, 0)
            val seen = HashSet<String>()
            val list = mutableListOf<AppEntry>()
            for (ri in resolved) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (!seen.add(pkg)) continue
                if (pkg == packageName) continue
                val appInfo = try {
                    pm.getApplicationInfo(pkg, 0)
                } catch (_: Exception) {
                    null
                }
                val isGame = isGameApp(appInfo)
                val label = try {
                    ri.loadLabel(pm).toString()
                } catch (_: Exception) {
                    pkg
                }
                list.add(
                    AppEntry(
                        label = label,
                        packageName = pkg,
                        isGame = isGame,
                        selected = selected.contains(pkg)
                    )
                )
            }
            list.sortWith(compareByDescending<AppEntry> { it.isGame }.thenBy { it.label.lowercase() })

            runOnUiThread {
                allApps.clear()
                allApps.addAll(list)
                adapter.submit(list.toList())
                tvLoading.visibility = View.GONE
                if (list.isEmpty()) {
                    tvLoading.visibility = View.VISIBLE
                    tvLoading.text = getString(R.string.no_apps_found)
                }
            }
        }.start()
    }

    private fun isGameApp(appInfo: ApplicationInfo?): Boolean {
        if (appInfo == null) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (appInfo.category == ApplicationInfo.CATEGORY_GAME) return true
        }
        // Heuristic fallback: some older packages use GAME flag.
        @Suppress("DEPRECATION")
        val flags = appInfo.flags
        return (flags and ApplicationInfo.FLAG_IS_GAME) != 0
    }

    private fun filterApps(query: String) {
        val q = query.trim().lowercase()
        val filtered = if (q.isEmpty()) {
            allApps.toList()
        } else {
            allApps.filter {
                it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }
        }
        adapter.submit(filtered)
    }

    private fun saveSelection() {
        val selected = allApps.filter { it.selected }.map { it.packageName }.toSet()
        Prefs.setSelectedGames(this, selected)
        Toast.makeText(this, "Lista salva (${selected.size} app(s) marcados).", Toast.LENGTH_SHORT).show()
        finish()
    }

    private inner class AppsAdapter(
        private var items: List<AppEntry>
    ) : RecyclerView.Adapter<AppsAdapter.VH>() {

        fun submit(newItems: List<AppEntry>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false)
            return VH(v)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.tvName.text = item.label
            holder.tvPkg.text = item.packageName
            if (item.isGame) {
                holder.tvBadge.visibility = View.VISIBLE
                holder.tvBadge.text = "Detectado como jogo pelo sistema"
            } else {
                holder.tvBadge.visibility = View.GONE
            }

            try {
                holder.imgIcon.setImageDrawable(packageManager.getApplicationIcon(item.packageName))
            } catch (_: Exception) {
                holder.imgIcon.setImageResource(android.R.drawable.sym_def_app_icon)
            }

            holder.cb.setOnCheckedChangeListener(null)
            holder.cb.isChecked = item.selected
            holder.cb.setOnCheckedChangeListener { _, isChecked ->
                item.selected = isChecked
            }
            holder.itemView.setOnClickListener {
                holder.cb.isChecked = !holder.cb.isChecked
            }
        }

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val imgIcon: ImageView = v.findViewById(R.id.imgIcon)
            val tvName: TextView = v.findViewById(R.id.tvAppName)
            val tvPkg: TextView = v.findViewById(R.id.tvPackage)
            val tvBadge: TextView = v.findViewById(R.id.tvBadge)
            val cb: CheckBox = v.findViewById(R.id.cbSelected)
        }
    }
}
