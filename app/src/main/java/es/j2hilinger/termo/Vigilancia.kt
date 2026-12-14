package es.j2hilinger.termo

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/**
 * Cada cierto tiempo lee el termo y comprueba que está como lo dejó la app la última vez
 * (encendido o apagado, consigna y modo Manual). Si alguien la ha cambiado desde
 * la app oficial o desde el propio termo, la vuelve a poner y avisa con una notificación.
 */
object Vigilancia {
    private const val TRABAJO = "vigilancia_consigna"

    fun programar(ctx: Context) {
        val cfg = Almacen(ctx).config()
        val wm = WorkManager.getInstance(ctx)
        if (!cfg.vigilar || !cfg.cuentaCompleta) {
            wm.cancelUniqueWork(TRABAJO)
            return
        }
        val minutos = cfg.intervaloVigilancia.coerceIn(15, 240).toLong()
        val peticion = PeriodicWorkRequestBuilder<VigilanciaWorker>(minutos, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork(TRABAJO, ExistingPeriodicWorkPolicy.UPDATE, peticion)
    }
}

class VigilanciaWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val alm = Almacen(ctx)
        val cfg = alm.config()
        if (!cfg.vigilar || !cfg.programacionActiva || !cfg.cuentaCompleta) return@withContext Result.success()

        // No interferir con un envío en curso o esperando reintento.
        val envios = try {
            WorkManager.getInstance(ctx).getWorkInfosForUniqueWork(Envio.TRABAJO).get()
        } catch (_: Exception) {
            emptyList()
        }
        if (envios.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED ||
                it.state == WorkInfo.State.BLOCKED }
        ) return@withContext Result.success()

        val esperada = alm.esperada()
        val ahora = System.currentTimeMillis()
        if (esperada != null && ahora - esperada.hora < 3 * 60_000L) return@withContext Result.success()
        // Si la app aún no ha mandado nada, manda el programa.
        val objetivo = esperada?.objetivo
            ?: Horario.vigente(cfg.eventos, LocalDateTime.now())?.objetivo
            ?: return@withContext Result.success()

        try {
            val estado = AristonApi(cfg.usuario, Cifrado.descifrar(cfg.clave)).leerEstado(cfg.gateway)
            alm.guardarEstado(estado)
            val problema = Horario.discrepancia(estado, objetivo, cfg.forzarManual)
            if (problema == null) {
                alm.guardarVigilancia(ResultadoVigilancia(ahora, "todo correcto (${if (estado.encendido == false) "apagado" else grados(estado.consigna)})", true))
            } else {
                Registro.anotar(ctx, "Vigilancia: $problema → se vuelve a dejar ${objetivo.descripcion}.", "AVISO")
                Notificaciones.aviso(
                    ctx, "Termo corregido: ${objetivo.descripcion}",
                    "Alguien lo había cambiado: $problema. Se ha vuelto a poner lo programado.", error = true,
                )
                alm.guardarVigilancia(ResultadoVigilancia(ahora, "corregido: $problema", false))
                Envio.encolar(ctx, objetivo, "vigilancia: $problema")
            }
        } catch (e: Exception) {
            val anterior = alm.ultimaVigilancia()
            if (anterior == null || !anterior.texto.startsWith("sin conexión")) {   // no llenar el registro
                Registro.anotar(ctx, "Vigilancia: no se pudo leer el termo (${e.message}).", "AVISO")
            }
            alm.guardarVigilancia(ResultadoVigilancia(ahora, "sin conexión con el termo", false))
        }
        Result.success()
    }
}
