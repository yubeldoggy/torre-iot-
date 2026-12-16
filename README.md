# Torre IoT · Vigilancia de cultivos

Proyecto TI3V42, evaluación sumativa 2. Aplicación Android 0.8.0 para consultar mediciones de proximidad, visualizar el barrido y revisar cambios de estado.

El Arduino Uno entrega las mediciones por UART al ESP32. El ESP32 publica el estado en Firebase Realtime Database por Wi-Fi. La aplicación observa el nodo users/{uid}/devices/torre01/live y guarda el historial de transiciones en el teléfono. En la versión física la aplicación es de solo lectura.

## Aplicación Android

1. Registrar el paquete cl.inacap.torreiot en un proyecto propio de Firebase con Authentication por correo y contraseña y Realtime Database.
2. Colocar el archivo de configuración descargado en app/google-services.json. Se excluye de este repositorio.
3. Abrir la raíz en Android Studio con el SDK 37, sincronizar Gradle y ejecutar el módulo app. En Windows se puede compilar con gradlew.bat :app:assembleDebug y ejecutar las pruebas con gradlew.bat :app:testDebugUnitTest.

## Integración

- app/src contiene la interfaz en Kotlin y Compose, el modelo de datos, el repositorio y las pruebas.
- arduino/TorreUno contiene el programa del Arduino Uno para los sensores, el barrido y los avisos locales.
- esp32/TorreWiFi contiene el firmware del enlace inalámbrico. Copiar Proyecto.example.h como Proyecto.h y completar API_KEY y DB con la clave web del proyecto y la URL de la base sin barra final.
- Para los scripts locales, copiar usb/proyecto.example.json como usb/proyecto.json y completar los datos del mismo proyecto. esp32/Configurar.ps1 solicita los datos del propietario, del emisor y de la red. La carpeta usb incluye el puente alternativo por puerto serie.
- firebase/database-esp32.rules.json corresponde a la torre física con ESP32. La cuenta emisora debe ser distinta de la propietaria y su UID debe corresponder a publisherUid del dispositivo. firebase.json apunta a las reglas de laboratorio. Revisar la variante antes de desplegar reglas.

Las configuraciones locales y las credenciales deben mantenerse fuera del repositorio.
