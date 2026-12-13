package es.j2hilinger.termo

import java.time.Duration
import java.time.LocalDateTime
import java.util.Locale
import kotlin.random.Random

val DIAS_CORTO = listOf("L", "M", "X", "J", "V", "S", "D")
val DIAS_LARGO = listOf("lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo")

const val MODO_MANUAL = 1

/** Un cambio programado: a una hora, unos días de la semana (0 = lunes … 6 = domingo), una consigna. */
data class Evento(
    val hora: Int,
    val minuto: Int,
    val temp: Int,
    val dias: Set<Int>,
    val activo: Boolean = true,
    val nota: String = "",
    val id: Long = nuevoId(),
) {
    val horaTexto: String get() = String.format(Locale.ROOT, "%02d:%02d", hora, minuto)
    val minutoDelDia: Int get() = hora * 60 + minuto

    companion object {
        fun nuevoId(): Long = System.currentTimeMillis() * 1000 + Random.nextInt(1000)
    }
}

data class Config(
    val usuario: String = "",
    val clave: String = "",            // cifrada con el almacén de claves de Android
    val gateway: String = "",
    val nombreTermo: String = "",
    val programacionActiva: Boolean = true,
    val forzarManual: Boolean = true,
    val verificar: Boolean = true,
    val aplicarAlEncender: Boolean = true,
    val notificarExitos: Boolean = false,
    val tempMin: Int = 40,
    val tempMax: Int = 80,
    val vigilar: Boolean = true,            // comprobar cada cierto tiempo que nadie ha cambiado la consigna
    val intervaloVigilancia: Int = 30,      // minutos (Android no permite menos de 15)
    val eventos: List<Evento> = emptyList(),
) {
    val cuentaCompleta: Boolean get() = usuario.isNotBlank() && clave.isNotEmpty() && gateway.isNotBlank()
}

data class EstadoTermo(
    val agua: Double? = null,
    val consigna: Double? = null,
    val modo: Int? = null,
    val encendido: Boolean? = null,
    val eco: Boolean? = null,
    val calentando: Boolean? = null,
    val leido: Long = 0L,
)

data class UltimoEnvio(val hora: Long, val temp: Int, val motivo: String, val ok: Boolean, val detalle: String)

/** La última consigna que ha mandado la app (del programa o un cambio inmediato). */
data class Esperada(val temp: Int, val hora: Long, val motivo: String)

data class ResultadoVigilancia(val hora: Long, val texto: String, val ok: Boolean)

data class Dispositivo(val gw: String, val nombre: String, val wheType: Int?)

val EVENTOS_EJEMPLO = listOf(
    Evento(12, 0, 80, (0..6).toSet(), nota = "Ejemplo", id = 1),
    Evento(18, 0, 60, (0..6).toSet(), nota = "Ejemplo", id = 2),
)

fun textoModo(modo: Int?): String = when (modo) {
    null -> "—"
    1 -> "Manual"
    5 -> "Programa del termo"
    8 -> "Noche"
    else -> "Modo $modo"
}

fun grados(v: Double?): String = if (v == null || v.isNaN()) "—" else String.format(Locale.ROOT, "%.0f °C", v)

/** Lógica del programa semanal (sin Android, se prueba con JUnit). */
object Horario {

    /** Cambios activos con  desde < instante <= hasta, en orden. */
    fun ocurrencias(eventos: List<Evento>, desde: LocalDateTime, hasta: LocalDateTime): List<Pair<LocalDateTime, Evento>> {
        if (!hasta.isAfter(desde)) return emptyList()
        val res = mutableListOf<Pair<LocalDateTime, Evento>>()
        var dia = desde.toLocalDate()
        while (!dia.isAfter(hasta.toLocalDate())) {
            val wd = dia.dayOfWeek.value - 1
            for (e in eventos) {
                if (e.activo && wd in e.dias) {
                    val t = dia.atTime(e.hora, e.minuto)
                    if (t.isAfter(desde) && !t.isAfter(hasta)) res += t to e
                }
            }
            dia = dia.plusDays(1)
        }
        return res.sortedBy { it.first }
    }

    /** El último cambio que ya debería haberse aplicado: el que manda ahora. */
    fun vigente(eventos: List<Evento>, ahora: LocalDateTime) =
        ocurrencias(eventos, ahora.minusDays(7), ahora).lastOrNull()

    fun proximo(eventos: List<Evento>, ahora: LocalDateTime) =
        ocurrencias(eventos, ahora, ahora.plusDays(7)).firstOrNull()

    /** Dos cambios activos a la misma hora el mismo día no tienen sentido. */
    fun conflicto(eventos: List<Evento>, nuevo: Evento, ignorarId: Long? = null): String? {
        if (!nuevo.activo) return null
        for (e in eventos) {
            if (e.id == ignorarId || !e.activo || e.minutoDelDia != nuevo.minutoDelDia) continue
            val comunes = (e.dias intersect nuevo.dias).sorted()
            if (comunes.isNotEmpty()) {
                return "Ya hay otro cambio a las ${e.horaTexto} (${e.temp} °C) el " +
                    comunes.joinToString(", ") { DIAS_LARGO[it] } + "."
            }
        }
        return null
    }

    /** Tramos (minuto inicial, minuto final, consigna) de la semana; lunes 00:00 = 0. */
    fun segmentos(eventos: List<Evento>): List<Triple<Int, Int, Int>> {
        val occ = eventos.filter { it.activo }
            .flatMap { e -> e.dias.map { d -> (d * 1440 + e.minutoDelDia) to e.temp } }
            .sortedBy { it.first }
        if (occ.isEmpty()) return emptyList()
        val segs = mutableListOf<Triple<Int, Int, Int>>()
        var actual = occ.last().second      // el lunes a las 00:00 manda el último cambio de la semana
        var t0 = 0
        for ((t, temp) in occ) {
            if (t > t0) segs += Triple(t0, t, actual)
            actual = temp
            t0 = t
        }
        segs += Triple(t0, 7 * 1440, actual)
        return segs
    }

    fun ordenar(eventos: List<Evento>): List<Evento> =
        eventos.sortedWith(compareBy({ it.minutoDelDia }, { it.dias.minOrNull() ?: 9 }, { it.temp }))

    fun textoFalta(d: Duration): String {
        val m = d.toMinutes()
        if (m < 1) return "en menos de 1 min"
        if (m < 60) return "dentro de $m min"
        val h = m / 60
        if (h < 24) return "dentro de $h h ${String.format(Locale.ROOT, "%02d", m % 60)} min"
        return "dentro de ${h / 24} d ${h % 24} h"
    }

    /**
     * Compara el estado leído con la consigna que debería tener. Devuelve qué está mal
     * (para el aviso) o null si todo está bien.
     */
    fun discrepancia(estado: EstadoTermo, objetivo: Int, exigirManual: Boolean): String? {
        val c = estado.consigna
        val consignaMal = c != null && kotlin.math.abs(c - objetivo) >= 0.6
        val modoMal = exigirManual && estado.modo != null && estado.modo != MODO_MANUAL
        if (!consignaMal && !modoMal) return null
        return buildList {
            if (consignaMal) add("la consigna estaba en ${grados(c)}")
            if (modoMal) add("el modo era «${textoModo(estado.modo)}»")
        }.joinToString(" y ")
    }

    fun describir(t: LocalDateTime, e: Evento) = "${DIAS_LARGO[t.dayOfWeek.value - 1]} a las ${e.horaTexto}"
}
