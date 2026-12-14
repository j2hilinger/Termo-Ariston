package es.j2hilinger.termo

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Configuración, programa y último estado, guardados en el móvil. */
class Almacen(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("termo", Context.MODE_PRIVATE)

    fun config(): Config {
        if (!p.contains("eventos")) return Config(eventos = EVENTOS_EJEMPLO)
        return Config(
            usuario = p.getString("usuario", "") ?: "",
            clave = p.getString("clave", "") ?: "",
            gateway = p.getString("gateway", "") ?: "",
            nombreTermo = p.getString("nombre_termo", "") ?: "",
            programacionActiva = p.getBoolean("programacion_activa", true),
            forzarManual = p.getBoolean("forzar_manual", true),
            verificar = p.getBoolean("verificar", true),
            aplicarAlEncender = p.getBoolean("aplicar_al_encender", true),
            notificarExitos = p.getBoolean("notificar_exitos", false),
            tempMin = p.getInt("temp_min", 40),
            tempMax = p.getInt("temp_max", 80),
            vigilar = p.getBoolean("vigilar", true),
            intervaloVigilancia = p.getInt("intervalo_vigilancia", 30),
            eventos = eventosDesdeJson(p.getString("eventos", "[]") ?: "[]"),
        )
    }

    fun guardar(c: Config) {
        p.edit()
            .putString("usuario", c.usuario)
            .putString("clave", c.clave)
            .putString("gateway", c.gateway)
            .putString("nombre_termo", c.nombreTermo)
            .putBoolean("programacion_activa", c.programacionActiva)
            .putBoolean("forzar_manual", c.forzarManual)
            .putBoolean("verificar", c.verificar)
            .putBoolean("aplicar_al_encender", c.aplicarAlEncender)
            .putBoolean("notificar_exitos", c.notificarExitos)
            .putInt("temp_min", c.tempMin)
            .putInt("temp_max", c.tempMax)
            .putBoolean("vigilar", c.vigilar)
            .putInt("intervalo_vigilancia", c.intervaloVigilancia)
            .putString("eventos", eventosAJson(Horario.ordenar(c.eventos)))
            .commit()
    }

    fun estado(): EstadoTermo {
        val o = JSONObject(p.getString("estado", "{}") ?: "{}")
        return EstadoTermo(
            agua = o.doble("agua"), consigna = o.doble("consigna"),
            modo = if (o.has("modo")) o.getInt("modo") else null,
            encendido = o.booleano("encendido"), eco = o.booleano("eco"),
            calentando = o.booleano("calentando"), leido = o.optLong("leido", 0L),
        )
    }

    fun guardarEstado(e: EstadoTermo) {
        val o = JSONObject()
        e.agua?.let { o.put("agua", it) }
        e.consigna?.let { o.put("consigna", it) }
        e.modo?.let { o.put("modo", it) }
        e.encendido?.let { o.put("encendido", it) }
        e.eco?.let { o.put("eco", it) }
        e.calentando?.let { o.put("calentando", it) }
        o.put("leido", e.leido)
        p.edit().putString("estado", o.toString()).commit()
    }

    fun ultimoEnvio(): UltimoEnvio? {
        val s = p.getString("ultimo_envio", null) ?: return null
        val o = JSONObject(s)
        // Las versiones anteriores guardaban solo la temperatura.
        val texto = o.optString("texto").ifEmpty { if (o.has("temp")) "${o.getInt("temp")} °C" else "—" }
        return UltimoEnvio(o.getLong("hora"), texto, o.optString("motivo"), o.getBoolean("ok"), o.optString("detalle"))
    }

    fun guardarUltimoEnvio(u: UltimoEnvio) {
        val o = JSONObject().put("hora", u.hora).put("texto", u.texto).put("motivo", u.motivo)
            .put("ok", u.ok).put("detalle", u.detalle)
        p.edit().putString("ultimo_envio", o.toString()).commit()
    }

    fun esperada(): Esperada? {
        val s = p.getString("esperada", null) ?: return null
        val o = JSONObject(s)
        val temp = if (o.has("temp") && !o.isNull("temp")) o.getInt("temp") else null
        return Esperada(Objetivo(o.optBoolean("encendido", true), temp), o.getLong("hora"), o.optString("motivo"))
    }

    fun guardarEsperada(e: Esperada) {
        val o = JSONObject().put("encendido", e.objetivo.encendido).put("hora", e.hora).put("motivo", e.motivo)
        e.objetivo.temp?.let { o.put("temp", it) }
        p.edit().putString("esperada", o.toString()).commit()
    }

    fun ultimaVigilancia(): ResultadoVigilancia? {
        val s = p.getString("vigilancia", null) ?: return null
        val o = JSONObject(s)
        return ResultadoVigilancia(o.getLong("hora"), o.optString("texto"), o.optBoolean("ok"))
    }

    fun guardarVigilancia(r: ResultadoVigilancia) {
        p.edit().putString("vigilancia", JSONObject().put("hora", r.hora).put("texto", r.texto)
            .put("ok", r.ok).toString()).commit()
    }

    var proximaAlarma: Long
        get() = p.getLong("proxima_alarma", 0L)
        set(v) {
            p.edit().putLong("proxima_alarma", v).commit()
        }

    companion object {
        fun eventosAJson(eventos: List<Evento>): String {
            val a = JSONArray()
            for (e in eventos) {
                a.put(JSONObject().put("hora", e.horaTexto).put("temp", e.temp)
                    .put("dias", JSONArray(e.dias.sorted())).put("activo", e.activo)
                    .put("nota", e.nota).put("id", e.id).put("accion", e.accion.clave))
            }
            return a.toString()
        }

        fun eventosDesdeJson(s: String): List<Evento> {
            val res = mutableListOf<Evento>()
            val a = try { JSONArray(s) } catch (e: Exception) { JSONArray() }
            for (i in 0 until a.length()) {
                try {
                    val o = a.getJSONObject(i)
                    val (h, m) = o.getString("hora").split(":").map { it.trim().toInt() }
                    val dj = o.getJSONArray("dias")
                    val dias = (0 until dj.length()).map { dj.getInt(it) }.filter { it in 0..6 }.toSet()
                    if (h !in 0..23 || m !in 0..59 || dias.isEmpty()) continue
                    res += Evento(h, m, o.getInt("temp"), dias, o.optBoolean("activo", true),
                        o.optString("nota", ""), o.optLong("id", Evento.nuevoId()),
                        Accion.de(o.optString("accion", "consigna")))
                } catch (_: Exception) {
                }
            }
            return Horario.ordenar(res)
        }

        private fun JSONObject.doble(k: String): Double? = if (has(k) && !isNull(k)) optDouble(k).takeIf { !it.isNaN() } else null
        private fun JSONObject.booleano(k: String): Boolean? = if (has(k) && !isNull(k)) optBoolean(k) else null
    }
}

/** La contraseña se cifra con una clave del almacén de claves de Android (no sale del móvil). */
object Cifrado {
    private const val ALIAS = "termo_clave"

    private fun clave(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return gen.generateKey()
    }

    fun cifrar(texto: String): String {
        if (texto.isEmpty()) return ""
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, clave())
        return Base64.encodeToString(c.iv + c.doFinal(texto.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    fun descifrar(guardada: String): String {
        if (guardada.isEmpty()) return ""
        return try {
            val b = Base64.decode(guardada, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, clave(), GCMParameterSpec(128, b, 0, 12))
            String(c.doFinal(b, 12, b.size - 12), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }
}

/** Registro de lo que hace la app (se ve en la pantalla «Registro»). */
object Registro {
    private val formato = DateTimeFormatter.ofPattern("dd/MM HH:mm:ss")

    private fun archivo(ctx: Context) = File(ctx.applicationContext.filesDir, "registro.txt")

    @Synchronized
    fun anotar(ctx: Context, texto: String, nivel: String = "INFO") {
        try {
            val f = archivo(ctx)
            f.appendText("${LocalDateTime.now().format(formato)}  ${nivel.padEnd(5)}  $texto\n")
            if (f.length() > 150_000) f.writeText(f.readLines().takeLast(600).joinToString("\n", postfix = "\n"))
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun leer(ctx: Context): List<String> = try {
        archivo(ctx).takeIf { it.exists() }?.readLines() ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    @Synchronized
    fun borrar(ctx: Context) {
        archivo(ctx).delete()
    }
}
