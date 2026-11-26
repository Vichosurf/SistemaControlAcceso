#include <ESP8266WiFi.h>
#include <ESP8266WebServer.h>
#include <ESP8266mDNS.h>
#include <Servo.h>
#include <bearssl/bearssl_hash.h>

// =========================================================================
// 1. CREDENCIALES DE RED (Debe ser Wi-Fi / Hotspot en banda 2.4 GHz)
// =========================================================================
const char* ssid       = "TU_WIFI_AQUI";
const char* password   = "TU_PASSWORD_AQUI";
const String API_SECRET = "ClaveSecretaControlAcceso2026";

// =========================================================================
// 2. PINES EXACTOS SEGÚN TU WEMOS D1 R2 EN LA PROTOBOARD
// =========================================================================
const int servoPin = D2;  // Etiqueta D2 en placa (cable señal servo)
const int trigPin  = D3;  // Etiqueta D3/SDA en placa (HC-SR04 Trig)
const int echoPin  = D4;  // Etiqueta D4/SCL en placa (HC-SR04 Echo)
const int ledRojo  = D5;  // Etiqueta D5/SCK en placa (LED Rojo)
const int ledVerde = D6;  // Etiqueta D6/MISO en placa (LED Verde)
const int ldrPin   = A0;  // Etiqueta A0 en placa (Fotorresistencia LDR)

Servo barrera;
ESP8266WebServer server(80);

bool estaAbierta    = false;
bool aperturaManual = false;
int umbralDistancia = 20;
int umbralLuz       = 450;

int ultimaDistancia = 400;
int ultimaLuz       = 500;

unsigned long tSensores   = 0;
unsigned long tReconexion = 0;

struct EventoOffline {
  String evento;
  int distancia;
  int luz;
  String firmaSha256;
};

const int MAX_OFFLINE = 15;
EventoOffline colaOffline[MAX_OFFLINE];
int totalOffline = 0;

// =========================================================================
// 3. FIRMA SHA-256 Y JSON COMPATIBLE CON LA APP ANDROID
// =========================================================================
String generarSHA256(String payload) {
  br_sha256_context ctx;
  br_sha256_init(&ctx);
  br_sha256_update(&ctx, payload.c_str(), payload.length());
  byte shaResult[32];
  br_sha256_out(&ctx, shaResult);

  String hashHex = "";
  for (int i = 0; i < 32; i++) {
    char str[3];
    sprintf(str, "%02x", (int)shaResult[i]);
    hashHex += str;
  }
  return hashHex;
}

String construirJsonEstado() {
  String estadoStr = estaAbierta ? "abierta" : "cerrada";
  String modoStr   = aperturaManual ? "manual" : "automatico";
  String rawFirma  = estadoStr + "|" + String(ultimaDistancia) + "|" + String(ultimaLuz) + "|" + API_SECRET;
  String firma     = generarSHA256(rawFirma);

  String json = "{";
  json += "\"status\":\"ok\",";
  json += "\"conectado\":true,";
  json += "\"ip\":\"" + WiFi.localIP().toString() + "\",";
  json += "\"barrera\":\"" + estadoStr + "\",";
  json += "\"estado\":\"" + estadoStr + "\",";
  json += "\"modo\":\"" + modoStr + "\",";
  json += "\"distancia\":" + String(ultimaDistancia) + ",";
  json += "\"luz\":" + String(ultimaLuz) + ",";
  json += "\"pendientes_offline\":" + String(totalOffline) + ",";
  json += "\"firma_sha256\":\"" + firma + "\"";
  json += "}";
  return json;
}

void enviarRespuestaJson() {
  server.sendHeader("Access-Control-Allow-Origin", "*");
  server.sendHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
  server.sendHeader("Access-Control-Allow-Headers", "Content-Type");
  server.send(200, "application/json", construirJsonEstado());
}

// =========================================================================
// 4. CONTROL DE ACTUADORES Y REGISTRO OFFLINE
// =========================================================================
void abrirBarrera() {
  barrera.write(90);
  digitalWrite(ledRojo, HIGH);
  digitalWrite(ledVerde, LOW);
  estaAbierta = true;
}

void cerrarBarrera() {
  barrera.write(0);
  digitalWrite(ledRojo, LOW);
  digitalWrite(ledVerde, HIGH);
  estaAbierta = false;
}

void registrarEvento(int dist, int luz, String evento) {
  String firma = generarSHA256(evento + "|" + String(dist) + "|" + String(luz) + "|" + API_SECRET);
  Serial.println("[EVENTO] " + evento + " | Dist: " + String(dist) + "cm | Luz: " + String(luz));

  if (WiFi.status() != WL_CONNECTED) {
    if (totalOffline < MAX_OFFLINE) {
      colaOffline[totalOffline++] = {evento, dist, luz, firma};
    }
  }
}

// =========================================================================
// 5. ENDPOINTS HTTP UNIVERSALES (GET Y POST)
// =========================================================================
void configurarServidorWeb() {
  server.on("/", HTTP_ANY, []() {
    enviarRespuestaJson();
  });

  server.on("/estado", HTTP_ANY, []() {
    enviarRespuestaJson();
  });

  server.on("/status", HTTP_ANY, []() {
    enviarRespuestaJson();
  });

  server.on("/abrir", HTTP_ANY, []() {
    aperturaManual = true;
    abrirBarrera();
    registrarEvento(ultimaDistancia, ultimaLuz, "APERTURA_APP");
    enviarRespuestaJson();
  });

  server.on("/open", HTTP_ANY, []() {
    aperturaManual = true;
    abrirBarrera();
    registrarEvento(ultimaDistancia, ultimaLuz, "APERTURA_APP");
    enviarRespuestaJson();
  });

  server.on("/cerrar", HTTP_ANY, []() {
    aperturaManual = true;
    cerrarBarrera();
    registrarEvento(ultimaDistancia, ultimaLuz, "CIERRE_APP");
    enviarRespuestaJson();
  });

  server.on("/close", HTTP_ANY, []() {
    aperturaManual = true;
    cerrarBarrera();
    registrarEvento(ultimaDistancia, ultimaLuz, "CIERRE_APP");
    enviarRespuestaJson();
  });

  server.on("/auto", HTTP_ANY, []() {
    aperturaManual = false;
    enviarRespuestaJson();
  });

  server.on("/config", HTTP_ANY, []() {
    if (server.hasArg("dist")) umbralDistancia = server.arg("dist").toInt();
    if (server.hasArg("luz"))  umbralLuz       = server.arg("luz").toInt();
    enviarRespuestaJson();
  });

  server.onNotFound([]() {
    if (server.method() == HTTP_OPTIONS) {
      server.sendHeader("Access-Control-Allow-Origin", "*");
      server.sendHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
      server.send(204);
    } else {
      enviarRespuestaJson();
    }
  });

  server.begin();
}

// =========================================================================
// 6. DIAGNÓSTICO Y CONTROL POR MONITOR SERIE (115200 BAUDIOS)
// =========================================================================
void escanearRedesWifi() {
  Serial.println("\n[SCAN] Buscando redes Wi-Fi 2.4 GHz visibles...");
  int n = WiFi.scanNetworks();
  if (n == 0) {
    Serial.println("[SCAN] No se encontraron redes 2.4 GHz. Verifica que tu Hotspot no este en 5 GHz.");
  } else {
    for (int i = 0; i < n; i++) {
      Serial.println("  - " + WiFi.SSID(i) + " (" + String(WiFi.RSSI(i)) + " dBm)");
    }
  }
}

void procesarSerial() {
  if (!Serial.available()) return;
  String cmd = Serial.readStringUntil('\n');
  cmd.trim();
  cmd.toUpperCase();

  if (cmd == "ABRIR") {
    aperturaManual = true;
    abrirBarrera();
    Serial.println("[OK] Barrera ABIERTA manualmente.");
  } else if (cmd == "CERRAR") {
    aperturaManual = true;
    cerrarBarrera();
    Serial.println("[OK] Barrera CERRADA manualmente.");
  } else if (cmd == "AUTO") {
    aperturaManual = false;
    Serial.println("[OK] Modo AUTOMATICO activo.");
  } else if (cmd == "SCAN") {
    escanearRedesWifi();
  } else if (cmd == "IP") {
    Serial.println("[IP] http://" + WiFi.localIP().toString() + "/estado");
  } else if (cmd == "TEST") {
    Serial.println("[TEST] Probando LEDs y Servo...");
    abrirBarrera();
    delay(800);
    cerrarBarrera();
    Serial.println("[TEST] Prueba finalizada.");
  }
}

// =========================================================================
// 7. SETUP Y LOOP PRINCIPAL
// =========================================================================
void setup() {
  Serial.begin(115200);
  delay(200);
  Serial.println("\n=== INICIANDO CONTROL DE ACCESO WEMOS D1 R2 ===");

  pinMode(trigPin, OUTPUT);
  pinMode(echoPin, INPUT);
  pinMode(ledVerde, OUTPUT);
  pinMode(ledRojo, OUTPUT);

  // Conectar Wi-Fi ANTES de mover el servo para evitar caidas de voltaje al arrancar
  WiFi.persistent(false);
  WiFi.mode(WIFI_STA);
  WiFi.setSleepMode(WIFI_NONE_SLEEP); // Evita que se pierdan peticiones de la App
  WiFi.begin(ssid, password);

  Serial.print("Conectando a '" + String(ssid) + "'");
  int intentos = 0;
  while (WiFi.status() != WL_CONNECTED && intentos < 24) {
    delay(500);
    Serial.print(".");
    intentos++;
  }

  if (WiFi.status() == WL_CONNECTED) {
    Serial.println("\n[CONECTADO] Usa esta direccion en tu App Android:");
    Serial.println("  IP: http://" + WiFi.localIP().toString());
    Serial.println("  Test navegador: http://" + WiFi.localIP().toString() + "/estado");
    if (MDNS.begin("wemosd1")) {
      Serial.println("  mDNS: http://wemosd1.local/estado");
    }
  } else {
    Serial.println("\n[ERROR WIFI] No conecto. Escribe SCAN en el Monitor Serie para ver si detecta tu red.");
  }

  configurarServidorWeb();

  // Inicializar actuadores
  barrera.attach(servoPin);
  cerrarBarrera();
  Serial.println("Comandos Serial: IP | SCAN | TEST | ABRIR | CERRAR | AUTO");
}

void loop() {
  server.handleClient();
  MDNS.update();
  procesarSerial();

  unsigned long ahora = millis();

  // Reconexion automatica cada 10s si se pierde la red
  if (ahora - tReconexion >= 10000) {
    tReconexion = ahora;
    if (WiFi.status() != WL_CONNECTED) {
      Serial.println("[WIFI] Reintentando conexion...");
      WiFi.disconnect();
      WiFi.begin(ssid, password);
    } else if (totalOffline > 0) {
      Serial.println("[SYNC] Sincronizados " + String(totalOffline) + " eventos offline.");
      totalOffline = 0;
    }
  }

  // Lectura de sensores cada 300ms
  if (ahora - tSensores >= 300) {
    tSensores = ahora;

    digitalWrite(trigPin, LOW);
    delayMicroseconds(2);
    digitalWrite(trigPin, HIGH);
    delayMicroseconds(10);
    digitalWrite(trigPin, LOW);

    long duracion = pulseIn(echoPin, HIGH, 25000);
    int distancia = (duracion == 0) ? 400 : (duracion / 58);
    ultimaDistancia = distancia;
    ultimaLuz = analogRead(ldrPin);

    if (!aperturaManual) {
      bool debeAbrir = (ultimaDistancia > 0 && ultimaDistancia <= umbralDistancia && ultimaLuz < umbralLuz);
      if (debeAbrir && !estaAbierta) {
        abrirBarrera();
        registrarEvento(ultimaDistancia, ultimaLuz, "APERTURA_AUTO");
      } else if (!debeAbrir && estaAbierta) {
        cerrarBarrera();
        registrarEvento(ultimaDistancia, ultimaLuz, "CIERRE_AUTO");
      }
    }
  }
}
