#include <Arduino.h>
#include <WiFi.h>
#include <Firebase_ESP_Client.h>
#include <addons/TokenHelper.h>
#include <DHT.h>
#include <Preferences.h>
#include "secrets.h"

// ---------- Pines ----------
#define DHT_PIN      4
#define DHT_TYPE     DHT11
#define SOIL_PIN     34
#define FAN_PIN      26
#define PUMP_PIN     27

// Módulo "Low Level Trigger": se activa con LOW
#define RELAY_ON     LOW
#define RELAY_OFF    HIGH

// ---------- Calibración y rangos válidos ----------
const int   SOIL_DRY   = 3200;   // lectura con la sonda en el aire
const int   SOIL_WET   = 1300;   // lectura con la sonda en agua
const float MIN_TEMP   = -40.0f;
const float MAX_TEMP   = 85.0f;
const float MIN_HUM    = 0.0f;
const float MAX_HUM    = 100.0f;
const float MIN_TH_T   = 10.0f;
const float MAX_TH_T   = 50.0f;
const float MIN_TH_H   = 0.0f;
const float MAX_TH_H   = 100.0f;

// ---------- Seguridad y tiempos ----------
const unsigned long PUMP_MAX_MS  = 2UL * 60UL * 1000UL;
const unsigned long LOCAL_PERIOD = 2000;
const unsigned long SYNC_PERIOD  = 5000;
const int           BUFFER_CAP   = 30;   // búfer circular offline en RAM

// ---------- Objetos ----------
DHT dht(DHT_PIN, DHT_TYPE);
Preferences prefs;
FirebaseData   fbdo;
FirebaseAuth   auth;
FirebaseConfig fbConfig;

String base = String("greenhouses/") + OWNER_UID;

// ---------- Búfer circular offline ----------
struct BufferedSample {
  float airTemp;
  float airHum;
  float soilHum;
  bool  fanOn;
  bool  pumpOn;
  unsigned long uptimeSec;
};

BufferedSample offlineBuf[BUFFER_CAP];
int bufHead  = 0;   // próximo índice a escribir
int bufTail  = 0;   // próximo índice a enviar
int bufCount = 0;

// ---------- Estado ----------
float airTemp = NAN, airHum = NAN, soilHum = NAN;
float tempTh, humTh;
bool  fanManual = false,  fanCmd = false;
bool  pumpManual = false, pumpCmd = false;
bool  fanOn = false, pumpOn = false, pumpLocked = false;
unsigned long pumpOnSince = 0, tLocal = 0, tSync = 0, tWifi = 0;
unsigned long fanOnTotalMs = 0, pumpOnTotalMs = 0, lastDutySampleMs = 0;

float r1(float v) {
  float rounded = roundf(v * 10.0f) / 10.0f;
  return (fabsf(rounded) < 0.05f) ? 0.0f : rounded;
}

String fmtOpt(float v) {
  if (isnan(v)) return "";
  return String(r1(v), 1);
}

// CRC-32 IEEE 802.3 (mismo algoritmo que DataIntegrity.crc32Hex en Android)
String crc32Hex(const String &payload) {
  uint32_t crc = 0xFFFFFFFFUL;
  for (size_t i = 0; i < payload.length(); i++) {
    crc ^= (uint8_t)payload[i];
    for (int k = 0; k < 8; k++) {
      crc = (crc & 1UL) ? ((crc >> 1) ^ 0xEDB88320UL) : (crc >> 1);
    }
  }
  crc ^= 0xFFFFFFFFUL;
  char hex[9];
  snprintf(hex, sizeof(hex), "%08lx", (unsigned long)crc);
  return String(hex);
}

String buildTelemetryChecksum(float aT, float aH, float sH, bool fOn, bool pOn) {
  // Orden canónico: air.temp;air.hum;soil.temp;soil.hum;fan.state;irrigation.state
  String payload = fmtOpt(aT) + ";" +
                   fmtOpt(aH) + ";" +
                   "" + ";" +
                   fmtOpt(sH) + ";" +
                   (fOn ? "1" : "0") + ";" +
                   (pOn ? "1" : "0");
  return crc32Hex(payload);
}

void pushOfflineSample() {
  if (isnan(airTemp) && isnan(airHum) && isnan(soilHum)) return;
  offlineBuf[bufHead] = { airTemp, airHum, soilHum, fanOn, pumpOn, millis() / 1000UL };
  bufHead = (bufHead + 1) % BUFFER_CAP;
  if (bufCount < BUFFER_CAP) {
    bufCount++;
  } else {
    // Sobrescribe la muestra más antigua al llenarse el búfer circular
    bufTail = (bufTail + 1) % BUFFER_CAP;
  }
}

void flushOfflineSamples() {
  int sent = 0;
  // Envía hasta 5 muestras por ciclo para no bloquear el loop local
  while (bufCount > 0 && sent < 5) {
    BufferedSample &s = offlineBuf[bufTail];
    FirebaseJson item;
    if (!isnan(s.airTemp)) item.set("air/temp", r1(s.airTemp));
    if (!isnan(s.airHum))  item.set("air/hum",  r1(s.airHum));
    if (!isnan(s.soilHum)) item.set("soil/hum", r1(s.soilHum));
    item.set("fan/state", s.fanOn);
    item.set("irrigation/state", s.pumpOn);
    item.set("uptimeSec", (int)s.uptimeSec);
    item.set("checksum", buildTelemetryChecksum(s.airTemp, s.airHum, s.soilHum, s.fanOn, s.pumpOn));
    item.set("syncedAt/.sv", "timestamp");

    if (!Firebase.RTDB.pushJSON(&fbdo, (base + "/history").c_str(), &item)) {
      Serial.println(fbdo.errorReason());
      break;
    }
    bufTail = (bufTail + 1) % BUFFER_CAP;
    bufCount--;
    sent++;
  }
}

void readSensors() {
  float t = dht.readTemperature();
  float h = dht.readHumidity();
  if (!isnan(t) && t >= MIN_TEMP && t <= MAX_TEMP) airTemp = t;
  if (!isnan(h) && h >= MIN_HUM  && h <= MAX_HUM)  airHum  = h;

  long sum = 0;
  for (int i = 0; i < 10; i++) { sum += analogRead(SOIL_PIN); delay(5); }
  int raw = sum / 10;
  float sh = (SOIL_DRY - raw) * 100.0f / (SOIL_DRY - SOIL_WET);
  soilHum = constrain(sh, MIN_HUM, MAX_HUM);

  Serial.printf("Aire %.1fC %.1f%% | Suelo %.0f%% (raw %d) | Buf %d/%d\n",
                airTemp, airHum, soilHum, raw, bufCount, BUFFER_CAP);
}

void updateDutyStats(unsigned long now) {
  unsigned long elapsed = now - lastDutySampleMs;
  lastDutySampleMs = now;
  if (fanOn)  fanOnTotalMs  += elapsed;
  if (pumpOn) pumpOnTotalMs += elapsed;
}

void applyLogic() {
  unsigned long now = millis();
  updateDutyStats(now);

  // ----- Extractor -----
  if (fanManual) {
    fanOn = fanCmd;
  } else if (!isnan(airTemp)) {
    if (airTemp > tempTh)            fanOn = true;
    else if (airTemp < tempTh - 1.0f) fanOn = false;
  }

  // ----- Riego -----
  if (pumpManual) {
    if (pumpCmd && !pumpOn) pumpOnSince = millis();
    pumpOn = pumpCmd;
    pumpLocked = false;
  } else if (!isnan(soilHum)) {
    if (!pumpOn && soilHum < humTh && !pumpLocked) {
      pumpOn = true;
      pumpOnSince = millis();
    } else if (pumpOn && soilHum > humTh + 5.0f) {
      pumpOn = false;
    } else if (pumpOn && millis() - pumpOnSince > PUMP_MAX_MS) {
      pumpOn = false;
      pumpLocked = true;
    }
    if (soilHum >= humTh) pumpLocked = false;
  }

  digitalWrite(FAN_PIN,  fanOn  ? RELAY_ON : RELAY_OFF);
  digitalWrite(PUMP_PIN, pumpOn ? RELAY_ON : RELAY_OFF);
}

void syncCloud() {
  if (WiFi.status() != WL_CONNECTED || !Firebase.ready()) {
    pushOfflineSample();
    return;
  }

  String pendingAckChecksum = "";

  if (Firebase.RTDB.getJSON(&fbdo, base.c_str())) {
    FirebaseJson &json = fbdo.jsonObject();
    FirebaseJsonData r;

    // Lee los comandos deseados enviados por la app Android ("cmd", no "state")
    json.get(r, "fan/manual");        if (r.success) fanManual  = r.to<bool>();
    json.get(r, "fan/cmd");           if (r.success) fanCmd     = r.to<bool>();
    json.get(r, "irrigation/manual"); if (r.success) pumpManual = r.to<bool>();
    json.get(r, "irrigation/cmd");    if (r.success) pumpCmd    = r.to<bool>();

    float newT = tempTh, newH = humTh;
    bool hasT = false, hasH = false;
    json.get(r, "config/tempThreshold"); if (r.success) { newT = r.to<float>(); hasT = true; }
    json.get(r, "config/humThreshold");  if (r.success) { newH = r.to<float>(); hasH = true; }

    String cfgChecksum = "";
    String cfgAck      = "";
    json.get(r, "config/checksum");    if (r.success) cfgChecksum = r.to<String>();
    json.get(r, "config/ackChecksum"); if (r.success) cfgAck      = r.to<String>();
    cfgChecksum.toLowerCase();
    cfgAck.toLowerCase();

    bool inRange = (!hasT || (newT >= MIN_TH_T && newT <= MAX_TH_T)) &&
                   (!hasH || (newH >= MIN_TH_H && newH <= MAX_TH_H));

    bool checksumOk = true;
    if (cfgChecksum.length() > 0 && hasT && hasH) {
      String expected = crc32Hex(String(r1(newT), 1) + ";" + String(r1(newH), 1));
      checksumOk = expected.equalsIgnoreCase(cfgChecksum);
      if (!checksumOk) {
        Serial.println("Config descartada: checksum CRC-32 invalido");
      }
    }

    if (inRange && checksumOk) {
      if (fabsf(newT - tempTh) > 0.05f || fabsf(newH - humTh) > 0.05f) {
        tempTh = r1(newT);
        humTh  = r1(newH);
        prefs.putFloat("tempTh", tempTh);
        prefs.putFloat("humTh", humTh);
        Serial.println("Umbrales actualizados y guardados en NVS");
      }
      if (cfgChecksum.length() > 0 && cfgAck != cfgChecksum) {
        pendingAckChecksum = cfgChecksum;
      }
    } else if (!inRange) {
      Serial.println("Config descartada: umbrales fuera de rango");
    }
  } else {
    Serial.println(fbdo.errorReason());
  }

  applyLogic();

  FirebaseJson out;
  if (!isnan(airTemp)) out.set("air/temp", r1(airTemp));
  if (!isnan(airHum))  out.set("air/hum",  r1(airHum));
  if (!isnan(soilHum)) out.set("soil/hum", r1(soilHum));
  out.set("fan/state", fanOn);
  out.set("irrigation/state", pumpOn);
  out.set("checksum", buildTelemetryChecksum(airTemp, airHum, soilHum, fanOn, pumpOn));
  out.set("lastSeen/.sv", "timestamp");

  unsigned long upMs = max(1UL, millis());
  float fanDuty  = r1((fanOnTotalMs * 100.0f) / upMs);
  float pumpDuty = r1((pumpOnTotalMs * 100.0f) / upMs);
  float estMa    = r1(45.0f + (fanDuty / 100.0f) * 70.0f + (pumpDuty / 100.0f) * 70.0f);
  out.set("energy/modemSleep", true);
  out.set("energy/syncPeriodMs", (int)SYNC_PERIOD);
  out.set("energy/fanDutyPct", fanDuty);
  out.set("energy/pumpDutyPct", pumpDuty);
  out.set("energy/estAvgMa", estMa);

  if (pendingAckChecksum.length() > 0) {
    out.set("config/ackChecksum", pendingAckChecksum);
    out.set("config/ackAt/.sv", "timestamp");
  }

  if (!Firebase.RTDB.updateNode(&fbdo, base.c_str(), &out)) {
    Serial.println(fbdo.errorReason());
    pushOfflineSample();
    return;
  }

  if (bufCount > 0) {
    flushOfflineSamples();
  }
}

void setup() {
  Serial.begin(115200);

  digitalWrite(FAN_PIN, RELAY_OFF);  pinMode(FAN_PIN, OUTPUT);
  digitalWrite(PUMP_PIN, RELAY_OFF); pinMode(PUMP_PIN, OUTPUT);
  analogSetPinAttenuation(SOIL_PIN, ADC_11db);

  dht.begin();

  prefs.begin("cfg", false);
  tempTh = constrain(prefs.getFloat("tempTh", 30.0f), MIN_TH_T, MAX_TH_T);
  humTh  = constrain(prefs.getFloat("humTh",  40.0f), MIN_TH_H, MAX_TH_H);

  WiFi.mode(WIFI_STA);
  WiFi.setSleep(true);   // Wi-Fi Modem-Sleep para reducir consumo entre envíos
  WiFi.setAutoReconnect(true);
  WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
  Serial.print("Conectando WiFi");
  unsigned long t0 = millis();
  while (WiFi.status() != WL_CONNECTED && millis() - t0 < 20000) {
    delay(500); Serial.print(".");
  }
  Serial.println(WiFi.status() == WL_CONNECTED ? "\nWiFi OK" : "\nSin WiFi: modo autónomo");

  fbConfig.api_key = API_KEY;
  fbConfig.database_url = DATABASE_URL;
  fbConfig.timeout.serverResponse = 10 * 1000;
  auth.user.email = USER_EMAIL;
  auth.user.password = USER_PASSWORD;
  fbConfig.token_status_callback = tokenStatusCallback;
  Firebase.reconnectNetwork(true);
  Firebase.begin(&fbConfig, &auth);
}

void loop() {
  unsigned long now = millis();

  if (now - tLocal >= LOCAL_PERIOD) {
    tLocal = now;
    readSensors();
    applyLogic();
  }

  if (now - tSync >= SYNC_PERIOD) {
    tSync = now;
    syncCloud();
  }

  if (WiFi.status() != WL_CONNECTED && now - tWifi > 10000) {
    tWifi = now;
    WiFi.reconnect();
  }
}
