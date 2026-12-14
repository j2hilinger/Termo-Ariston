package es.j2hilinger.termo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDateTime

class HorarioTest {
    private val todos = (0..6).toSet()
    private val ev = listOf(
        Evento(12, 0, 80, todos, id = 1),
        Evento(18, 0, 60, todos, id = 2),
        Evento(7, 30, 70, setOf(5, 6), id = 3),
        Evento(23, 0, 45, setOf(6), activo = false, id = 4),
    )
    private val lunes = LocalDateTime.of(2026, 12, 14, 0, 0)   // lunes

    @Test fun vigenteVieneDelDomingo() {
        val (t, e) = Horario.vigente(ev, lunes.withHour(8))!!
        assertEquals(LocalDateTime.of(2026, 12, 13, 18, 0), t)
        assertEquals(60, e.temp)
    }

    @Test fun aLaHoraExactaYaManda() {
        assertEquals(Objetivo(true, 80), Horario.vigente(ev, lunes.withHour(12))!!.objetivo)
    }

    @Test fun proximoSaltaAlSabado() {
        val (t, e) = Horario.proximo(ev, LocalDateTime.of(2026, 12, 18, 19, 0))!!
        assertEquals(LocalDateTime.of(2026, 12, 19, 7, 30), t)
        assertEquals(70, e.temp)
    }

    @Test fun ocurrenciasCruzanLaSemana() {
        val occ = Horario.ocurrencias(ev, LocalDateTime.of(2026, 12, 13, 17, 0), lunes.withHour(12))
        assertEquals(listOf(60, 80), occ.map { it.second.temp })
        assertTrue(Horario.ocurrencias(ev, lunes, lunes).isEmpty())
    }

    @Test fun conflictos() {
        assertNotNull(Horario.conflicto(ev, Evento(12, 0, 50, setOf(2))))
        assertNull(Horario.conflicto(ev, Evento(12, 0, 50, setOf(2), id = 1), ignorarId = 1))
        assertNull(Horario.conflicto(ev, Evento(23, 0, 50, setOf(6))))     // el otro está inactivo
    }

    @Test fun segmentosCubrenLaSemana() {
        val s = Horario.segmentos(ev)
        assertEquals(0, s.first().inicio)
        assertEquals(7 * 1440, s.last().fin)
        s.zipWithNext().forEach { (a, b) -> assertEquals(a.fin, b.inicio) }
        assertEquals(Objetivo(true, 60), s.first().objetivo)
        assertTrue(Horario.segmentos(emptyList()).isEmpty())
    }

    @Test fun textoFalta() {
        assertEquals("dentro de 2 h 15 min", Horario.textoFalta(Duration.ofMinutes(135)))
        assertEquals("dentro de 1 d 2 h", Horario.textoFalta(Duration.ofHours(26)))
    }

    @Test fun jsonIdaYVuelta() {
        val vuelta = Almacen.eventosDesdeJson(Almacen.eventosAJson(ev))
        assertEquals(Horario.ordenar(ev), vuelta)
    }

    @Test fun vigilanciaDetectaCambios() {
        val a80 = Objetivo(true, 80)
        val bien = EstadoTermo(agua = 55.0, consigna = 80.0, modo = MODO_MANUAL, encendido = true)
        assertNull(Horario.discrepancia(bien, a80, exigirManual = true))
        val otraConsigna = bien.copy(consigna = 50.0)
        assertEquals("la consigna estaba en 50 °C", Horario.discrepancia(otraConsigna, a80, true))
        val otroModo = bien.copy(modo = 5)
        assertEquals("el modo era «Programa del termo»", Horario.discrepancia(otroModo, a80, true))
        assertNull(Horario.discrepancia(otroModo, a80, exigirManual = false))
        assertTrue(Horario.discrepancia(otraConsigna.copy(modo = 5), a80, true)!!.contains(" y "))
        assertNull(Horario.discrepancia(bien.copy(consigna = null), a80, true))   // sin dato: no se toca
        // encendido / apagado
        assertEquals("estaba apagado", Horario.discrepancia(bien.copy(encendido = false), a80, true))
        assertEquals("estaba encendido", Horario.discrepancia(bien, Objetivo(false, 80), true))
        assertNull(Horario.discrepancia(bien.copy(encendido = false, consigna = 40.0), Objetivo(false, 80), true))
        // «Encender» sin consigna conocida: solo importa que esté encendido
        assertNull(Horario.discrepancia(bien.copy(consigna = 45.0, modo = 5), Objetivo(true, null), true))
    }

    @Test fun apagarYEncender() {
        val todos = (0..6).toSet()
        val p = listOf(
            Evento(6, 0, 60, todos, id = 10, accion = Accion.ENCENDER),
            Evento(12, 0, 80, todos, id = 11),
            Evento(23, 0, 60, todos, id = 12, accion = Accion.APAGAR),
        )
        // De madrugada: apagado (desde las 23:00), recordando 80 °C
        assertEquals(Objetivo(false, 80), Horario.vigente(p, lunes.withHour(3))!!.objetivo)
        // A las 06:00 se enciende con la última consigna (80 °C)
        assertEquals(Objetivo(true, 80), Horario.vigente(p, lunes.withHour(7))!!.objetivo)
        // Tramos del lunes: OFF hasta las 6, ON con 80 hasta las 23, OFF después
        val s = Horario.segmentos(p).filter { it.inicio < 1440 }
        assertEquals(listOf(Objetivo(false, 80), Objetivo(true, 80), Objetivo(true, 80), Objetivo(false, 80)),
            s.map { it.objetivo })
        assertEquals("apagado", Objetivo(false, 80).descripcion)
        assertEquals("encendido", Objetivo(true, null).descripcion)
    }
}
