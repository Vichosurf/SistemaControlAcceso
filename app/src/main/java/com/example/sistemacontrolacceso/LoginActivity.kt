package com.example.sistemacontrolacceso

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pantalla de Login con autenticación, descripción del sistema,
 * soporte para Continuar con Google (Página Oficial Google Accounts),
 * Registro de Nuevas Cuentas, reloj en tiempo real y seguridad ISO/IEC 27001.
 */
class LoginActivity : AppCompatActivity() {

    private lateinit var etUsername: EditText
    private lateinit var etPassword: EditText
    private lateinit var btnLogin: Button
    private lateinit var btnGoogleLogin: Button
    private lateinit var btnRegisterAccount: Button
    private lateinit var btnSettingsLogin: Button
    private lateinit var btnAboutApp: Button
    private lateinit var tvLoginError: TextView
    private lateinit var tvLoginClock: TextView

    private val clockHandler = Handler(Looper.getMainLooper())
    private val clockRunnable = object : Runnable {
        override fun run() {
            clockLabel.text = SimpleDateFormat("HH:mm:ss | dd/MM/yyyy", Locale.getDefault()).format(Date())
            handler.postDelayed(this, 1000)
        }
    }

    private val signInLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        try {
            val account = GoogleSignIn.getSignedInAccountFromIntent(result.data).getResult(ApiException::class.java)
            val token = account.idToken
            if (token.isNullOrBlank()) {
                showError("Google no entregó un ID token. Revisa el OAuth Client ID Web y el SHA-1 en Firebase.")
                return@registerForActivityResult
            }
            val credential = GoogleAuthProvider.getCredential(token, null)
            FirebaseAuth.getInstance().signInWithCredential(credential)
                .addOnSuccessListener { auth ->
                    val user = auth.user
                    if (user == null) showError("Firebase no devolvió un usuario autenticado.")
                    else openMain(user.displayName ?: user.email ?: "Usuario Google")
                }
                .addOnFailureListener { showError("Falló la autenticación Firebase: ${it.localizedMessage}") }
        } catch (error: ApiException) {
            showError("No se pudo iniciar sesión con Google (código ${error.statusCode}).")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SettingsManager.applyLocale(this)
        enableEdgeToEdge()
        setContentView(R.layout.activity_login)

        val root = findViewById<View>(R.id.loginRoot)
        SettingsManager.applyBackgroundTheme(this, root, isLoginScreen = true)
        errorLabel = findViewById(R.id.tvLoginError)
        clockLabel = findViewById(R.id.tvLoginClock)
        loginButton = findViewById(R.id.btnLogin)

        // Se ocultan los campos de credenciales locales: no pueden saltarse Google.
        findViewById<EditText>(R.id.etUsername).visibility = View.GONE
        findViewById<EditText>(R.id.etPassword).visibility = View.GONE
        loginButton.text = "CONTINUAR CON GOOGLE"
        loginButton.setOnClickListener { startGoogleSignIn() }

        findViewById<Button>(R.id.btnSettingsLogin).setOnClickListener {
            SettingsManager.showSettingsDialog(this, root, true)
        }

        etUsername = findViewById(R.id.etUsername)
        etPassword = findViewById(R.id.etPassword)
        btnLogin = findViewById(R.id.btnLogin)
        btnGoogleLogin = findViewById(R.id.btnGoogleLogin)
        btnRegisterAccount = findViewById(R.id.btnRegisterAccount)
        btnSettingsLogin = findViewById(R.id.btnSettingsLogin)
        btnAboutApp = findViewById(R.id.btnAboutApp)
        tvLoginError = findViewById(R.id.tvLoginError)
        tvLoginClock = findViewById(R.id.tvLoginClock)

        clockHandler.post(clockRunnable)

        btnLogin.setOnClickListener {
            procesarLogin()
        }

        // Abre la página oficial de Cuentas de Google (accounts.google.com)
        btnGoogleLogin.setOnClickListener {
            startActivity(Intent(this, GoogleAuthActivity::class.java))
        }

        // Abre la nueva pantalla completa y profesional de Crear Cuenta
        btnRegisterAccount.setOnClickListener {
            startActivity(Intent(this, RegisterActivity::class.java))
        }

        btnSettingsLogin.setOnClickListener {
            SettingsManager.showSettingsDialog(
                activity = this,
                rootView = root,
                isLoginScreen = true,
                onSettingsChanged = { }
            )
        }

        btnAboutApp.setOnClickListener {
            mostrarDialogoAcercaDe()
        }
    }

    override fun onResume() {
        super.onResume()
        SettingsManager.applyLocale(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        clockHandler.removeCallbacks(clockRunnable)
    }

    private fun mostrarDialogoAcercaDe() {
        val descripcionLarga = """
            📱 SISTEMA CONTROL DE ACCESO OT / IoT
            
            🔹 ¿De qué se trata la aplicación?
            Es una solución tecnológica integral diseñada para el control de acceso automatizado y monitoreo operacional en zonas industriales, mineras u operativas con baja visibilidad o zonas oscuras.
            
            ⚙️ Funcionalidades Principales:
            1. Monitoreo en Tiempo Real:
               - Lectura de sensor ultrasónico (distancia de aproximación).
               - Lectura de fotorresistencia LDR (nivel de luz ambiente).
            2. Control Automático y Manual de Actuadores:
               - Activación de servomotor (barrera 0° / 90°).
               - Indicación por señalización LED (Verde / Rojo).
               - Switch de anulación de emergencia (seguridad OT).
            3. Interconexión Inalámbrica:
               - Soporte para Bluetooth (HC-05/ESP32), Wi-Fi UDP Sockets y Redes Mesh entre dispositivos móviles.
            4. Seguridad Normativa ISO 27400 / ISO/IEC 27001:
               - Almacenamiento seguro con Hash SHA-256.
               - Autenticación oficial con Cuentas de Google y Registro Dinámico de Usuarios.
               - Prevención de ataques de fuerza bruta (bloqueo por reintentos).
               - Registro inmutable de Auditoría OT e Integridad de Datos.
            5. Ubicación GPS y Hora en Tiempo Real:
               - Geolocalización de la zona de control y fecha/hora sincronizada.
               - Notificaciones instantáneas del sistema.
        """.trimIndent()

        AlertDialog.Builder(this)
            .setTitle("ℹ️ Descripción del Sistema OT")
            .setMessage(descripcionLarga)
            .setPositiveButton("Entendido", null)
            .show()
    }

    override fun onResume() { super.onResume(); handler.post(clockTask) }
    override fun onPause() { handler.removeCallbacks(clockTask); super.onPause() }

    private fun startGoogleSignIn() {
        val id = resources.getIdentifier("default_web_client_id", "string", packageName)
        val generatedId = if (id != 0) getString(id) else ""
        val webClientId = BuildConfig.GOOGLE_WEB_CLIENT_ID.ifBlank { generatedId }
        if (webClientId.isBlank()) {
            showError("Configura google_web_client_id en firebase.properties.")
            return
        }
        val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(webClientId)
            .requestEmail()
            .build()
        signInLauncher.launch(GoogleSignIn.getClient(this, options).signInIntent)
    }

        when (val result = SecurityManager.authenticate(this, user, password)) {
            is SecurityManager.AuthResult.Success -> {
                tvLoginError.visibility = View.GONE

                NotificationHelper.sendNotification(
                    context = this,
                    notificationId = 1001,
                    title = "🔐 Sesión Iniciada",
                    message = "Operador '$user' ha ingresado al Sistema Control de Acceso OT.",
                    isAlert = false
                )

                val intent = Intent(this, MainActivity::class.java)
                intent.putExtra("OPERATOR_USER", user)
                startActivity(intent)
                finish()
            }
            is SecurityManager.AuthResult.InvalidCredentials -> {
                mostrarError("Credenciales incorrectas. Intentos restantes antes de bloqueo: ${result.remainingAttempts}")
            }
            is SecurityManager.AuthResult.LockedOut -> {
                mostrarError("⚠️ Cuenta bloqueada por seguridad (ISO 27400). Reintente en ${result.remainingSeconds}s.")
            }
        }
    }

    private fun showError(message: String) {
        errorLabel.text = message
        errorLabel.visibility = View.VISIBLE
    }
}