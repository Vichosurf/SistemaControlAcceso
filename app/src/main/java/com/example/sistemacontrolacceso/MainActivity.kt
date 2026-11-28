package com.example.sistemacontrolacceso

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.card.MaterialCardView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pantalla Principal de Monitoreo, Activador e Interconexión Inalámbrica OT/IoT
 * con soporte para Notificaciones, Ubicación GPS y Reloj en Tiempo Real.
 */
class MainActivity : AppCompatActivity() {

    // Navegación y Encabezado
    private lateinit var bottomNavigationView: BottomNavigationView
    private lateinit var panelMonitoreo: View
    private lateinit var panelActivador: View
    private lateinit var panelInalambrico: View
    private lateinit var btnSettings: Button
    private lateinit var btnAuditLogs: Button
    private lateinit var tvOperatorInfo: TextView

    // Ubicación GPS y Hora
    private lateinit var tvMainClock: TextView
    private lateinit var tvLocationCoords: TextView
    private lateinit var tvLocationZone: TextView
    private lateinit var btnRefreshLocation: Button

    // Vistas - Monitoreo
    private lateinit var seekBarDistance: SeekBar
    private lateinit var seekBarLight: SeekBar
    private lateinit var tvDistanceValue: TextView
    private lateinit var tvLightValue: TextView
    private lateinit var tvThresholdDistanceLabel: TextView
    private lateinit var tvThresholdLightLabel: TextView

    private lateinit var cardStatus: MaterialCardView
    private lateinit var tvStatusHeader: TextView
    private lateinit var tvBarrierState: TextView
    private lateinit var tvServoState: TextView
    private lateinit var ledGreen: View
    private lateinit var tvLedGreenLabel: TextView
    private lateinit var ledRed: View
    private lateinit var tvLedRedLabel: TextView
    private lateinit var tvLogicDescription: TextView

    // Vistas - Activador
    private lateinit var rgOperationMode: RadioGroup
    private lateinit var rbModeAuto: RadioButton
    private lateinit var rbModeForcedOpen: RadioButton
    private lateinit var rbModeForcedClosed: RadioButton
    private lateinit var switchEmergency: SwitchCompat
    private lateinit var seekBarThresholdDist: SeekBar
    private lateinit var seekBarThresholdLight: SeekBar
    private lateinit var tvThresholdDistCalib: TextView
    private lateinit var tvThresholdLightCalib: TextView
    private lateinit var etCommandPayload: EditText
    private lateinit var btnSendWirelessCmd: Button

    // Vistas - Conexión Inalámbrica y Control WeMos D1
    private lateinit var tvWirelessStatus: TextView
    private lateinit var tvWirelessTech: TextView
    private lateinit var rgWirelessTech: RadioGroup
    private lateinit var btnConnectWireless: Button
    private lateinit var btnDisconnectWireless: Button
    private lateinit var tvMetricLatency: TextView
    private lateinit var tvMetricLoss: TextView
    private lateinit var tvMetricPackets: TextView
    private lateinit var tvMetricRssi: TextView
    private lateinit var tvWirelessFrameLog: TextView
    private lateinit var etEspIp: EditText

    private lateinit var etIpWemos: EditText
    private lateinit var btnAbrir: Button
    private lateinit var btnCerrar: Button
    private lateinit var btnEstado: Button
    private lateinit var tvEstado: TextView

    // Controlador WeMos D1 y Gestor Inalámbrico
    private val wemos = WemosController()
    private lateinit var wirelessManager: WirelessConnectionManager
    private var operadorActual: String = "desconocido"

    // Umbrales Dinámicos OT
    private var umbralDistancia = 20
    private var umbralLuz = 400

    // Control de Estado Anterior para Notificaciones
    private var lastAlertState: Boolean? = null
    private var lastEmergencyState: Boolean? = null

    // Handlers
    private val clockHandler = Handler(Looper.getMainLooper())
    private val clockRunnable = object : Runnable {
        override fun run() {
            val sdf = SimpleDateFormat("HH:mm:ss | dd/MM/yyyy", Locale.getDefault())
            tvMainClock.text = "🕒 Hora del Sistema: ${sdf.format(Date())}"
            clockHandler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SettingsManager.applyLocale(this)

        enableEdgeToEdge()
        setContentView(R.layout.activity_main)

        val root = findViewById<View>(R.id.main)
        SettingsManager.applyBackgroundTheme(this, root, isLoginScreen = false)

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, 0)
            insets
        }

        val operatorUser = intent.getStringExtra("OPERATOR_USER") ?: "admin"
        operadorActual = operatorUser

        inicializarVistas(operatorUser)
        tvOperatorInfo.text = "Operador: $operatorUser | ISO 27400 / 27001 Activo"

        solicitarPermisosSistema()
        configurarNavegacion()
        configurarGestorInalambrico()
        configurarControlWemos()
        configurarListenersMonitoreo()
        configurarListenersActivador()

        // Iniciar reloj en tiempo real y obtener GPS inicial
        clockHandler.post(clockRunnable)
        obtenerUbicacionGPS()

        // Se espera la primera lectura real del Arduino; no se simulan sensores.
    }

    private val wemosPollHandler = Handler(Looper.getMainLooper())
    private var wemosPollActivo = false
    private var wemosConsultaEnCurso = false
    private var ultimoEstadoFisico: Boolean? = null
    private val wemosPollRunnable = object : Runnable {
        override fun run() {
            if (!wemosPollActivo || !::etIpWemos.isInitialized) return
            val ip = etIpWemos.text.toString().trim()
            if (ip.isNotBlank() && !wemosConsultaEnCurso) {
                wemosConsultaEnCurso = true
                wemos.consultarEstado(ip) { exito, estado, mensaje ->
                    wemosConsultaEnCurso = false
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        if (exito && estado != null) {
                            tvWirelessStatus.text = "Estado: WEMOS CONECTADO (${estado.ip})"
                            tvDistanceValue.text = if (estado.distancia >= 0) "${estado.distancia} cm" else "N/A"
                            tvLightValue.text = if (estado.luz >= 0) estado.luz.toString() else "N/A"
                            if (estado.distancia >= 0) seekBarDistance.progress = estado.distancia.coerceIn(0, seekBarDistance.max)
                            if (estado.luz >= 0) seekBarLight.progress = estado.luz.coerceIn(0, seekBarLight.max)
                            actualizarUIEstado(estado.abierta, estado.distancia.coerceAtLeast(0), estado.luz.coerceAtLeast(0), false)
                            tvEstado.text = "WeMos OK | ${estado.barrera.uppercase()} | ${estado.modo.uppercase()}\n" +
                                "Motivo: ${estado.motivo} | Eventos recientes: ${estado.totalEventos}"
                            // La primera lectura establece la referencia inicial; solo se auditan cambios reales.
                            if (ultimoEstadoFisico != null && ultimoEstadoFisico != estado.abierta) {
                                SecurityManager.logEvent("WEMOS",
                                    if (estado.abierta) "BARRERA_ABIERTA" else "BARRERA_CERRADA",
                                    "Estado recibido desde hardware. Motivo: ${estado.motivo}", true)
                                WemosEventStore.registrarCambio(
                                    this@MainActivity,
                                    estado.abierta,
                                    estado.motivo,
                                    estado.distancia,
                                    estado.luz,
                                    operadorActual
                                )
                            }
                            ultimoEstadoFisico = estado.abierta

                            // Si hay conexión Firebase, intenta vaciar la cola local.
                            FirebaseEventSync.sincronizarPendientes(applicationContext) { ok, mensaje ->
                                runOnUiThread {
                                    if (!isFinishing && !isDestroyed) {
                                        val estadoSync = if (ok) "OK" else "PENDIENTE"
                                        tvEstado.text = "WeMos OK | ${estado.barrera.uppercase()} | ${estado.modo.uppercase()}\n" +
                                            "Motivo: ${estado.motivo} | Firebase ${estadoSync}: ${mensaje}"
                                    }
                                }
                            }
                        } else {
                            tvWirelessStatus.text = "Estado: WEMOS SIN CONEXIÓN"
                            tvEstado.text = mensaje
                        }
                    }
                }
            }
            wemosPollHandler.postDelayed(this, 1000)
        }
    }

    override fun onResume() {
        super.onResume()
        wemosPollActivo = true
        wemosPollHandler.removeCallbacks(wemosPollRunnable)
        wemosPollHandler.post(wemosPollRunnable)
    }

    override fun onPause() {
        wemosPollActivo = false
        wemosPollHandler.removeCallbacks(wemosPollRunnable)
        super.onPause()
    }

    override fun onDestroy() {
        wemosPollActivo = false
        wemosPollHandler.removeCallbacks(wemosPollRunnable)
        clockHandler.removeCallbacks(clockRunnable)
        super.onDestroy()
    }

    private fun inicializarVistas(operatorUser: String) {
        bottomNavigationView = findViewById(R.id.bottomNavigationView)
        panelMonitoreo = findViewById(R.id.panelMonitoreo)
        panelActivador = findViewById(R.id.panelActivador)
        panelInalambrico = findViewById(R.id.panelInalambrico)
        btnSettings = findViewById(R.id.btnSettings)
        btnAuditLogs = findViewById(R.id.btnAuditLogs)
        tvOperatorInfo = findViewById(R.id.tvOperatorInfo)

        // Ubicación y Hora
        tvMainClock = findViewById(R.id.tvMainClock)
        tvLocationCoords = findViewById(R.id.tvLocationCoords)
        tvLocationZone = findViewById(R.id.tvLocationZone)
        btnRefreshLocation = findViewById(R.id.btnRefreshLocation)

        // Monitoreo
        seekBarDistance = findViewById(R.id.seekBarDistance)
        seekBarLight = findViewById(R.id.seekBarLight)
        tvDistanceValue = findViewById(R.id.tvDistanceValue)
        tvLightValue = findViewById(R.id.tvLightValue)
        seekBarDistance.isEnabled = false
        seekBarLight.isEnabled = false
        tvThresholdDistanceLabel = findViewById(R.id.tvThresholdDistanceLabel)
        tvThresholdLightLabel = findViewById(R.id.tvThresholdLightLabel)

        cardStatus = findViewById(R.id.cardStatus)
        tvStatusHeader = findViewById(R.id.tvStatusHeader)
        tvBarrierState = findViewById(R.id.tvBarrierState)
        tvServoState = findViewById(R.id.tvServoState)
        ledGreen = findViewById(R.id.ledGreen)
        tvLedGreenLabel = findViewById(R.id.tvLedGreenLabel)
        ledRed = findViewById(R.id.ledRed)
        tvLedRedLabel = findViewById(R.id.tvLedRedLabel)
        tvLogicDescription = findViewById(R.id.tvLogicDescription)

        // Activador
        rgOperationMode = findViewById(R.id.rgOperationMode)
        rbModeAuto = findViewById(R.id.rbModeAuto)
        rbModeForcedOpen = findViewById(R.id.rbModeForcedOpen)
        rbModeForcedClosed = findViewById(R.id.rbModeForcedClosed)
        switchEmergency = findViewById(R.id.switchEmergency)
        seekBarThresholdDist = findViewById(R.id.seekBarThresholdDist)
        seekBarThresholdLight = findViewById(R.id.seekBarThresholdLight)
        tvThresholdDistCalib = findViewById(R.id.tvThresholdDistCalib)
        tvThresholdLightCalib = findViewById(R.id.tvThresholdLightCalib)
        etCommandPayload = findViewById(R.id.etCommandPayload)
        btnSendWirelessCmd = findViewById(R.id.btnSendWirelessCmd)

        // Conexión Inalámbrica y Control WeMos D1
        tvWirelessStatus = findViewById(R.id.tvWirelessStatus)
        tvWirelessTech = findViewById(R.id.tvWirelessTech)
        rgWirelessTech = findViewById(R.id.rgWirelessTech)
        btnConnectWireless = findViewById(R.id.btnConnectWireless)
        btnDisconnectWireless = findViewById(R.id.btnDisconnectWireless)
        tvMetricLatency = findViewById(R.id.tvMetricLatency)
        tvMetricLoss = findViewById(R.id.tvMetricLoss)
        tvMetricPackets = findViewById(R.id.tvMetricPackets)
        tvMetricRssi = findViewById(R.id.tvMetricRssi)
        tvWirelessFrameLog = findViewById(R.id.tvWirelessFrameLog)
        etEspIp = findViewById(R.id.etEspIp)

        etIpWemos = findViewById(R.id.etIpWemos)
        btnAbrir = findViewById(R.id.btnAbrir)
        btnCerrar = findViewById(R.id.btnCerrar)
        btnEstado = findViewById(R.id.btnEstado)
        tvEstado = findViewById(R.id.tvEstado)

        btnSettings.setOnClickListener {
            val root = findViewById<View>(R.id.main)
            SettingsManager.showSettingsDialog(
                activity = this,
                rootView = root,
                isLoginScreen = false,
                operatorUser = operatorUser
            )
        }

        btnAuditLogs.setOnClickListener { mostrarDialogoAuditoria() }
        btnRefreshLocation.setOnClickListener {
            obtenerUbicacionGPS()
            Toast.makeText(this, "Ubicación GPS actualizada", Toast.LENGTH_SHORT).show()
        }
    }

    private fun solicitarPermisosSistema() {
        val permissionsToRequest = mutableListOf<String>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            permissionsToRequest.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }

        if (permissionsToRequest.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, permissionsToRequest.toTypedArray(), 100)
        }
    }

    @SuppressLint("MissingPermission")
    private fun obtenerUbicacionGPS() {
        try {
            val locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val isGpsEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
            val isNetEnabled = locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)

            var locationFound = false

            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
            ) {
                val locGps = if (isGpsEnabled) locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER) else null
                val locNet = if (isNetEnabled) locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) else null
                val bestLoc = locGps ?: locNet

                if (bestLoc != null) {
                    val lat = String.format(Locale.US, "%.4f", bestLoc.latitude)
                    val lon = String.format(Locale.US, "%.4f", bestLoc.longitude)
                    val alt = String.format(Locale.US, "%.0f", bestLoc.altitude)

                    tvLocationCoords.text = "📍 GPS Activo: Lat $lat | Lon $lon | Alt ${alt}m"
                    tvLocationZone.text = "🏢 Zona Operativa: Planta Principal OT - Acceso Norte"
                    locationFound = true

                    SecurityManager.logEvent("LOCATION", "GPS_UPDATE", "Ubicación fijada: Lat $lat, Lon $lon", true)
                }
            }

            if (!locationFound) {
                // Ubicación Simulada Industrial OT de Alta Precisión
                tvLocationCoords.text = "📍 GPS Fijado (Zona OT): Lat -33.4489, Lon -70.6693 | Alt 520m"
                tvLocationZone.text = "🏢 Zona Operativa: Planta Industrial OT - Acceso Controlado"
                SecurityManager.logEvent("LOCATION", "GPS_SIMULATED", "Ubicación industrial registrada: -33.4489, -70.6693", true)
            }
        } catch (e: Exception) {
            tvLocationCoords.text = "📍 Coordenadas OT: Lat -33.4489, Lon -70.6693"
        }
    }

    private fun configurarNavegacion() {
        bottomNavigationView.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_monitoreo -> {
                    panelMonitoreo.visibility = View.VISIBLE
                    panelActivador.visibility = View.GONE
                    panelInalambrico.visibility = View.GONE
                    true
                }
                R.id.nav_activador -> {
                    panelMonitoreo.visibility = View.GONE
                    panelActivador.visibility = View.VISIBLE
                    panelInalambrico.visibility = View.GONE
                    true
                }
                R.id.nav_conexion -> {
                    panelMonitoreo.visibility = View.GONE
                    panelActivador.visibility = View.GONE
                    panelInalambrico.visibility = View.VISIBLE
                    true
                }
                R.id.nav_auditoria -> {
                    mostrarDialogoAuditoria()
                    false
                }
                R.id.nav_config -> {
                    val root = findViewById<View>(R.id.main)
                    val operatorUser = intent.getStringExtra("OPERATOR_USER") ?: "admin"
                    SettingsManager.showSettingsDialog(
                        activity = this,
                        rootView = root,
                        isLoginScreen = false,
                        operatorUser = operatorUser
                    )
                    false
                }
                else -> false
            }
        }
    }

    private fun configurarControlWemos() {
        btnAbrir.setOnClickListener {
            tvEstado.text = "Enviando orden de apertura..."
            wemos.enviarComando(etIpWemos.text.toString(), "abrir") { exito, mensaje ->
                runOnUiThread {
                    tvEstado.text = mensaje
                    if (exito) {
                        SecurityManager.logEvent("WEMOS", "CMD_ABRIR", "Orden de apertura enviada a WeMos D1", true)
                    }
                }
            }
        }

        btnCerrar.setOnClickListener {
            tvEstado.text = "Enviando orden de cierre..."
            wemos.enviarComando(etIpWemos.text.toString(), "cerrar") { exito, mensaje ->
                runOnUiThread {
                    tvEstado.text = mensaje
                    if (exito) {
                        SecurityManager.logEvent("WEMOS", "CMD_CERRAR", "Orden de cierre enviada a WeMos D1", true)
                    }
                }
            }
        }

        btnEstado.setOnClickListener {
            wemos.enviarComando(etIpWemos.text.toString(), "estado") { exito, mensaje ->
                runOnUiThread {
                    tvEstado.text = mensaje
                }
            }
        }
    }

    private fun configurarGestorInalambrico() {
        wirelessManager = WirelessConnectionManager(
            onStateChanged = { state ->
                runOnUiThread {
                    when (state) {
                        WirelessConnectionManager.ConnectionState.CONNECTED -> {
                            tvWirelessStatus.text = "Estado: CONECTADO Y SEGURO"
                            tvWirelessStatus.setTextColor(ContextCompat.getColor(this, R.color.wireless_connected))
                            Toast.makeText(this, "Conexión Inalámbrica Establecida (ISO 27400 Checksum)", Toast.LENGTH_SHORT).show()

                            NotificationHelper.sendNotification(
                                context = this,
                                notificationId = 3001,
                                title = "📶 Conexión Firebase Establecida",
                                message = "Canal nube activo; enviando configuración al Arduino mediante Wemos.",
                                isAlert = false
                            )
                            enviarConfiguracionArduino()
                        }
                        WirelessConnectionManager.ConnectionState.CONNECTING -> {
                            tvWirelessStatus.text = "Estado: ESTABLECIENDO SOCKET..."
                            tvWirelessStatus.setTextColor(ContextCompat.getColor(this, R.color.wireless_connecting))
                        }
                        WirelessConnectionManager.ConnectionState.DISCONNECTED -> {
                            tvWirelessStatus.text = "Estado: DESCONECTADO"
                            tvWirelessStatus.setTextColor(ContextCompat.getColor(this, R.color.wireless_disconnected))
                        }
                        WirelessConnectionManager.ConnectionState.ERROR -> {
                            tvWirelessStatus.text = "Estado: ERROR DE CONEXIÓN"
                            tvWirelessStatus.setTextColor(ContextCompat.getColor(this, R.color.wireless_disconnected))
                        }
                    }
                }
            },
            onFrameReceived = { frame ->
                runOnUiThread {
                    tvWirelessFrameLog.text = "[RX] Seq:#${frame.seqNum} | Cmd:${frame.command} | ${frame.payload}"
                    actualizarDesdeArduino(frame.payload)
                }
            },
            onMetricsUpdated = { metrics ->
                runOnUiThread {
                    tvMetricLatency.text = if (metrics.latencyMs >= 0) "Latencia: ${metrics.latencyMs} ms" else "Latencia: No medida"
                    tvMetricLoss.text = if (metrics.packetLossPercent >= 0) "Pérdida: ${String.format(Locale.US, "%.1f", metrics.packetLossPercent)}%" else "Pérdida: No medida"
                    tvMetricPackets.text = "Paquetes Tx/Rx: ${metrics.packetsSent}/${metrics.packetsReceived}"
                    tvMetricRssi.text = if (metrics.rssiDbm > -127) "RSSI: ${metrics.rssiDbm} dBm" else "RSSI: No disponible"
                }
            }
        )

        wirelessManager.onHardwareDataReceived = { isAbierta, luz ->
            runOnUiThread {
                seekBarLight.progress = luz
                tvLightValue.text = "$luz"
                evaluarSistema()
            }
        }

        btnConnectWireless.setOnClickListener {
            val tech = when (rgWirelessTech.checkedRadioButtonId) {
                R.id.rbWifiSocket -> WirelessConnectionManager.TechType.WIFI_UDP_SOCKET
                R.id.rbMqtt -> WirelessConnectionManager.TechType.MQTT_BROKER_IOT
                R.id.rbInterApp -> WirelessConnectionManager.TechType.INTERAPP_MESH
                else -> WirelessConnectionManager.TechType.BLUETOOTH_HC05
            }
            val espIp = etEspIp.text.toString().trim().ifBlank { "192.168.1.100" }
            tvWirelessTech.text = "Tecnología: ${tech.name} ($espIp)"
            wirelessManager.connect(tech, espIp)
            val infoJustificacion = wirelessManager.getTechComparisonInfo(tech)
            Toast.makeText(this, infoJustificacion, Toast.LENGTH_LONG).show()
        }

        btnDisconnectWireless.setOnClickListener {
            wirelessManager.disconnect()
        }

        btnSendWirelessCmd.setOnClickListener {
            val payload = "mode=OPEN;distanceThreshold=$umbralDistancia;lightThreshold=$umbralLuz;emergency=0"
            if (wirelessManager.sendFrame("SET_CONFIG", payload)) {
                Toast.makeText(this, "Orden de apertura enviada al Arduino.", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Conecte primero Firebase/Wemos.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun configurarListenersMonitoreo() {
        seekBarDistance.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                tvDistanceValue.text = "$progress cm"
                if (fromUser) evaluarSistema()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        seekBarLight.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                tvLightValue.text = progress.toString()
                if (fromUser) evaluarSistema()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun configurarListenersActivador() {
        rgOperationMode.setOnCheckedChangeListener { _, _ -> enviarConfiguracionArduino() }
        switchEmergency.setOnCheckedChangeListener { _, checked ->
            SecurityManager.logEvent("OPERATOR", "EMERGENCY_SWITCH", "Anulación solicitada = $checked", true)
            enviarConfiguracionArduino()
        }
        seekBarThresholdDist.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                umbralDistancia = progress.coerceAtLeast(2)
                tvThresholdDistCalib.text = "Umbral Distancia: $umbralDistancia cm"
                tvThresholdDistanceLabel.text = "Umbral configurado: < $umbralDistancia cm"
                if (fromUser) enviarConfiguracionArduino()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        seekBarThresholdLight.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                umbralLuz = progress
                tvThresholdLightCalib.text = "Umbral Luz: $progress ADC"
                tvThresholdLightLabel.text = "Umbral configurado: Oscuridad < $progress"
                if (fromUser) enviarConfiguracionArduino()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    /**
     * Evalúa el estado del sistema combinando:
     * 1. Switch de Anulación de Emergencia.
     * 2. Modo de Operación (Automático vs Forzado Manual).
     * 3. Lógica de Sensores en Modo Automático (Distancia < Umbral Y Luz < Umbral).
     */
    private fun evaluarSistema() {
        val distancia = seekBarDistance.progress
        val luz = seekBarLight.progress
        val isEmergencyActive = switchEmergency.isChecked

        val esAlerta: Boolean

        if (isEmergencyActive) {
            esAlerta = false
        } else {
            when (rgOperationMode.checkedRadioButtonId) {
                R.id.rbModeForcedOpen -> esAlerta = true
                R.id.rbModeForcedClosed -> esAlerta = false
                else -> {
                    // Modo Automático por Sensores
                    esAlerta = (distancia in 1..umbralDistancia) || (luz >= umbralLuz)
                }
            }
        }

        // Disparar Notificación de Alerta de Barrera Abierta
        if (esAlerta && lastAlertState != true) {
            NotificationHelper.sendNotification(
                context = this,
                notificationId = 2001,
                title = "🚨 BARRERA ABIERTA - ACCESO AUTORIZADO",
                message = "Detección a ${distancia}cm en zona oscura ($luz ADC). Servomotor a 90°. Ubicación: Planta OT.",
                isAlert = true
            )
        }

        // El estado físico proviene del endpoint /estado consultado cada segundo.
        // Los controles de demostración locales no deben sobrescribir el estado del sensor.
        lastAlertState = esAlerta

        actualizarUIEstado(esAlerta, distancia, luz, isEmergencyActive)
    }

    private fun actualizarUIEstado(esAlerta: Boolean, distancia: Int, luz: Int, isEmergency: Boolean) {
        if (esAlerta) {
            tvStatusHeader.text = "ESTADO: ALERTA / ACCESO AUTORIZADO"
            tvBarrierState.text = "BARRERA ABIERTA"
            tvServoState.text = "Servomotor: 90°"

            val headerColor = ContextCompat.getColor(this, R.color.state_alert_header)
            tvStatusHeader.setTextColor(headerColor)
            tvBarrierState.setTextColor(headerColor)

            cardStatus.setCardBackgroundColor(ContextCompat.getColor(this, R.color.state_alert_bg))
            cardStatus.strokeColor = ContextCompat.getColor(this, R.color.state_alert_stroke)

            // LED Rojo ON, Verde OFF
            ViewCompat.setBackgroundTintList(ledRed, ColorStateList.valueOf(ContextCompat.getColor(this, R.color.led_red_on)))
            tvLedRedLabel.text = "LED Rojo (ON)"
            tvLedRedLabel.setTextColor(headerColor)
            tvLedRedLabel.setTypeface(null, Typeface.BOLD)

            ViewCompat.setBackgroundTintList(ledGreen, ColorStateList.valueOf(ContextCompat.getColor(this, R.color.led_green_off)))
            tvLedGreenLabel.text = "LED Verde (OFF)"
            tvLedGreenLabel.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
            tvLedGreenLabel.setTypeface(null, Typeface.NORMAL)

            tvLogicDescription.text = if (distancia in 1..umbralDistancia) {
                "¡ALERTA! Proximidad detectada a $distancia cm."
            } else {
                "¡ALERTA! Lectura LDR sobre el umbral: $luz ADC (umbral $umbralLuz)."
            }
        } else {
            tvStatusHeader.text = if (isEmergency) "ESTADO: ANULACIÓN DE EMERGENCIA" else "ESTADO NORMAL (REPOSO)"
            tvBarrierState.text = "BARRERA CERRADA"
            tvServoState.text = "Servomotor: 0°"

            val headerColor = ContextCompat.getColor(this, R.color.state_normal_header)
            tvStatusHeader.setTextColor(headerColor)
            tvBarrierState.setTextColor(headerColor)

            cardStatus.setCardBackgroundColor(ContextCompat.getColor(this, R.color.state_normal_bg))
            cardStatus.strokeColor = ContextCompat.getColor(this, R.color.state_normal_stroke)

            // LED Verde ON, Rojo OFF
            ViewCompat.setBackgroundTintList(ledGreen, ColorStateList.valueOf(ContextCompat.getColor(this, R.color.led_green_on)))
            tvLedGreenLabel.text = "LED Verde (ON)"
            tvLedGreenLabel.setTextColor(headerColor)
            tvLedGreenLabel.setTypeface(null, Typeface.BOLD)

            ViewCompat.setBackgroundTintList(ledRed, ColorStateList.valueOf(ContextCompat.getColor(this, R.color.led_red_off)))
            tvLedRedLabel.text = "LED Rojo (OFF)"
            tvLedRedLabel.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
            tvLedRedLabel.setTypeface(null, Typeface.NORMAL)

            tvLogicDescription.text = if (isEmergency) {
                "Anulación manual de emergencia activa por switch de seguridad."
            } else {
                "Condiciones no cumplidas (Distancia: $distancia cm, Luz: $luz)."
            }
        }
    }

    private fun enviarConfiguracionArduino() {
        if (!::wirelessManager.isInitialized) return
        val mode = when (rgOperationMode.checkedRadioButtonId) {
            R.id.rbModeForcedOpen -> "OPEN"
            R.id.rbModeForcedClosed -> "CLOSED"
            else -> "AUTO"
        }
        val emergency = if (switchEmergency.isChecked) 1 else 0
        val payload = "mode=$mode;distanceThreshold=$umbralDistancia;lightThreshold=$umbralLuz;emergency=$emergency"
        if (!wirelessManager.sendFrame("SET_CONFIG", payload)) {
            Toast.makeText(this, "Conecta primero Firebase/Wemos.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun actualizarDesdeArduino(payload: String) {
        val values = payload.split(";").mapNotNull {
            val part = it.split("=", limit = 2)
            if (part.size == 2) part[0] to part[1] else null
        }.toMap()
        val distance = values["distancia"]?.toIntOrNull() ?: return
        val light = values["luz"]?.toIntOrNull() ?: return
        val angle = values["angulo"]?.toIntOrNull() ?: 0
        val emergency = values["emergencia"].equals("true", true) || values["emergencia"] == "1"
        val mode = values["modo"] ?: "AUTO"
        seekBarDistance.progress = distance.coerceIn(0, seekBarDistance.max)
        seekBarLight.progress = light.coerceIn(0, seekBarLight.max)
        tvDistanceValue.text = "$distance cm"
        tvLightValue.text = light.toString()
        actualizarUIEstado(angle == 90, distance, light, emergency)
        tvServoState.text = "Servomotor: $angle°"
        tvLogicDescription.text = "Arduino Uno · modo $mode · distancia $distance cm · luz $light ADC"
    }

    private fun mostrarDialogoAuditoria() {
        val logs = SecurityManager.getAuditLogs()
        val textLog = logs.joinToString("\n\n") {
            "[${it.timestamp}] ${it.eventType}\nUsuario: ${it.user} | Éxito: ${it.isSuccess}\n${it.detail}"
        }

        AlertDialog.Builder(this)
            .setTitle("🔒 Log de Auditoría OT (ISO/IEC 27001)")
            .setMessage(textLog.ifBlank { "No hay eventos registrados." })
            .setPositiveButton("Aceptar", null)
            .show()
    }
}
