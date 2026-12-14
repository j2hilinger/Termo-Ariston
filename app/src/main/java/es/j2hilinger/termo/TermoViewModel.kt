package es.j2hilinger.termo

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.time.LocalDateTime

class TermoViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    private val alm = Almacen(app)

    var cfg by mutableStateOf(alm.config()); private set
    var estado by mutableStateOf(alm.estado()); private set
    var ultimoEnvio by mutableStateOf(alm.ultimoEnvio()); private set
    var ultimaVigilancia by mutableStateOf(alm.ultimaVigilancia()); private set
    var leyendo by mutableStateOf(false); private set
    var mensaje by mutableStateOf<String?>(null)
    var preguntaAplicar by mutableStateOf<String?>(null)

    init {
        if (cfg.cuentaCompleta) actualizarEstado(silencioso = true)
    }

    /** Lee de nuevo lo que hayan guardado las alarmas y los envíos en segundo plano. */
    fun recargar() {
        estado = alm.estado()
        ultimoEnvio = alm.ultimoEnvio()
        ultimaVigilancia = alm.ultimaVigilancia()
    }

    private fun guardar(nuevo: Config) {
        val ordenado = nuevo.copy(eventos = Horario.ordenar(nuevo.eventos))
        alm.guardar(ordenado)
        cfg = ordenado
        Alarmas.reprogramar(ctx)
        Vigilancia.programar(ctx)
    }

    // -- programa -------------------------------------------------------------
    fun guardarEvento(e: Evento, editando: Boolean) {
        val lista = if (editando) cfg.eventos.map { if (it.id == e.id) e else it } else cfg.eventos + e
        guardar(cfg.copy(eventos = lista))
        Registro.anotar(ctx, (if (editando) "Modificado" else "Añadido") +
            ": ${e.horaTexto} → ${e.descripcion} (${e.dias.sorted().joinToString("") { DIAS_CORTO[it] }})" +
            if (e.activo) "." else ", inactivo.")
    }

    fun borrarEvento(e: Evento) {
        guardar(cfg.copy(eventos = cfg.eventos.filter { it.id != e.id }))
        Registro.anotar(ctx, "Eliminado el cambio de las ${e.horaTexto} (${e.descripcion}).")
    }

    /** Devuelve un mensaje de error si choca con otro cambio activo. */
    fun alternarEvento(e: Evento): String? {
        val nuevo = e.copy(activo = !e.activo)
        Horario.conflicto(cfg.eventos, nuevo, e.id)?.let { return it }
        guardarEvento(nuevo, editando = true)
        return null
    }

    fun ponerProgramacion(activa: Boolean) {
        guardar(cfg.copy(programacionActiva = activa))
        if (activa) {
            Registro.anotar(ctx, "Programación reanudada.")
            if (cfg.cuentaCompleta) Alarmas.aplicarVigente(ctx, "programación reanudada")
        } else {
            Registro.anotar(ctx, "Programación en pausa: no se envían cambios automáticos.")
        }
    }

    // -- termo ----------------------------------------------------------------
    fun enviar(temp: Int) {
        if (!cfg.cuentaCompleta) {
            mensaje = "Primero configura la cuenta en Ajustes."
            return
        }
        Envio.encolar(ctx, Objetivo(true, temp), "orden manual")
        mensaje = "Enviando $temp °C al termo…"
    }

    /** Encender o apagar a mano. Al encender se conserva la última consigna enviada. */
    fun encenderApagar(encender: Boolean) {
        if (!cfg.cuentaCompleta) {
            mensaje = "Primero configura la cuenta en Ajustes."
            return
        }
        val temp = alm.esperada()?.objetivo?.temp ?: estado.consigna?.toInt()
        Envio.encolar(ctx, Objetivo(encender, temp), "orden manual")
        mensaje = if (encender) "Encendiendo el termo…" else "Apagando el termo…"
    }

    fun aplicarPrograma() {
        if (!cfg.cuentaCompleta) {
            mensaje = "Primero configura la cuenta en Ajustes."
            return
        }
        val t = Alarmas.aplicarVigente(ctx, "orden manual")
        mensaje = if (t == null) "No hay ningún cambio programado activo." else "Enviando: ${t.descripcion} (lo que toca ahora)…"
    }

    fun actualizarEstado(silencioso: Boolean = false) {
        if (!cfg.cuentaCompleta) {
            if (!silencioso) mensaje = "Primero configura la cuenta en Ajustes."
            return
        }
        val c = cfg
        viewModelScope.launch {
            leyendo = true
            try {
                val e = withContext(Dispatchers.IO) {
                    AristonApi(c.usuario, Cifrado.descifrar(c.clave)).leerEstado(c.gateway)
                }
                alm.guardarEstado(e)
                estado = e
            } catch (e: Exception) {
                if (!silencioso) mensaje = "No se pudo leer el termo: ${e.message}"
                Registro.anotar(ctx, "No se pudo leer el estado del termo: ${e.message}", "AVISO")
            } finally {
                leyendo = false
            }
        }
    }

    // -- ajustes --------------------------------------------------------------
    suspend fun buscarTermos(usuario: String, clave: String): List<Dispositivo> = withContext(Dispatchers.IO) {
        AristonApi(usuario, clave).termos()
    }

    fun claveGuardada(): String = Cifrado.descifrar(cfg.clave)

    fun guardarAjustes(nuevo: Config, claveNueva: String?) {
        val antes = cfg.cuentaCompleta
        val conClave = if (claveNueva.isNullOrEmpty()) nuevo.copy(clave = cfg.clave)
        else nuevo.copy(clave = Cifrado.cifrar(claveNueva))
        guardar(conClave.copy(eventos = cfg.eventos, programacionActiva = cfg.programacionActiva))
        Registro.anotar(ctx, "Cuenta y opciones guardadas.")
        if (cfg.cuentaCompleta) {
            actualizarEstado(silencioso = true)
            if (!antes && cfg.programacionActiva) {
                preguntaAplicar = Horario.vigente(cfg.eventos, LocalDateTime.now())?.objetivo?.descripcion
            }
        }
    }

    suspend fun diagnostico(): String = withContext(Dispatchers.IO) {
        val c = cfg
        val api = AristonApi(c.usuario, Cifrado.descifrar(c.clave))
        val privado = listOf("loc", "addr", "zip", "city", "lat", "lon", "owner", "user", "mail", "phone")
        val sb = StringBuilder("Termo Ariston (Android) · ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE}\n")
        try {
            val a = JSONArray(api.listaBruta())
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val visibles = o.keys().asSequence().filter { k -> privado.none { k.lowercase().contains(it) } }
                sb.append("Cuenta → ").append(visibles.joinToString(", ") { "$it=${o.opt(it)}" }).append('\n')
            }
        } catch (e: Exception) {
            sb.append("Cuenta → no se pudo listar (${e.message})\n")
        }
        try {
            sb.append("Datos del termo (${c.gateway}) → ").append(api.datosBrutos(c.gateway).toString(1)).append('\n')
        } catch (e: Exception) {
            sb.append("Datos del termo → no se pudieron leer (${e.message})\n")
        }
        sb.toString()
    }

    fun registro(): List<String> = Registro.leer(ctx)
    fun borrarRegistro() = Registro.borrar(ctx)
}
