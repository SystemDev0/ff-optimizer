package com.example.ffoptimizer

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    companion object {
        // Cambia esta URL por la de tu guia.json publicado (por ejemplo, en GitHub raw).
        private const val GUIA_URL = "https://raw.githubusercontent.com/TU_USUARIO/ff-optimizer-datos/main/guia.json"
        private const val TEMP_ALTA = 40.0
        private val ESTILOS = listOf("aguante" to "Aguante", "rusher" to "Rusher", "precision" to "Precisión")
    }

    private lateinit var txtDevice: TextView
    private lateinit var txtBanner: TextView
    private lateinit var txtRam: TextView
    private lateinit var progRam: ProgressBar
    private lateinit var txtTemp: TextView
    private lateinit var progTemp: ProgressBar
    private lateinit var txtBat: TextView
    private lateinit var progBat: ProgressBar
    private lateinit var txtConsejo: TextView
    private lateinit var txtTemporada: TextView
    private lateinit var txtModos: TextView
    private lateinit var spnEstilo: Spinner
    private lateinit var layoutPersonajes: LinearLayout
    private lateinit var edtGeneral: EditText
    private lateinit var edtMira: EditText
    private lateinit var edtMiraPrecision: EditText

    private val prefs by lazy { getSharedPreferences("ff_prefs", Context.MODE_PRIVATE) }
    private var guia: JSONObject = JSONObject()
    private var batteryTempC: Double? = null
    private var batteryLevel: Int? = null

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            val tenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)
            batteryTempC = if (tenths > 0) tenths / 10.0 else null
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            batteryLevel = if (level >= 0 && scale > 0) (level * 100) / scale else null
            renderStatus()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        txtDevice = findViewById(R.id.txtDevice)
        txtBanner = findViewById(R.id.txtBanner)
        txtRam = findViewById(R.id.txtRam)
        progRam = findViewById(R.id.progRam)
        txtTemp = findViewById(R.id.txtTemp)
        progTemp = findViewById(R.id.progTemp)
        txtBat = findViewById(R.id.txtBat)
        progBat = findViewById(R.id.progBat)
        txtConsejo = findViewById(R.id.txtConsejo)
        txtTemporada = findViewById(R.id.txtTemporada)
        txtModos = findViewById(R.id.txtModos)
        spnEstilo = findViewById(R.id.spnEstilo)
        layoutPersonajes = findViewById(R.id.layoutPersonajes)
        edtGeneral = findViewById(R.id.edtGeneral)
        edtMira = findViewById(R.id.edtMira)
        edtMiraPrecision = findViewById(R.id.edtMiraPrecision)

        txtDevice.text = "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}"

        spnEstilo.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            ESTILOS.map { it.second }
        ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        spnEstilo.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                renderHabilidades()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        findViewById<Button>(R.id.btnRevisar).setOnClickListener { renderStatus() }
        findViewById<Button>(R.id.btnEnergia).setOnClickListener { abrirAjustesEnergia() }
        findViewById<Button>(R.id.btnSave).setOnClickListener { guardarSensibilidades() }

        guia = cargarGuia()
        renderGuia()
        cargarSensibilidades()
        checkUpdates()
    }

    override fun onResume() {
        super.onResume()
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        renderStatus()
    }

    override fun onPause() {
        super.onPause()
        try {
            unregisterReceiver(batteryReceiver)
        } catch (_: IllegalArgumentException) {
            // Ya estaba desregistrado
        }
    }

    private fun renderStatus() {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        val totalGb = memInfo.totalMem / 1_073_741_824.0
        val libreGb = memInfo.availMem / 1_073_741_824.0
        val gama = gamaPorRam(totalGb)

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val ahorro = pm.isPowerSaveMode

        @Suppress("DEPRECATION")
        val refresh = windowManager.defaultDisplay.refreshRate.roundToInt()

        txtRam.text = "RAM libre: %.1f de %.1f GB".format(libreGb, totalGb)
        progRam.progress = ((libreGb / totalGb) * 100).roundToInt().coerceIn(0, 100)

        val temp = batteryTempC
        txtTemp.text = "Temperatura: " + (temp?.let { "%.1f °C".format(it) } ?: "no disponible")
        progTemp.progress = temp?.let { ((it - 20.0) / 30.0 * 100).roundToInt().coerceIn(0, 100) } ?: 0

        val nivel = batteryLevel
        txtBat.text = "Batería: " + (nivel?.let { "$it %" } ?: "no disponible")
        progBat.progress = nivel ?: 0

        txtConsejo.text = when {
            ahorro -> "Desactiva el ahorro de energía antes de entrar a la partida."
            libreGb < 1.0 -> "Tienes poca RAM libre. Cierra apps en segundo plano antes de jugar."
            temp != null && temp >= TEMP_ALTA -> "La batería está caliente. Espera a que baje antes de jugar."
            refresh < 60 -> "Tu pantalla va a 60 Hz o menos; los FPS altos no se van a notar."
            else -> "Todo listo. Para tu gama $gama: ${recomendacionGrafica(gama)}"
        }
    }

    private fun gamaPorRam(totalGb: Double): String = when {
        totalGb < 4.0 -> "baja"
        totalGb < 6.0 -> "media"
        totalGb < 8.0 -> "alta"
        else -> "premium"
    }

    private fun recomendacionGrafica(gama: String): String = when (gama) {
        "baja" -> "gráficos en calidad baja o estándar y FPS en 30 o 45."
        "media" -> "gráficos en calidad estándar y FPS en 45 o 60, según aguante tu celular."
        "alta" -> "gráficos en calidad alta y FPS en 60. Si notas lag, baja un nivel."
        else -> "gráficos en calidad alta o máxima y FPS en 60. Si se calienta, baja un nivel."
    }

    private fun cargarGuia(): JSONObject {
        val cache = prefs.getString("guia_cache", null)
        return try {
            JSONObject(cache ?: assets.open("guia.json").bufferedReader().use { it.readText() })
        } catch (_: Exception) {
            JSONObject()
        }
    }

    private fun renderGuia() {
        txtTemporada.text = guia.optString("temporada", "Sin datos de temporada")

        val modos = guia.optJSONArray("modos") ?: JSONArray()
        txtModos.text = (0 until modos.length()).joinToString("\n") { i ->
            val m = modos.getJSONObject(i)
            "• ${m.optString("nombre")}: ${m.optString("descripcion")}"
        }

        renderHabilidades()
    }

    private fun renderHabilidades() {
        layoutPersonajes.removeAllViews()
        val pos = spnEstilo.selectedItemPosition.coerceAtLeast(0)
        val estilo = ESTILOS[pos].first
        val personajes = guia.optJSONArray("personajes") ?: JSONArray()

        if (personajes.length() == 0) {
            layoutPersonajes.addView(TextView(this).apply {
                text = "Agrega personajes en guia.json."
                setTextColor(getColor(R.color.ff_text_secondary))
                textSize = 13f
            })
            return
        }

        for (i in 0 until personajes.length()) {
            val p = personajes.getJSONObject(i)
            val habilidades = p.optJSONObject("habilidades")
            val fila = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8))
            }

            val imagen = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
                scaleType = ImageView.ScaleType.CENTER_CROP
                val resId = resources.getIdentifier(
                    "char_" + p.optString("id"), "drawable", packageName
                )
                setImageResource(if (resId != 0) resId else android.R.drawable.ic_menu_gallery)
            }

            val texto = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginStart = dp(12) }
                text = "${p.optString("nombre")}\n${habilidades?.optString(estilo) ?: ""}"
                setTextColor(getColor(R.color.ff_text_soft))
                textSize = 14f
            }

            fila.addView(imagen)
            fila.addView(texto)
            layoutPersonajes.addView(fila)
        }
    }

    private fun dp(valor: Int): Int = (valor * resources.displayMetrics.density).toInt()

    // Busca una versión nueva de guia.json. Si no hay internet o no existe, se usa la copia local.
    private fun checkUpdates() {
        Thread {
            try {
                val conn = URL(GUIA_URL).openConnection() as HttpURLConnection
                conn.connectTimeout = 5000
                conn.readTimeout = 5000
                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val remota = JSONObject(body)
                    if (remota.optInt("version", 0) > guia.optInt("version", 0)) {
                        prefs.edit().putString("guia_cache", body).apply()
                        runOnUiThread {
                            guia = remota
                            txtBanner.text = "Hay una actualización: ${remota.optString("temporada")}"
                            txtBanner.visibility = View.VISIBLE
                            renderGuia()
                        }
                    }
                }
                conn.disconnect()
            } catch (_: Exception) {
                // Sin conexión o sin archivo publicado: seguimos con la copia local.
            }
        }.start()
    }

    private fun abrirAjustesEnergia() {
        try {
            startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
        } catch (_: Exception) {
            Toast.makeText(this, "Tu celular no tiene este ajuste accesible", Toast.LENGTH_SHORT).show()
        }
    }

    private fun guardarSensibilidades() {
        prefs.edit()
            .putString("general", edtGeneral.text.toString())
            .putString("mira", edtMira.text.toString())
            .putString("mira_precision", edtMiraPrecision.text.toString())
            .apply()
        Toast.makeText(this, "Sensibilidades guardadas", Toast.LENGTH_SHORT).show()
    }

    private fun cargarSensibilidades() {
        edtGeneral.setText(prefs.getString("general", ""))
        edtMira.setText(prefs.getString("mira", ""))
        edtMiraPrecision.setText(prefs.getString("mira_precision", ""))
    }
}
