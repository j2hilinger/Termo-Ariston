package es.j2hilinger.termo

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Solo hay una alarma programada a la vez: la del próximo cambio. Cuando salta, se envía
 * la consigna y se programa la siguiente.
 */
object Alarmas {

    private fun intento(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, 1, Intent(ctx, AlarmaReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun puedeExactas(ctx: Context): Boolean {
        val am = ctx.getSystemService(AlarmManager::class.java)
        return Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
    }

    fun reprogramar(ctx: Context, desde: LocalDateTime = LocalDateTime.now()) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val alm = Almacen(ctx)
        val cfg = alm.config()
        val pi = intento(ctx)
        am.cancel(pi)
        val prox = if (cfg.programacionActiva) Horario.proximo(cfg.eventos, desde) else null
        if (prox == null) {
            alm.proximaAlarma = 0L
            return
        }
        val ms = prox.first.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (puedeExactas(ctx)) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)   // puede retrasarse unos minutos
        }
        alm.proximaAlarma = ms
    }

    /** Envía lo que toca ahora según el programa. Devuelve el estado enviado o null. */
    fun aplicarVigente(ctx: Context, motivo: String): Objetivo? {
        val cfg = Almacen(ctx).config()
        val v = Horario.vigente(cfg.eventos, LocalDateTime.now()) ?: return null
        Envio.encolar(ctx, v.objetivo, "$motivo; vigente desde el ${Horario.describir(v.instante, v.evento)}")
        return v.objetivo
    }
}

/** Salta a la hora de cada cambio. */
class AlarmaReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val ahora = LocalDateTime.now()
        val cfg = Almacen(ctx).config()
        if (cfg.programacionActiva) {
            // Unos segundos de margen por si la alarma llega un instante antes de la hora exacta.
            Horario.vigente(cfg.eventos, ahora.plusSeconds(5))?.let { v ->
                Envio.encolar(ctx, v.objetivo, "programa del ${Horario.describir(v.instante, v.evento)}")
            }
        }
        Alarmas.reprogramar(ctx, ahora.plusSeconds(5))
    }
}

/** Al encender el móvil, actualizar la app o cambiar la hora: se vuelven a programar las alarmas. */
class ArranqueReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Alarmas.reprogramar(ctx)
        Vigilancia.programar(ctx)
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val cfg = Almacen(ctx).config()
        if (cfg.programacionActiva && cfg.aplicarAlEncender && cfg.cuentaCompleta) {
            Registro.anotar(ctx, "Móvil encendido: se aplica la consigna que toca.")
            Alarmas.aplicarVigente(ctx, "al encender el móvil")
        }
    }
}
