# Mis Finanzas · Widget Nativo Android + Google Sheets

Aplicación ligera y **Widget nativo (`4×2` redimensionable)** para pantalla de inicio de Android, conectada directamente a una hoja de cálculo de Google Sheets mediante **Google Apps Script** (sin servidores externos ni bases de datos intermedias).

## Descarga directa para Android

👉 **[Descargar `MisFinanzasWidget.apk` (v1.0.5) desde Releases](https://github.com/bySader/finanzas-widget-android/raw/main/releases/MisFinanzasWidget-v1.0.5.apk)**

Compatible con **Android 6.0 hasta Android 16** (Samsung Galaxy One UI, Xiaomi HyperOS/MIUI, Motorola, Pixel, etc.), firmado con esquemas **v1 + v2 + v3**.

---

## Instalación en Samsung Galaxy (One UI 6 / 7)

Debido a que es una app personal compilada fuera de Google Play Store, Samsung y Google Play Protect muestran dos avisos preventivos al instalar cualquier APK propio:

1. **Bloqueador automático de Samsung (solo durante la instalación):**
   - Abre **Ajustes → Seguridad y privacidad → Bloqueador automático**.
   - Desactívalo temporalmente mientras instalas el APK *(puedes volver a activarlo apenas termine la instalación)*.
2. **Aviso de Google Play Protect:**
   - Si aparece *"Play Protect no reconoce al desarrollador"* o *"Se bloqueó una app"*, toca **Más detalles → Instalar de todas formas**.
   - Si el botón no aparece habilitado: abre **Play Store → tu perfil (arriba a la derecha) → Play Protect → engrane (⚙) → Pausar análisis de apps con Play Protect**, instala el `.apk` y vuelve a activarlo enseguida.

---

## Conexión con tu Google Sheet (2 minutos)

1. Abre tu hoja de cálculo en Google Sheets y ve a **Extensiones → Apps Script**.
2. Pega el contenido de [`google-apps-script/Code.gs`](google-apps-script/Code.gs).
3. Haz clic en **Implementar → Nueva implementación → Aplicación web**:
   - **Ejecutar como:** `Yo`
   - **Quién tiene acceso:** `Cualquier persona`
4. Copia la URL `/exec`, abre la app **Mis Finanzas** en tu Android, toca **`⚙`** y pégala.
5. Mantén presionada la pantalla de inicio de tu Android → **Widgets** → agrega **Mis Finanzas · Resumen**.

## Compilación desde código fuente

```bash
cd android-app
python3 generate_assets.py
./build_apk.sh
```
