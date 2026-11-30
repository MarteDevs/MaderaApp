# Madera Poltand — App Android

App Android nativa para la operación diaria en campo: registrar ingresos de mercadería y revisar requerimientos, con soporte **offline-first**. Es el equivalente móvil del [panel web](../frontend_madera), contra el mismo [backend](../backend).

## Stack

- **Kotlin** + **Jetpack Compose** (UI declarativa)
- **Arquitectura MVVM + Clean Architecture**
- **Hilt** (inyección de dependencias)
- **Room** (base de datos local SQLite)
- **WorkManager** (sincronización en segundo plano)
- **Retrofit** + **OkHttp** (cliente HTTP)
- **DataStore** (sesión)

## Arquitectura

```
ui/ (Compose + ViewModel)
   │  observa
   ▼
repository/  ──────────────►  remote/ (Retrofit → backend)
   │
   ▼
local/ (Room: entities + DAOs)
   │
   ▼
sync/ (WorkManager: sube lo pendiente cuando hay conexión)
```

Los repositorios son la fuente de verdad: la UI nunca llama a Retrofit directamente. Cada alta (ingreso, requerimiento) se guarda primero en Room marcada como `isPendingSync = true`, y un `Worker` la sube al backend en segundo plano apenas hay conexión — la app funciona sin internet y sincroniza sola después.

### Flujo offline-first

1. El usuario registra un ingreso/requerimiento → se guarda en Room (`Repository.guardarXLocal`).
2. Se encola un `OneTimeWorkRequest` (`enqueueUploadWork`) con el id local.
3. El `Worker` correspondiente (`UploadIngresoWorker` / `UploadRequerimientoWorker`, ambos heredan de `BaseSyncWorker`) intenta subirlo al backend cuando WorkManager decide que hay condiciones (red disponible).
4. Si falla, WorkManager reintenta solo; si tiene éxito, marca el registro local como sincronizado con el id real del servidor.

## Features implementadas

- **Login** con JWT y sesión persistida (DataStore).
- **Requerimientos**: listado con filtros, detalle con lo pedido/entregado/faltante por artículo.
- **Ingresos**: alta de ingreso contra requerimientos pendientes, listado y detalle — funciona offline.
- **Análisis**: reportes.
- **Nuevo Requerimiento desde WhatsApp (IA)**: ver sección dedicada abajo.

### Compartir un pedido de WhatsApp directo a la app

En vez de tipear a mano un pedido que llega por WhatsApp, el usuario selecciona el/los mensajes (texto o foto de una nota) y usa el botón **"Compartir"** nativo de Android, eligiendo esta app como destino:

1. `AndroidManifest.xml` registra `MainActivity` como receptor de `ACTION_SEND` para `text/plain` e `image/*`.
2. `MainActivity` captura el contenido compartido y lo deja en `PendingShareHolder` (si el usuario no está logueado, queda ahí hasta que inicie sesión).
3. Al haber sesión, se navega a `NuevoRequerimientoIAScreen`, que manda el texto/imagen al backend (`POST /requerimientos/parsear-ia`).
4. El backend resuelve artículo/mina/supervisor contra el catálogo real usando IA y devuelve un borrador — la pantalla **precarga el formulario, nunca guarda directo**. El usuario revisa, completa los precios (que WhatsApp nunca trae) y recién ahí confirma.
5. Al confirmar, se usa el mismo camino offline-first que el resto de la app (`RequerimientoRepository.guardarRequerimientoLocal` + `UploadRequerimientoWorker`).

No se conecta nada a la API oficial de WhatsApp ni se toca el número — es el share nativo del sistema operativo, así que no hay nada que autorizar ni ningún límite de WhatsApp de por medio.

## Requisitos previos

- Android Studio (reciente) + JDK 11+
- Android SDK 35
- Un backend corriendo (local o remoto) accesible desde el celular/emulador

## Configuración antes de compilar

### 1. Firma de release (`keystore.properties`)

La firma de los builds de release **no vive en el repo**. Copiar la plantilla y completar con los valores reales (pedirlos a quien tenga el keystore):

```bash
cp keystore.properties.example keystore.properties
# editar keystore.properties con storeFile / storePassword / keyAlias / keyPassword reales
```

Sin este archivo, `./gradlew assembleDebug` funciona igual, pero `assembleRelease`/`bundleRelease` fallan explícitamente (fail-closed) en vez de usar un valor por defecto.

### 2. URL del backend

Revisar `NetworkModule.kt` (Hilt) para apuntar al backend correcto (local o producción).

## Instalación y compilación

```bash
git clone <este-repositorio>
cd MaderaApp
./gradlew build
./gradlew installDebug      # compilar e instalar en emulador/dispositivo
```

### Build de producción

```bash
./gradlew assembleRelease   # APK firmado en app/build/outputs/apk/release/
./gradlew bundleRelease     # AAB para Play Store en app/build/outputs/bundle/release/
```

## Estructura del proyecto

```
MaderaApp/
├── app/
│   ├── src/main/
│   │   ├── java/com/mars/madereraapp/
│   │   │   ├── data/           # local (Room), remote (Retrofit), repository/, sync/ (WorkManager)
│   │   │   ├── di/             # módulos Hilt + singletons (PendingShareHolder, UnauthorizedEventBus)
│   │   │   └── ui/             # pantallas Compose + ViewModels, por dominio
│   │   └── AndroidManifest.xml
│   ├── build.gradle.kts
│   └── keystore.properties.example
├── gradle/
└── settings.gradle.kts
```

## Tests

```bash
./gradlew test                    # unitarios
./gradlew connectedAndroidTest     # instrumentados (requiere emulador/dispositivo)
```

## Solución de problemas

- **`assembleRelease` falla pidiendo `keystore.properties`**: ver sección de configuración arriba — es intencional, no un bug.
- **Error de versión de SDK**: instalar Android SDK 35 desde Android Studio (Settings → SDK Manager).
- **Falla de dependencias**: `./gradlew clean build`.

## Versión actual

- Mínimo: API 26 (Android 8.0) · Objetivo: API 35 (Android 15)
