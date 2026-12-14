package es.j2hilinger.termo

import java.time.Duration
import java.time.LocalDateTime
import java.util.Locale
import kotlin.random.Random

val DIAS_CORTO = listOf("L", "M", "X", "J", "V", "S", "D")
val DIAS_LARGO = listOf("lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo")

const val MODO_MANUAL = 1

/** Qué hace un cambio programado. */
enum class Accion(val clave: String, val texto: String) {
    CONSIGNA("consigna", "Temperatura"),   // enciende (si estaba apagado) y fija la consigna
    ENCENDER("encender", "Encender"),      // enciende con la última consigna
    APAGAR("apagar", "Apagar");

    companion object {
        fun de(clave: String?): Accion = entries.firstOrNull { it.clave == clave } ?: CONSIGNA
    }
}

/** Un cambio programado: a una hora, unos días de la semana (0 = lunes … 6 = domingo). */
data class Evento(
    val hora: Int,
    val minuto: Int,
    val temp: Int,
    val dias: Set<Int>,
    val activo: Boolean = true,
    val nota: String = "",
    val id: Long = nuevoId(),
    val accion: Accion = Accion.CONSIGNA,
) {
    val horaTexto: String get() = String.format(Locale.ROOT, "%02d:%02d", hora, minuto)
    val minutoDelDia: Int get() = hora * 60 + minuto

    /** Texto corto: «80 °C», «encender», «apagar». */
    val descripcion: String
        get() = when (accion) {
            Accion.CONSIGNA -> "$temp °C"
            Accion.ENCENDER -> "encender"
            Accion.APAGAR -> "apagar"
        }

    companion object {
        fun nuevoId(): Long = System.currentTimeMillis() * 1000 + Random.nextInt(1000)
    }
}

/** Lo que debe tener el termo: encendido o apagado y, si se conoce, la consigna. */
data class Objetivo(val encendido: Boolean, val temp: Int?) {

    /** «80 °C», «apagado» o «encendido». */
    val descripcion: String
        get() = when {
            !encendido -> "apagado"
            temp != null -> "$temp °C"
            else -> "encendido"
        }

    /** «Termo a 80 °C», «Termo apagado», «Termo encendido». */
    val frase: String
        get() = when {
            !encendido -> "Termo apagado"
            temp != null -> "Termo a $temp °C"
            else -> "Termo encendido"
        }

    /** Estado tras aplicar un cambio programado. Encender y apagar conservan la última consigna. */
    fun tras(e: Evento): Objetivo = when (e.accion) {
        Accion.CONSIGNA -> Objetivo(true, e.temp)
        Accion.ENCENDER -> Objetivo(true, temp)
        Accion.APAGAR -> Objetivo(false, temp)
    }
}

/** El cambio que manda ahora, cuándo empezó y el estado que deja. */
data class Vigente(val instante: LocalDateTime, val evento: Evento, val objetivo: Objetivo)

/** Tramo de la semana en minutos (lunes 00:00 = 0) con el estado que debe tener el termo. */
data class Tramo(val inicio: Int, val fin: Int, val objetivo: Objetivo)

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
    val vigilar: Boolean = true,            // comprobar cada cierto tiempo que nadie ha cambiado el termo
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

data class UltimoEnvio(val hora: Long, val texto: String, val motivo: String, val ok: Boolean, val detalle: String)

/** Lo último que ha mandado la app (del programa o una orden manual). La vigilancia compara con esto. */
data class Esperada(val objetivo: Objetivo, val hora: Long, val motivo: String)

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

    /**
     * El último cambio que ya debería haberse aplicado y el estado que deja. Se recorren dos
     * semanas para que «Encender» sepa qué consigna había antes de apagar.
     */
    fun vigente(eventos: List<Evento>, ahora: LocalDateTime): Vigente? {
        val occ = ocurrencias(eventos, ahora.minusDays(14), ahora)
        if (occ.isEmpty()) return null
        var objetivo = Objetivo(true, null)
        for ((_, e) in occ) objetivo = objetivo.tras(e)
        val (t, e) = occ.last()
        return Vigente(t, e, objetivo)
    }

    fun proximo(eventos: List<Evento>, ahora: LocalDateTime) =
        ocurrencias(eventos, ahora, ahora.plusDays(7)).firstOrNull()

    /** Dos cambios activos a la misma hora el mismo día no tienen sentido. */
    fun conflicto(eventos: List<Evento>, nuevo: Evento, ignorarId: Long? = null): String? {
        if (!nuevo.activo) return null
        for (e in eventos) {
            if (e.id == ignorarId || !e.activo || e.minutoDelDia != nuevo.minutoDelDia) continue
            val comunes = (e.dias intersect nuevo.dias).sorted()
            if (comunes.isNotEmpty()) {
                return "Ya hay otro cambio a las ${e.horaTexto} (${e.descripcion}) el " +
                    comunes.joinToString(", ") { DIAS_LARGO[it] } + "."
            }
        }
        return null
    }

    /** Tramos de la semana con el estado que debe tener el termo; lunes 00:00 = 0. */
    fun segmentos(eventos: List<Evento>): List<Tramo> {
        val occ = eventos.filter { it.activo }
            .flatMap { e -> e.dias.map { d -> (d * 1440 + e.minutoDelDia) to e } }
            .sortedBy { it.first }
        if (occ.isEmpty()) return emptyList()
        // Primera vuelta a la semana: con qué estado se llega al lunes a las 00:00.
        var objetivo = Objetivo(true, null)
        for ((_, e) in occ) objetivo = objetivo.tras(e)
        val tramos = mutableListOf<Tramo>()
        var t0 = 0
        for ((t, e) in occ) {
            if (t > t0) tramos += Tramo(t0, t, objetivo)
            objetivo = objetivo.tras(e)
            t0 = t
        }
        tramos += Tramo(t0, 7 * 1440, objetivo)
        return tramos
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
     * Compara el estado leído con lo que debería tener. Devuelve qué está mal (para el aviso)
     * o null si todo está bien. Un dato que no se conoce no cuenta como error.
     */
    fun discrepancia(estado: EstadoTermo, objetivo: Objetivo, exigirManual: Boolean): String? {
        val partes = mutableListOf<String>()
        if (!objetivo.encendido) {
            if (estado.encendido == true) partes += "estaba encendido"
        } else {
            if (estado.encendido == false) partes += "estaba apagado"
            val t = objetivo.temp
            val c = estado.consigna
            if (t != null) {
                if (c != null && kotlin.math.abs(c - t) >= 0.6) partes += "la consigna estaba en ${grados(c)}"
                if (exigirManual && estado.modo != null && estado.modo != MODO_MANUAL) {
                    partes += "el modo era «${textoModo(estado.modo)}»"
                }
            }
        }
        return partes.takeIf { it.isNotEmpty() }?.joinToString(" y ")
    }

    fun describir(t: LocalDateTime, e: Evento) = "${DIAS_LARGO[t.dayOfWeek.value - 1]} a las ${e.horaTexto}"
}
