#include <Stepper.h>
#include <Servo.h>
#include <LiquidCrystal.h>
#include <string.h>

// ==========================================
// CONFIGURACION DE PINES
// ==========================================

const int TRIG = 2;
const int ECHO = 3;

const int LED_VERDE = 4;
const int LED_AMARILLO = 5;
const int LED_ROJO = 6;

const int BUZZER = 7;

const int IN1 = 8;
const int IN2 = 9;
const int IN3 = 10;
const int IN4 = 11;

const int PIN_SERVO = 12;
const int POTENCIOMETRO = A0;

// ==========================================
// COMPONENTES
// ==========================================

Stepper motor(2048, IN1, IN3, IN2, IN4);

Servo servo;

LiquidCrystal lcd(13, A1, A2, A3, A4, A5);

// ==========================================
// CONFIGURACION DEL RECORRIDO
// ==========================================

const int LIMITE_IZQUIERDO = 200;
const int LIMITE_DERECHO = 650;

const int SEGURIDAD_MIN = 170;
const int SEGURIDAD_MAX = 680;

const int RECUPERACION_MIN = 100;
const int RECUPERACION_MAX = 680;

const int VELOCIDAD_MOTOR = 5;
const int SENTIDO_MOTOR = 1;
const int PASOS_MOVIMIENTO = 2;

const unsigned long TIEMPO_SIN_AVANCE = 8000;
const unsigned long TIEMPO_RECUPERACION = 15000;
const unsigned long MAX_PASOS_BARRIDO = 6000;

const unsigned int PASOS_HOLGURA = 300;

// ==========================================
// CONFIGURACION DEL SERVO
// ==========================================

const int SERVO_ABAJO = 105;
const int SERVO_ARRIBA = 75;

const unsigned long PAUSA_SERVO = 700;

// ==========================================
// CONFIGURACION DE ALERTAS
// ==========================================

const int DISTANCIA_ALERTA = 20;
const int DISTANCIA_PRECAUCION = 50;

// true: buzzer activo
// false: buzzer pasivo

const bool BUZZER_ACTIVO = true;

// ==========================================
// VARIABLES DEL SISTEMA
// ==========================================

bool sistemaActivo = false;
bool sonidoActivo = true;
bool falloMecanico = false;

bool mirandoAbajo = true;
bool esperandoServo = false;
bool recuperandoPosicion = false;

int direccion = 1;
int lecturaPot = 0;
int anguloActual = 0;
int anguloServo = SERVO_ABAJO;
int distancia = -1;

int referenciaPot = 0;

unsigned long pasosRecorrido = 0;

const char* estado = "INICIANDO";
const char* motivoFallo = "";

unsigned long tiempoLCD = 0;
unsigned long tiempoSensor = 0;
unsigned long tiempoSerial = 0;
unsigned long tiempoServo = 0;
unsigned long tiempoAvance = 0;
unsigned long tiempoRecuperacion = 0;

char comando[24];

byte indiceComando = 0;

bool comandoDesbordado = false;

// ==========================================
// MOSTRAR TEXTO EN LCD
// ==========================================

void mostrarLinea(byte fila, const char* texto) {

  lcd.setCursor(0, fila);

  int longitud = strlen(texto);

  for (int i = 0; i < 16; i++) {

    if (i < longitud) {
      lcd.print(texto[i]);
    } else {
      lcd.print(' ');
    }
  }
}

// ==========================================
// CONTROL DEL MOTOR
// ==========================================

void liberarMotor() {

  digitalWrite(IN1, LOW);
  digitalWrite(IN2, LOW);
  digitalWrite(IN3, LOW);
  digitalWrite(IN4, LOW);
}

// ==========================================
// CONTROL DEL BUZZER
// ==========================================

void controlarBuzzer(bool encender) {

  static bool anterior = false;

  if (encender == anterior) {
    return;
  }

  anterior = encender;

  if (BUZZER_ACTIVO) {

    digitalWrite(
      BUZZER,
      encender ? HIGH : LOW
    );

  } else {

    if (encender) {
      tone(BUZZER, 2000);
    } else {
      noTone(BUZZER);
    }
  }
}

// ==========================================
// LEER POTENCIOMETRO
// ==========================================

int leerPosicion() {

  long suma = 0;

  for (int i = 0; i < 10; i++) {

    suma += analogRead(POTENCIOMETRO);
  }

  return suma / 10;
}

// ==========================================
// ACTUALIZAR POSICION
// ==========================================

void actualizarPosicion() {

  lecturaPot = leerPosicion();

  anguloActual = map(
    lecturaPot,
    LIMITE_IZQUIERDO,
    LIMITE_DERECHO,
    0,
    180
  );

  anguloActual = constrain(
    anguloActual,
    0,
    180
  );
}

// ==========================================
// VALIDAR RANGO DE RECUPERACION
// ==========================================

bool posicionRecuperable() {

  return lecturaPot >= RECUPERACION_MIN &&
         lecturaPot <= RECUPERACION_MAX;
}

// ==========================================
// VALIDAR RANGO NORMAL
// ==========================================

bool posicionSegura() {

  return lecturaPot >= SEGURIDAD_MIN &&
         lecturaPot <= SEGURIDAD_MAX;
}

// ==========================================
// CONTROL DE AVANCE
// ==========================================

void reiniciarControlAvance() {

  referenciaPot = lecturaPot;
  tiempoAvance = millis();
}

void reiniciarRecorrido() {

  pasosRecorrido = 0;

  reiniciarControlAvance();
}

// ==========================================
// DETENER POR FALLO
// ==========================================

void detenerPorFallo(const char* motivo) {

  falloMecanico = true;
  sistemaActivo = false;

  esperandoServo = false;
  recuperandoPosicion = false;

  motivoFallo = motivo;

  distancia = -1;

  liberarMotor();
  controlarBuzzer(false);

  estado = "FALLO_POSICION";

  Serial.print(F("{\"diagnostico\":\""));
  Serial.print(motivo);

  Serial.print(F("\",\"posicion\":"));
  Serial.print(lecturaPot);

  Serial.println('}');
}

// ==========================================
// ESTABILIZAR POSICION AL ENCENDER
// ==========================================

bool estabilizarPosicion() {

  mostrarLinea(0, "CONTROL INTERNO");
  mostrarLinea(1, "Sensor posicion");

  liberarMotor();

  delay(1000);

  int minimo = 1023;
  int maximo = 0;

  for (int i = 0; i < 30; i++) {

    int valor = leerPosicion();

    minimo = min(minimo, valor);
    maximo = max(maximo, valor);

    delay(30);
  }

  actualizarPosicion();

  if (maximo - minimo > 20) {

    detenerPorFallo("Lectura inestable");

    return false;
  }

  if (!posicionRecuperable()) {

    detenerPorFallo("Fuera de rango");

    return false;
  }

  return true;
}

// ==========================================
// RECUPERAR POSICION INICIAL
// ==========================================

bool recuperarPosicion() {

  actualizarPosicion();

  if (!posicionRecuperable()) {

    detenerPorFallo("Posicion inicial");

    return false;
  }

  recuperandoPosicion = false;

  // Recuperacion desde el extremo izquierdo

  if (lecturaPot < LIMITE_IZQUIERDO) {

    direccion = 1;

    recuperandoPosicion = true;

  // Recuperacion desde el extremo derecho

  } else if (lecturaPot > LIMITE_DERECHO) {

    direccion = -1;

    recuperandoPosicion = true;

  // Arranque cerca del extremo derecho

  } else if (lecturaPot >= LIMITE_DERECHO - 10) {

    direccion = -1;

  // Arranque dentro del recorrido normal

  } else {

    direccion = 1;
  }

  if (recuperandoPosicion) {

    mostrarLinea(0, "AJUSTE POSICION");
    mostrarLinea(1, "Preparando torre");
  }

  tiempoRecuperacion = millis();

  reiniciarRecorrido();

  return true;
}

// ==========================================
// SENSOR ULTRASONICO
// ==========================================

int medirDistancia() {

  digitalWrite(TRIG, LOW);

  delayMicroseconds(2);

  digitalWrite(TRIG, HIGH);

  delayMicroseconds(10);

  digitalWrite(TRIG, LOW);

  unsigned long duracion = pulseIn(
    ECHO,
    HIGH,
    25000UL
  );

  if (duracion == 0) {

    return -1;
  }

  int resultado = duracion * 0.0343 / 2;

  if (resultado < 2 || resultado > 400) {

    return -1;
  }

  return resultado;
}

// ==========================================
// CAMBIAR INCLINACION
// ==========================================

void cambiarInclinacion() {

  mirandoAbajo = !mirandoAbajo;

  if (mirandoAbajo) {

    anguloServo = SERVO_ABAJO;

  } else {

    anguloServo = SERVO_ARRIBA;
  }

  servo.write(anguloServo);

  esperandoServo = true;

  tiempoServo = millis();

  reiniciarRecorrido();
}

// ==========================================
// VERIFICAR AVANCE DEL MOTOR
// ==========================================

void verificarAvance() {

  // Permitir que los engranajes compensen
  // la holgura inicial al cambiar de sentido.

  if (pasosRecorrido <= PASOS_HOLGURA) {

    reiniciarControlAvance();

    return;
  }

  int avance = (lecturaPot - referenciaPot) *
               direccion;

  if (avance >= 3) {

    reiniciarControlAvance();

  } else if (avance < -20) {

    detenerPorFallo("Giro incorrecto");

  } else if (millis() - tiempoAvance >=
             TIEMPO_SIN_AVANCE) {

    detenerPorFallo("Sin movimiento");
  }
}

// ==========================================
// EJECUTAR PASOS DEL MOTOR
// ==========================================

void ejecutarMovimiento() {

  motor.step(
    PASOS_MOVIMIENTO *
    direccion *
    SENTIDO_MOTOR
  );

  pasosRecorrido += PASOS_MOVIMIENTO;

  actualizarPosicion();

  if (pasosRecorrido >= MAX_PASOS_BARRIDO) {

    detenerPorFallo("Exceso recorrido");
  }
}

// ==========================================
// RECUPERACION AUTOMATICA
// ==========================================

void ejecutarRecuperacion() {

  if (!posicionRecuperable()) {

    detenerPorFallo("Fuera de rango");

    return;
  }

  if (millis() - tiempoRecuperacion >=
      TIEMPO_RECUPERACION) {

    detenerPorFallo("Sin recuperacion");

    return;
  }

  // Si recupera desde la izquierda,
  // continuar hasta alcanzar el valor 200.

  if (direccion == 1 &&
      lecturaPot >= LIMITE_IZQUIERDO &&
      lecturaPot <= LIMITE_DERECHO) {

    recuperandoPosicion = false;

    reiniciarRecorrido();

    return;
  }

  // Si recupera desde la derecha,
  // continuar hasta alcanzar el valor 650.

  if (direccion == -1 &&
      lecturaPot <= LIMITE_DERECHO &&
      lecturaPot >= LIMITE_IZQUIERDO) {

    recuperandoPosicion = false;

    reiniciarRecorrido();

    return;
  }

  ejecutarMovimiento();

  if (falloMecanico) {

    return;
  }

  if (!posicionRecuperable()) {

    detenerPorFallo("Limite excedido");

    return;
  }

  verificarAvance();
}

// ==========================================
// MOVIMIENTO AUTOMATICO
// ==========================================

void moverTorre() {

  if (!sistemaActivo || falloMecanico) {

    return;
  }

  actualizarPosicion();

  // Validar el rango correspondiente.

  if (recuperandoPosicion) {

    if (!posicionRecuperable()) {

      detenerPorFallo("Fuera de rango");

      return;
    }

  } else {

    if (!posicionSegura()) {

      detenerPorFallo("Limite excedido");

      return;
    }
  }

  // Esperar que el servo termine
  // su cambio de inclinacion.

  if (esperandoServo) {

    if (millis() - tiempoServo >= PAUSA_SERVO) {

      esperandoServo = false;

      reiniciarRecorrido();

      if (recuperandoPosicion) {

        tiempoRecuperacion = millis();
      }
    }

    return;
  }

  // Recuperar la posicion antes
  // de comenzar el barrido normal.

  if (recuperandoPosicion) {

    ejecutarRecuperacion();

    return;
  }

  // EXTREMO DERECHO

  if (lecturaPot >= LIMITE_DERECHO &&
      direccion == 1) {

    direccion = -1;

    cambiarInclinacion();

    return;
  }

  // EXTREMO IZQUIERDO

  if (lecturaPot <= LIMITE_IZQUIERDO &&
      direccion == -1) {

    direccion = 1;

    cambiarInclinacion();

    return;
  }

  // Movimiento normal

  ejecutarMovimiento();

  if (falloMecanico) {

    return;
  }

  if (!posicionSegura()) {

    detenerPorFallo("Limite excedido");

    return;
  }

  verificarAvance();
}

// ==========================================
// CONTROL DE LED Y ALARMA
// ==========================================

void actualizarAlertas() {

  bool verde = false;
  bool amarillo = false;
  bool rojo = false;
  bool alarma = false;

  if (falloMecanico) {

    estado = "FALLO_POSICION";

    rojo = (millis() / 300) % 2;

  } else if (!sistemaActivo) {

    estado = "DETENIDO";

    amarillo = true;

  } else if (distancia >= 0 &&
             distancia <= DISTANCIA_ALERTA) {

    estado = "ALERTA";

    rojo = true;

    alarma = sonidoActivo &&
             ((millis() / 250) % 2 == 0);

  } else if (distancia >= 0 &&
             distancia <= DISTANCIA_PRECAUCION) {

    estado = "PRECAUCION";

    amarillo = true;

  } else if (recuperandoPosicion) {

    estado = "RECUPERANDO";

    amarillo = (millis() / 500) % 2;

  } else if (distancia < 0) {

    estado = "SIN_MEDICION";

    amarillo = true;

  } else {

    estado = "NORMAL";

    verde = true;
  }

  digitalWrite(LED_VERDE, verde);
  digitalWrite(LED_AMARILLO, amarillo);
  digitalWrite(LED_ROJO, rojo);

  controlarBuzzer(alarma);
}

// ==========================================
// MENSAJES PROFESIONALES LCD
// ==========================================

void actualizarPantalla() {

  char linea[17];

  // FALLO DEL EQUIPO

  if (falloMecanico) {

    mostrarLinea(0, "REVISION EQUIPO");

    if ((millis() / 3000) % 2 == 0) {

      mostrarLinea(1, motivoFallo);

    } else {

      snprintf(
        linea,
        sizeof(linea),
        "Posicion: %04d",
        lecturaPot
      );

      mostrarLinea(1, linea);
    }

  // SISTEMA DETENIDO

  } else if (!sistemaActivo) {

    mostrarLinea(0, "SISTEMA EN PAUSA");
    mostrarLinea(1, "Vigilancia pausa");

  // ALERTA CRITICA

  } else if (distancia >= 0 &&
             distancia <= DISTANCIA_ALERTA) {

    mostrarLinea(0, "ALERTA DETECTADA");

    if ((millis() / 2000) % 2 == 0) {

      snprintf(
        linea,
        sizeof(linea),
        "Distancia: %02dcm",
        distancia
      );

      mostrarLinea(1, linea);

    } else {

      if (sonidoActivo) {

        mostrarLinea(1, "Alarma activada");

      } else {

        mostrarLinea(1, "Alarma en pausa");
      }
    }

  // PRECAUCION

  } else if (distancia >= 0 &&
             distancia <= DISTANCIA_PRECAUCION) {

    mostrarLinea(0, "   PRECAUCION");

    if ((millis() / 2000) % 2 == 0) {

      mostrarLinea(1, "Objeto cercano");

    } else {

      snprintf(
        linea,
        sizeof(linea),
        "Distancia: %02dcm",
        distancia
      );

      mostrarLinea(1, linea);
    }

  // RECUPERACION DE POSICION

  } else if (recuperandoPosicion) {

    mostrarLinea(0, "AJUSTE POSICION");
    mostrarLinea(1, "Preparando torre");

  // SIN MEDICION VALIDA

  } else if (distancia < 0) {

    mostrarLinea(0, "MONITOREO ACTIVO");
    mostrarLinea(1, "Sin lectura");

  // FUNCIONAMIENTO NORMAL

  } else {

    int mensaje = (millis() / 3000) % 3;

    if (mensaje == 0) {

      mostrarLinea(0, "VIGILANCIA");
      mostrarLinea(1, "Sector despejado");

    } else if (mensaje == 1) {

      mostrarLinea(0, "MONITOREO ACTIVO");

      if (mirandoAbajo) {

        mostrarLinea(1, "Sector inferior");

      } else {

        mostrarLinea(1, "Sector superior");
      }

    } else {

      mostrarLinea(0, "EQUIPO OPERATIVO");
      mostrarLinea(1, "Vigilancia activa");
    }
  }
}

// ==========================================
// ENVIAR INFORMACION AL ESP32
// ==========================================

void enviarDatos() {

  Serial.print(F("{\"distancia\":"));
  Serial.print(distancia);

  Serial.print(F(",\"estado\":\""));
  Serial.print(estado);
  Serial.print('"');

  Serial.print(F(",\"angulo\":"));
  Serial.print(anguloActual);

  Serial.print(F(",\"inclinacion\":"));
  Serial.print(anguloServo);

  Serial.print(F(",\"potenciometro\":"));
  Serial.print(lecturaPot);

  Serial.print(F(",\"activo\":"));
  Serial.print(sistemaActivo ? "true" : "false");

  Serial.print(F(",\"sonido\":"));
  Serial.print(sonidoActivo ? "true" : "false");

  Serial.print(F(",\"recuperando\":"));
  Serial.print(recuperandoPosicion ? "true" : "false");

  Serial.print(F(",\"fallo\":"));
  Serial.print(falloMecanico ? "true" : "false");

  Serial.print(F(",\"motivo\":\""));
  Serial.print(motivoFallo);
  Serial.print('"');

  Serial.println('}');
}

// ==========================================
// INICIAR VIGILANCIA
// ==========================================

void iniciarVigilancia() {

  if (falloMecanico || sistemaActivo) {

    return;
  }

  if (!recuperarPosicion()) {

    return;
  }

  distancia = -1;

  if (!servo.attached()) {

    servo.attach(PIN_SERVO);
  }

  servo.write(anguloServo);

  sistemaActivo = true;
  esperandoServo = true;

  tiempoServo = millis();

  reiniciarRecorrido();
}

// ==========================================
// DETENER VIGILANCIA
// ==========================================

void detenerVigilancia() {

  sistemaActivo = false;
  esperandoServo = false;
  recuperandoPosicion = false;

  distancia = -1;

  liberarMotor();

  controlarBuzzer(false);
}

// ==========================================
// COMANDOS DESDE LA APLICACION
// ==========================================

void procesarComando() {

  if (strcmp(comando, "START") == 0) {

    iniciarVigilancia();

  } else if (strcmp(comando, "STOP") == 0) {

    detenerVigilancia();

  } else if (strcmp(comando, "MUTE") == 0) {

    sonidoActivo = false;

    controlarBuzzer(false);

  } else if (strcmp(comando, "UNMUTE") == 0) {

    sonidoActivo = true;

  } else if (strcmp(comando, "STATUS") == 0) {

    actualizarAlertas();

    enviarDatos();
  }
}

// ==========================================
// RECEPCION SERIAL
// ==========================================

void recibirComandos() {

  for (int i = 0; i < 32 && Serial.available(); i++) {

    char caracter = Serial.read();

    if (caracter == '\n') {

      if (!comandoDesbordado) {

        comando[indiceComando] = '\0';

        procesarComando();
      }

      indiceComando = 0;

      comandoDesbordado = false;

    } else if (caracter != '\r') {

      if (indiceComando < sizeof(comando) - 1) {

        comando[indiceComando] = caracter;

        indiceComando++;

      } else {

        comandoDesbordado = true;
      }
    }
  }
}

// ==========================================
// AUTODIAGNOSTICO
// ==========================================

void autodiagnostico() {

  mostrarLinea(0, " TORRE AGRICOLA");
  mostrarLinea(1, " Iniciando...");

  delay(1500);

  mostrarLinea(0, "CONTROL INTERNO");
  mostrarLinea(1, "Verificando LED");

  digitalWrite(LED_VERDE, HIGH);

  delay(300);

  digitalWrite(LED_VERDE, LOW);

  digitalWrite(LED_AMARILLO, HIGH);

  delay(300);

  digitalWrite(LED_AMARILLO, LOW);

  digitalWrite(LED_ROJO, HIGH);

  delay(300);

  digitalWrite(LED_ROJO, LOW);

  mostrarLinea(0, "CONTROL INTERNO");
  mostrarLinea(1, "Probando alarma");

  controlarBuzzer(true);

  delay(200);

  controlarBuzzer(false);
}

// ==========================================
// CONFIGURACION INICIAL
// ==========================================

void setup() {

  Serial.begin(9600);

  pinMode(TRIG, OUTPUT);
  pinMode(ECHO, INPUT);

  pinMode(LED_VERDE, OUTPUT);
  pinMode(LED_AMARILLO, OUTPUT);
  pinMode(LED_ROJO, OUTPUT);

  pinMode(BUZZER, OUTPUT);

  digitalWrite(BUZZER, LOW);

  pinMode(IN1, OUTPUT);
  pinMode(IN2, OUTPUT);
  pinMode(IN3, OUTPUT);
  pinMode(IN4, OUTPUT);

  pinMode(POTENCIOMETRO, INPUT);

  liberarMotor();

  motor.setSpeed(VELOCIDAD_MOTOR);

  lcd.begin(16, 2);

  autodiagnostico();

  if (estabilizarPosicion()) {

    mostrarLinea(0, "POSICION VALIDA");
    mostrarLinea(1, "Preparando equipo");

    delay(1000);

    mirandoAbajo = true;

    anguloServo = SERVO_ABAJO;

    iniciarVigilancia();
  }

  actualizarAlertas();

  actualizarPantalla();
}

// ==========================================
// BUCLE PRINCIPAL
// ==========================================

void loop() {

  recibirComandos();

  actualizarPosicion();

  if (sistemaActivo && !falloMecanico) {

    if (millis() - tiempoSensor >= 100) {

      tiempoSensor = millis();

      distancia = medirDistancia();
    }

    moverTorre();
  }

  actualizarAlertas();

  if (millis() - tiempoLCD >= 300) {

    tiempoLCD = millis();

    actualizarPantalla();
  }

  if (millis() - tiempoSerial >= 1000) {

    tiempoSerial = millis();

    enviarDatos();
  }
}