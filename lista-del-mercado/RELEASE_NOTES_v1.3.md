# Lista del Mercado v1.3

Tercera versión pública. Incluye reconocimiento de voz **offline** y correcciones de compatibilidad.

## Destacado

- Motor de voz **Vosk** con modelo español embebido: funciona sin Google y sin internet.
- Reconocimiento nativo en Android (Web Speech API no existe en WebView).
- Si el modelo offline falla, usa el servicio de voz del sistema como respaldo.
- Portapapeles nativo para "Copiar lista".
- Copia automática del modelo a almacenamiento interno en el primer arranque.

## Compatibilidad

- **Android 7.0+** (probado en Android 10 y Android 13).
- Arquitecturas: `arm64-v8a`, `armeabi-v7a`, `x86_64`.
- Correcciones para Android 10 / WebView 74:
  - JavaScript compatible (sin `??`).
  - Respaldos de CSS para `gap` y `dvh`.
  - Renderizado por software en Android ≤ 10 para evitar cierres del WebView.

## Verificación

El APK está firmado con la clave del autor. Comprueba el SHA-256 publicado junto al archivo.

## Código fuente y licencia

Código fuente: https://github.com/santydevyt/santydevAPPS

Este programa es software libre bajo **GPL-3.0**. Puedes redistribuirlo y/o modificarlo bajo los términos de la licencia; se entrega sin garantía.

## Instalación

Descarga el APK desde este release, permite la instalación desde orígenes desconocidos e instala. Acepta el permiso de micrófono. El primer arranque copia el modelo de voz (~58 MB).
