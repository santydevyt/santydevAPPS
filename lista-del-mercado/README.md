# Lista del Mercado 🛒

Aplicación Android para armar la lista del mercado **dictando por voz**, sin internet y sin depender de Google.

![Captura de la app](docs/screenshot.png)

## Descargar

Descarga el APK más reciente desde la sección **Releases** de este repositorio.

- Versión actual: **v1.3**
- Tamaño: ~50 MB (incluye el modelo de voz en español)
- Requisitos: **Android 7.0 o superior** (probado en Android 10 y Android 13)
- Arquitecturas: `arm64-v8a`, `armeabi-v7a`, `x86_64`

## Funciones

- Dictado por voz en español **100% offline** con [Vosk](https://alphacephei.com/vosk/) y el modelo `vosk-model-small-es-0.42`.
- Agrega productos dichos en una frase, separados por pausas o por "y".
- Marca productos como comprados, edítalos o elimínalos.
- Filtros: todos, pendientes y comprados.
- Copia la lista al portapapeles con un toque.
- Deshacer al limpiar los comprados.
- Guarda la lista en el teléfono (sobrevive al cerrar la app).

## Instalación

1. Descarga el APK de **Releases**.
2. En el teléfono, permite instalar aplicaciones de origen desconocido para el navegador o el gestor de archivos.
3. Abre el APK e instala.
4. Acepta el permiso de micrófono.

En el **primer arranque** la app copia el modelo de voz (~58 MB) a su almacenamiento interno. Puede tardar unos segundos y el primer dictado puede esperar un poco; después todo es instantáneo.

## Cómo funciona

La app es una página web dentro de un `WebView`. Como Android no incluye la Web Speech API, la app expone un puente nativo que:

- Captura audio con `AudioRecord` a 16 kHz.
- Reconoce con Vosk de forma local (modelo incluido en `assets/model`, copiado a `filesDir` la primera vez).
- Emula la API `SpeechRecognition` para que el HTML original funcione sin cambios.
- Usa el portapapeles nativo de Android.

Si el modelo no se pudiera cargar, usa el servicio de voz del sistema como respaldo.

## Compilar

Requisitos:

- JDK 17
- Android SDK con `platforms;android-33` y `build-tools;33.0.2`
- Python 3 + Pillow
- `curl`, `unzip`, `zip`

```bash
export ANDROID_SDK_ROOT="$HOME/android-sdk"
./build.sh
```

`build.sh` descarga automáticamente Vosk, JNA, el modelo de español y genera:

- `ListaDelMercado.apk` (firmado con `keystore.jks` local)
- `docs/screenshot.png` solo está versionado; los iconos se generan con `make_icons.py`

El `keystore.jks` **no se sube al repositorio**. Guarda el tuyo: sin la misma firma no se pueden publicar actualizaciones.

## Estructura

```
AndroidManifest.xml          Manifiesto de la app
java/.../MainActivity.java   WebView + puente de voz/portapapeles
assets/index.html            Interfaz (HTML/CSS/JS)
assets/speech-shim.js        Emulación de SpeechRecognition
res/                         Recursos e iconos
build.sh                     Compilación sin Gradle
make_icons.py                Genera los iconos
PRIVACY.md                   Política de privacidad
```

## Privacidad

La app no recopila ni envía datos. El audio se procesa en el propio teléfono y no se guarda. La lista se almacena localmente. Ver [PRIVACY.md](PRIVACY.md).

## Licencia

Código de la app: **GNU General Public License v3.0** (GPL-3.0) — ver [LICENSE](../LICENSE).

Lista del Mercado es software libre: puedes redistribuirlo y/o modificarlo bajo los términos de la GPLv3 publicada por la Free Software Foundation. Se entrega **sin garantía**. Si distribuyes una versión modificada, debes publicar su código fuente bajo la misma licencia.

Componentes de terceros: ver [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
