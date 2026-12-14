package es.j2hilinger.termo

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Pone en cola una orden para el termo. Una orden nueva sustituye a la que estuviera pendiente. */
object Envio {
    const val TRABAJO = "envio_consigna"

    fun encolar(ctx: Context, objetivo: Objetivo, motivo: String) {
        // Lo que el termo debe tener a partir de ahora: la vigilancia compara con esto.
        Almacen(ctx).guardarEsperada(Esperada(objetivo, System.currentTimeMillis(), motivo))
        val peticion = OneTimeWorkRequestBuilder<EnvioWorker>()
            .setInputData(workDataOf("encendido" to objetivo.encendido, "temp" to (objetivo.temp ?: -1), "motivo" to motivo))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(TRABAJO, ExistingWorkPolicy.REPLACE, peticion)
        Registro.anotar(ctx, "Orden en cola: ${objetivo.descripcion} ($motivo).")
    }
}

/**
 * Lleva el termo al estado pedido: lo enciende o apaga si hace falta, pasa a Manual y fija la
 * consigna, y luego comprueba. Reintenta si falla.
 */
class EnvioWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    companion object {
        const val MAX_INTENTOS = 5
        const val ESPERA_VERIFICACION_MS = 20_000L
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val objetivo = Objetivo(
            inputData.getBoolean("encendido", true),
            inputData.getInt("temp", -1).takeIf { it >= 0 },
        )
        val motivo = inputData.getString("motivo") ?: ""
        val alm = Almacen(ctx)
        val cfg = alm.config()
        val intento = runAttemptCount + 1
        if (!cfg.cuentaCompleta) {
            fallo(alm, objetivo, motivo, "falta configurar la cuenta de Ariston NET")
            return@withContext Result.failure()
        }
        Registro.anotar(ctx, "Enviando: ${objetivo.descripcion} ($motivo)" + if (intento > 1) " · intento $intento" else "")
        try {
            val api = AristonApi(cfg.usuario, Cifrado.descifrar(cfg.clave))
            var estado = api.leerEstado(cfg.gateway)
            if (!objetivo.encendido) {
                if (estado.encendido != false) {
                    api.ponerEncendido(cfg.gateway, false)
                    Registro.anotar(ctx, "Orden enviada: apagar.")
                } else {
                    Registro.anotar(ctx, "El termo ya estaba apagado.")
                }
            } else {
                if (estado.encendido != true) {
                    api.ponerEncendido(cfg.gateway, true)
                    Registro.anotar(ctx, "Orden enviada: encender.")
                }
                objetivo.temp?.let { temp ->
                    if (cfg.forzarManual && estado.modo != null && estado.modo != MODO_MANUAL) {
                        Registro.anotar(ctx, "El termo está en modo «${textoModo(estado.modo)}» → se pasa a Manual.")
                        api.ponerModo(cfg.gateway, MODO_MANUAL)
                    }
                    api.ponerTemperatura(cfg.gateway, temp)
                    Registro.anotar(ctx, "Orden enviada: consigna $temp °C.")
                }
            }
            if (cfg.verificar) {
                delay(ESPERA_VERIFICACION_MS)
                estado = api.leerEstado(cfg.gateway)
                Horario.discrepancia(estado, objetivo, cfg.forzarManual)?.let { problema ->
                    alm.guardarEstado(estado)
                    throw ErrorTermo("tras la orden, $problema")
                }
            }
            alm.guardarEstado(estado.copy(leido = System.currentTimeMillis()))
            alm.guardarUltimoEnvio(UltimoEnvio(System.currentTimeMillis(), objetivo.descripcion, motivo, true, ""))
            Registro.anotar(ctx, "✔ ${objetivo.frase}" + if (cfg.verificar) " (comprobado)." else ".")
            if (cfg.notificarExitos) Notificaciones.aviso(ctx, objetivo.frase, motivo, error = false)
            Result.success()
        } catch (e: CancellationException) {
            throw e                     // llegó otra orden más reciente
        } catch (e: ErrorPermanente) {
            fallo(alm, objetivo, motivo, e.message ?: "error")
            Result.failure()
        } catch (e: Exception) {
            val detalle = e.message ?: e.javaClass.simpleName
            if (intento >= MAX_INTENTOS) {
                fallo(alm, objetivo, motivo, "$detalle (tras $intento intentos)")
                Result.failure()
            } else {
                Registro.anotar(ctx, "✖ No se pudo dejar el termo ${objetivo.descripcion}: $detalle. Se reintentará.", "AVISO")
                alm.guardarUltimoEnvio(UltimoEnvio(System.currentTimeMillis(), objetivo.descripcion, motivo, false,
                    "$detalle; reintentando"))
                Result.retry()
            }
        }
    }

    private fun fallo(alm: Almacen, objetivo: Objetivo, motivo: String, detalle: String) {
        val ctx = applicationContext
        Registro.anotar(ctx, "✖ Se abandona la orden (${objetivo.descripcion}): $detalle", "ERROR")
        alm.guardarUltimoEnvio(UltimoEnvio(System.currentTimeMillis(), objetivo.descripcion, motivo, false, detalle))
        Notificaciones.aviso(ctx, "No se pudo dejar el termo ${objetivo.descripcion}", detalle, error = true)
    }

    override suspend fun getForegroundInfo(): ForegroundInfo =
        ForegroundInfo(Notificaciones.ID_PROGRESO, Notificaciones.progreso(applicationContext))
}

object Notificaciones {
    private const val CANAL_AVISOS = "avisos"
    private const val CANAL_PROGRESO = "progreso"
    const val ID_PROGRESO = 10
    private const val ID_AVISO = 11

    fun crearCanales(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CANAL_AVISOS, "Avisos del termo", NotificationManager.IMPORTANCE_DEFAULT)
        )
        nm.createNotificationChannel(
            NotificationChannel(CANAL_PROGRESO, "Envío en curso", NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun abrirApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    fun progreso(ctx: Context): Notification {
        crearCanales(ctx)
        return NotificationCompat.Builder(ctx, CANAL_PROGRESO)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Enviando la orden al termo…")
            .setOngoing(true)
            .build()
    }

    @SuppressLint("MissingPermission")
    fun aviso(ctx: Context, titulo: String, texto: String, error: Boolean) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        crearCanales(ctx)
        val n = NotificationCompat.Builder(ctx, CANAL_AVISOS)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(titulo)
            .setContentText(texto)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texto))
            .setColor(if (error) 0xFFB91C1C.toInt() else 0xFF15803D.toInt())
            .setContentIntent(abrirApp(ctx))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(ctx).notify(ID_AVISO, n)
    }
}

fun Int.enGrados(): String = String.format(Locale.ROOT, "%d °C", this)
