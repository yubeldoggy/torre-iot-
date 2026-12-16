#include <WiFi.h>
#include <WiFiClientSecure.h>
#include <HTTPClient.h>
#include <cJSON.h>
#include <sys/time.h>
#include <Preferences.h>
#include "Proyecto.h"

// Configuración por el USB local. Nunca se imprimen claves en el monitor.
Preferences prefs;
char RED[33]={}, CLAVE_WIFI[65]={}, EMAIL_PLACA[256]={}, CLAVE_PLACA[256]={}, UID_DUENO[129]={};
bool parseConfig(const String &raw) {
  cJSON *obj=cJSON_Parse(raw.c_str());
  const char *keys[]={"ssid","wifi","email","password","uid"};
  char *dest[]={RED,CLAVE_WIFI,EMAIL_PLACA,CLAVE_PLACA,UID_DUENO};
  size_t sizes[]={sizeof RED,sizeof CLAVE_WIFI,sizeof EMAIL_PLACA,sizeof CLAVE_PLACA,sizeof UID_DUENO};
  bool valid=cJSON_IsObject(obj);
  for(int i=0;valid && i<5;i++){
    auto f=cJSON_GetObjectItem(obj,keys[i]);
    valid=cJSON_IsString(f) && strlen(f->valuestring)<sizes[i] && (i==1 || *f->valuestring);
    if(valid && i==4) for(const char *p=f->valuestring;*p;p++)
      if(!isalnum((unsigned char)*p) && *p!='-' && *p!='_') valid=false;
  }
  if(valid) for(int i=0;i<5;i++) strlcpy(dest[i],cJSON_GetObjectItem(obj,keys[i])->valuestring,sizes[i]);
  cJSON_Delete(obj);
  return valid;
}
void readConfigUSB(){
  static String input;
  while(Serial.available()){
    char c=Serial.read();
    if(c=='\n'){
      if(input.startsWith("SET ") && parseConfig(input.substring(4))){
        bool saved=prefs.putString("cfg",input.substring(4))>0;
        Serial.println(saved?"CONFIG_OK":"CONFIG_ERROR");
        Serial.flush();
        ESP.restart();
      } else if(input=="STATUS") Serial.println(*UID_DUENO?"CONFIG_LOADED":"CONFIG_EMPTY");
      else Serial.println("CONFIG_ERROR");
      input="";
    } else if(c!='\r' && input.length()<2048) input+=c;
  }
}

// GPIO16 recibe las líneas JSON del Uno. No se envían órdenes al motor.
String token, line;
uint32_t loginAt, nextLogin;
bool discardLine = false;
bool configured = false;
uint32_t lastWifiAttempt, lastStatus, lastFrame;

// Una petición HTTPS puede tardar varios segundos. No asignar una hora nueva
// a los mensajes acumulados durante ese intervalo.
void clearBacklog() {
  line = "";
  discardLine = true;
  while (Serial2.available()) discardLine = Serial2.read() != '\n';
}

double clockMs() {
  timeval t;
  gettimeofday(&t, nullptr);
  return double(t.tv_sec)*1000 + t.tv_usec/1000;
}

int requestJson(String url, cJSON *obj, bool login) {
  WiFiClientSecure tls;
  tls.setCACert(ROOTS);
  HTTPClient http;
  http.setConnectTimeout(5000);
  http.setTimeout(5000);
  if (!http.begin(tls,url)) return -1;
  http.addHeader("Content-Type","application/json");
  char *body = cJSON_PrintUnformatted(obj);
  if (!body) { http.end(); return -1; }
  int code = login ? http.POST(String(body)) : http.PUT(String(body));
  cJSON_free(body);
  if (login && code == 200) {
    cJSON *response = cJSON_Parse(http.getString().c_str());
    auto id = cJSON_GetObjectItem(response,"idToken");
    if (cJSON_IsString(id)) { token = id->valuestring; loginAt = millis(); }
    cJSON_Delete(response);
  }
  http.end();
  return code;
}

void authenticate() {
  cJSON *credentials = cJSON_CreateObject();
  cJSON_AddStringToObject(credentials,"email",EMAIL_PLACA);
  cJSON_AddStringToObject(credentials,"password",CLAVE_PLACA);
  cJSON_AddBoolToObject(credentials,"returnSecureToken",true);
  int code = requestJson(String("https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=")+API_KEY, credentials, true);
  cJSON_Delete(credentials);
  clearBacklog();
  Serial.printf("Acceso Firebase HTTP %d\n",code);
  nextLogin = millis()+30000;
}

void publishFrame(cJSON *frame, double captured) {
  auto dist = cJSON_GetObjectItem(frame,"distancia");
  auto angle = cJSON_GetObjectItem(frame,"angulo");
  auto mode = cJSON_GetObjectItem(frame,"estado");
  auto armed = cJSON_GetObjectItem(frame,"activo");
  auto sound = cJSON_GetObjectItem(frame,"sonido");
  if (!cJSON_IsNumber(dist) || !cJSON_IsNumber(angle) || !cJSON_IsString(mode) ||
      !cJSON_IsBool(armed) || !cJSON_IsBool(sound) || angle->valuedouble != angle->valueint ||
      angle->valueint < 0 || angle->valueint > 180 || dist->valuedouble != dist->valueint) return;
  int cm = dist->valueint;
  if (cm != -1 && (cm < 2 || cm > 400)) return;
  lastFrame = millis();
  if (cm == -1) Serial.print("Uno: sin medicion");
  else Serial.printf("Uno: %d cm",cm);
  Serial.printf(", %d grados, %s\n",angle->valueint,mode->valuestring);
  auto reason = cJSON_GetObjectItem(frame,"motivo");
  if (cJSON_IsString(reason) && reason->valuestring[0]) Serial.println(reason->valuestring);
  if (!token.length() || WiFi.status()!=WL_CONNECTED || captured < 1700000000000.0) return;
  cJSON *data = cJSON_CreateObject();
  cJSON_AddStringToObject(data,"source","hardware");
  cJSON_AddStringToObject(data,"publisher","esp32_uart");
  cJSON_AddStringToObject(data,"sensorId","HCSR04_01");
  cJSON_AddNumberToObject(data,"distanceCm",cm);
  cJSON_AddNumberToObject(data,"angle",angle->valueint);
  cJSON_AddNumberToObject(data,"thresholdCm",20);
  cJSON_AddStringToObject(data,"state",mode->valuestring);
  cJSON_AddBoolToObject(data,"armed",cJSON_IsTrue(armed));
  // El Uno informa si el sonido está habilitado, no la fase de cada pulso.
  cJSON_AddBoolToObject(data,"sounding",cJSON_IsTrue(sound) && !strcmp(mode->valuestring,"ALERTA"));
  // Hora de captura UART, ya que el Uno no incluye reloj absoluto.
  cJSON_AddNumberToObject(data,"measuredAt",captured);
  cJSON_AddStringToObject(cJSON_AddObjectToObject(data,"receivedAt"),".sv","timestamp");
  int code = requestJson(String(DB)+"/users/"+UID_DUENO+"/devices/torre01/live.json?print=silent&auth="+token,data,false);
  cJSON_Delete(data);
  Serial.printf("Firebase HTTP %d (204 = publicado)\n",code);
  if (code==401 || code==403) {
    Serial.println("Revisar UID_DUENO, publisherUid, reglas de live y hora.");
    token="";
    nextLogin=millis()+30000;
  }
}

void setup() {
  Serial.begin(115200);
  Serial2.setRxBufferSize(2048);
  Serial2.begin(9600,SERIAL_8N1,16,17);
  prefs.begin("torreiot",false);
  if (!parseConfig(prefs.getString("cfg",""))) {
    Serial.println("CONFIG_EMPTY - Esperando configuracion por USB");
    return;
  }
  configured = true;
  Serial.println("Conectando a Wi-Fi...");
  WiFi.mode(WIFI_STA);
  WiFi.persistent(false);
  WiFi.setAutoReconnect(true);
  WiFi.begin(RED,CLAVE_WIFI);
  lastWifiAttempt = millis();
  configTime(0,0,"time.google.com","pool.ntp.org");
}

void loop() {
  readConfigUSB();
  if (configured && WiFi.status()!=WL_CONNECTED && millis()-lastWifiAttempt >= 20000UL) {
    lastWifiAttempt=millis();
    WiFi.reconnect();
  }
  if (millis()-lastStatus >= 10000UL) {
    lastStatus=millis();
    if (configured && WiFi.status()!=WL_CONNECTED) Serial.println("Sin Wi-Fi. Revisar red y clave.");
    else if (configured && clockMs()<1700000000000.0) Serial.println("Wi-Fi conectado. Esperando hora NTP.");
    if (millis()-lastFrame >= 10000UL) Serial.println("Sin datos validos del Uno en GPIO16 a 9600.");
  }
  if (token.length() && millis()-loginAt > 3300000UL) token="";
  if (!token.length() && WiFi.status()==WL_CONNECTED && clockMs()>1700000000000.0 &&
      int32_t(millis()-nextLogin)>=0) authenticate();
  while (Serial2.available()) {
    char c = Serial2.read();
    if (c=='\n') {
      if (!discardLine && line.length()) {
        cJSON *frame = cJSON_Parse(line.c_str());
        if (frame) publishFrame(frame,clockMs());
        cJSON_Delete(frame);
        // Tras una operación HTTPS lenta, esperar una línea nueva.
        if (Serial2.available()) { clearBacklog(); continue; }
      }
      line=""; discardLine=false;
    } else if (line.length()>=512) discardLine=true;
    else if (c!='\r' && !discardLine) line+=c;
  }
  delay(5);
}
