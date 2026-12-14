# Termo Ariston (Android)

App para programar la **temperatura de consigna** de un termo Ariston con wifi (Velis Pro Wifi / Fleck Duo, Velis Evo…) por **hora, minuto y día de la semana**, a través de la nube de Ariston NET.

Ejemplo: todos los días a las 12:00 → 80 °C; a las 18:00 → 60 °C.

Es la versión para móvil del «Programador de termo J2HILINGER» de PC. La ventaja es que el móvil siempre está encendido: no hace falta tener el PC en marcha.

## Instalar

1. En el móvil, abre la página **Releases** de este repositorio y descarga `TermoAriston.apk` de la última versión.
2. Ábrelo. Android pedirá permiso para «instalar apps de origen desconocido» desde el navegador o el gestor de archivos. Concédelo.
3. Las versiones nuevas se instalan encima de la anterior sin perder la configuración (todas van firmadas con la misma clave).

Cada vez que se sube un cambio a la rama `main`, GitHub Actions compila un APK nuevo y lo publica en Releases (pestaña **Actions** para ver el proceso).

## Primer uso

1. **Ajustes** (rueda dentada) → correo y contraseña de la app Ariston NET → **Buscar mis termos** → elige el termo → **Guardar**.
2. En **Ajustes → Para que los cambios salten a su hora**, deja todo con ✔:
   - **Alarmas exactas**: en Android 13 o posterior se concede solo; en Android 12 puede que tengas que permitirlo.
   - **Sin restricciones de batería**: muy recomendable para que el sistema no retrase los envíos.
   - **Notificaciones**: para avisarte si un envío falla.
3. En la pantalla principal, edita el programa. Cada cambio puede ser **Temperatura** (pone una consigna y, si estaba apagado, lo enciende), **Encender** (con la última consigna) o **Apagar**. Para editar el programa: **Añadir cambio**, toca un cambio para editarlo o eliminarlo, y usa el interruptor para activarlo o desactivarlo.

## Cómo funciona

- La app programa una **alarma exacta** del sistema para el próximo cambio. Cuando salta, aunque el móvil esté en reposo, envía la consigna y programa la siguiente.
- El envío pasa el termo a **Manual** si hace falta (solo en manual obedece la temperatura fijada), fija la consigna, espera 20 s y **comprueba** que el termo la ha aceptado.
- Si no hay conexión o el servidor falla, **reintenta** solo (a 1, 2, 4 y 8 minutos) y, si no lo consigue, te avisa con una notificación.
- Si el móvil estaba apagado a la hora de un cambio, al encenderlo aplica la consigna que corresponde.
- **Vigilancia** (activada por defecto, cada 30 min; se puede cambiar en Ajustes): la app lee el termo y comprueba que tiene la última consigna que mandó ella (del programa o un cambio inmediato) y que sigue en Manual. Si alguien la ha cambiado desde la app oficial o desde el propio termo, **la vuelve a poner y te avisa** con una notificación. Con la programación en pausa, la vigilancia también se detiene.
- **Cambio inmediato**: envía una consigna, o enciende o apaga, en el momento. Se mantiene hasta el siguiente cambio programado.
- **Programación activa**: si la desactivas, la app no envía nada automático. Al volver a activarla, aplica la consigna que toca.
- **Registro** (icono de lista): todo lo que ha hecho la app.
- La contraseña se guarda cifrada con el almacén de claves de Android.

> No uses a la vez la versión de PC y la de Android con programas distintos: las dos enviarían órdenes al mismo termo.

## Limitaciones

- La API de Ariston NET **no es oficial** (es la que usa la integración de Ariston para Home Assistant). Si Ariston la cambia, habrá que ajustar la app.
- La app usa las órdenes de la gama Velis Evo (`medPlantData`). Si tu termo no responde, abre **Ajustes → Diagnóstico del termo**, copia el resultado y con eso se ajusta.

## Para desarrolladores

- Kotlin + Jetpack Compose, minSdk 26 (Android 8), targetSdk 35.
- Compilar en local: `gradle assembleRelease` (con el SDK de Android instalado). Pruebas: `gradle testReleaseUnitTest`.
- **Firma del APK**: la clave no está en el repositorio. GitHub Actions la toma de dos secretos del repositorio (*Settings → Secrets and variables → Actions*):
  - `FIRMA_JKS`: el archivo `firma.jks` codificado en base64.
  - `FIRMA_CLAVE`: su contraseña.

  Con esos secretos todos los APK llevan la misma firma y cada versión se instala encima de la anterior. Sin ellos, el APK se firma con una clave temporal (sirve para probar, pero para actualizar hay que desinstalar antes).
- Compilar en local con la firma propia: copia `firma.jks` a `app/` y define la variable de entorno `FIRMA_CLAVE`.
