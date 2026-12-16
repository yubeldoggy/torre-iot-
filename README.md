# Torre IoT · Vigilancia de cultivos

Proyecto TI3V42, evaluación sumativa 2. Aplicación Android 0.9.0 para consultar mediciones de proximidad, visualizar el barrido y gestionar órdenes de vigilancia y sonido.

El Arduino Uno entrega las mediciones por UART al ESP32. El ESP32 publica el estado en Firebase Realtime Database por Wi-Fi. La aplicación observa el nodo users/{uid}/devices/torre01/live y guarda el historial de transiciones en el teléfono. Las mediciones y el historial se comprobaron en un teléfono Android físico.

## Control en la versión 0.9.0

Desde **Control** se pueden solicitar las órdenes START, STOP, MUTE y UNMUTE cuando hay lecturas recientes del ESP32. La aplicación escribe en commands y espera una respuesta en acks con el mismo identificador y tipo. El plazo es de 10 segundos. En **Historial → Órdenes** se puede consultar el resultado.

El firmware incluido todavía publica solo mediciones. Queda pendiente implementar el envío de órdenes al Arduino desde el ESP32 y confirmar su ejecución física.

Para probar los controles sin hardware, seleccionar **Vista previa sin conexión → Control**. La opción **Simular falta de respuesta** permite observar el vencimiento sin modificar la vigilancia. Se aprobaron 17 pruebas unitarias y 4 de interfaz en el emulador Android API 37.

## Aplicación Android

1. Registrar el paquete cl.inacap.torreiot en un proyecto propio de Firebase con Authentication por correo y contraseña y Realtime Database.
2. Colocar el archivo de configuración descargado en app/google-services.json. Se excluye de este repositorio.
3. Abrir la raíz en Android Studio con el SDK 37, sincronizar Gradle y ejecutar el módulo app. En Windows se puede compilar con gradlew.bat :app:assembleDebug y ejecutar las pruebas con gradlew.bat :app:testDebugUnitTest.

## Integración

- app/src contiene la interfaz en Kotlin y Compose, el modelo de datos, el repositorio y las pruebas.
- arduino/TorreUno contiene el programa del Arduino Uno para los sensores, el barrido y los avisos locales.
- esp32/TorreWiFi contiene el firmware del enlace inalámbrico. Copiar Proyecto.example.h como Proyecto.h y completar API_KEY y DB con la clave web del proyecto y la URL de la base sin barra final.
- Para los scripts locales, copiar usb/proyecto.example.json como usb/proyecto.json y completar los datos del mismo proyecto. esp32/Configurar.ps1 solicita los datos del propietario, del emisor y de la red. La carpeta usb incluye el puente alternativo por puerto serie.
- **firebase/database-control.rules.json** contiene las reglas publicadas para 0.9.0. La cuenta emisora debe ser distinta de la propietaria y su UID debe corresponder a publisherUid del dispositivo. El archivo firebase.json sigue apuntando a las reglas de laboratorio. Revisar la variante antes de desplegar reglas.

Las configuraciones locales y las credenciales deben mantenerse fuera del repositorio.
