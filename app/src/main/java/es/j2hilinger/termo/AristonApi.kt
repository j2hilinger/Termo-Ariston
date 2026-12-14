package es.j2hilinger.termo

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Error que tiene sentido reintentar (red, servidor ocupado…). */
open class ErrorTermo(mensaje: String) : Exception(mensaje)

/** Error que no se arregla reintentando (contraseña, modelo no compatible…). */
class ErrorPermanente(mensaje: String) : ErrorTermo(mensaje)

/**
 * Cliente de la API en la nube de Ariston NET (la misma que usa la app oficial y la
 * integración de Home Assistant). No es una API pública documentada.
 */
class AristonApi(private val usuario: String, private val clave: String) {

    companion object {
        const val BASE = "https://www.ariston-net.remotethermo.com/api/v2/"
        const val AGENTE = "RestSharp/106.11.7.0"
        private const val DATOS_VELIS = "velis/medPlantData"
    }

    private var token: String? = null

    private fun peticion(metodo: String, ruta: String, cuerpo: String? = null, puedeReintentar: Boolean = true): String {
        val esLogin = ruta == "accounts/login"
        if (token == null && !esLogin) iniciarSesion()
        val con = URL(BASE + ruta).openConnection() as HttpURLConnection
        try {
            con.requestMethod = metodo
            con.connectTimeout = 20_000
            con.readTimeout = 30_000
            con.setRequestProperty("User-Agent", AGENTE)
            con.setRequestProperty("Accept", "application/json")
            token?.let { if (!esLogin) con.setRequestProperty("ar.authToken", it) }
            if (cuerpo != null) {
                con.doOutput = true
                con.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                con.outputStream.use { it.write(cuerpo.toByteArray(Charsets.UTF_8)) }
            }
            val codigo = con.responseCode
            val texto = (if (codigo in 200..299) con.inputStream else con.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            return when {
                codigo in 200..299 -> texto
                esLogin && codigo in 400..499 && codigo != 429 ->
                    throw ErrorPermanente("Ariston NET no acepta el correo o la contraseña.")
                codigo == 405 && puedeReintentar -> {   // sesión caducada: se vuelve a entrar
                    token = null
                    iniciarSesion()
                    peticion(metodo, ruta, cuerpo, false)
                }
                codigo == 404 -> throw ErrorPermanente("Ariston NET no reconoce esta orden para tu termo (404 en $ruta).")
                codigo == 429 -> throw ErrorTermo("Ariston NET pide esperar: demasiadas peticiones seguidas.")
                else -> throw ErrorTermo("Ariston NET respondió con el código $codigo.")
            }
        } catch (e: ErrorTermo) {
            throw e
        } catch (e: java.io.IOException) {
            throw ErrorTermo("Sin conexión con Ariston NET (${e.javaClass.simpleName}: ${e.message ?: ""}).")
        } finally {
            con.disconnect()
        }
    }

    fun iniciarSesion() {
        val cuerpo = JSONObject().put("usr", usuario).put("pwd", clave).toString()
        val respuesta = JSONObject(peticion("POST", "accounts/login", cuerpo))
        token = respuesta.optString("token").takeIf { it.isNotEmpty() }
            ?: throw ErrorPermanente("Ariston NET no ha devuelto la sesión. Revisa el correo y la contraseña.")
    }

    /** Termos (gama Velis) de la cuenta. */
    fun termos(): List<Dispositivo> {
        val a = JSONArray(peticion("GET", "velis/plants"))
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Dispositivo(o.optString("gw"), o.optString("name").ifBlank { "Termo" },
                if (o.has("wheType") && !o.isNull("wheType")) o.optInt("wheType") else null)
        }
    }

    fun datosBrutos(gw: String): JSONObject = JSONObject(peticion("GET", "$DATOS_VELIS/$gw"))

    fun listaBruta(): String = peticion("GET", "velis/plants")

    fun leerEstado(gw: String): EstadoTermo {
        val o = datosBrutos(gw)
        fun doble(k: String) = if (o.has(k) && !o.isNull(k)) o.optDouble(k).takeIf { !it.isNaN() } else null
        fun booleano(k: String) = if (o.has(k) && !o.isNull(k)) o.optBoolean(k) else null
        return EstadoTermo(
            agua = doble("temp"),
            consigna = doble("reqTemp") ?: doble("procReqTemp"),
            modo = if (o.has("mode") && !o.isNull("mode")) o.optInt("mode") else null,
            encendido = booleano("on"),
            eco = booleano("eco"),
            calentando = booleano("heatReq"),
            leido = System.currentTimeMillis(),
        )
    }

    fun ponerTemperatura(gw: String, temp: Int) {
        peticion("POST", "$DATOS_VELIS/$gw/temperature", JSONObject().put("new", temp.toDouble()).toString())
    }

    /** Enciende o apaga el termo (el cuerpo es un booleano JSON sin más). */
    fun ponerEncendido(gw: String, encendido: Boolean) {
        peticion("POST", "$DATOS_VELIS/$gw/switch", if (encendido) "true" else "false")
    }

    fun ponerModo(gw: String, modo: Int) {
        peticion("POST", "$DATOS_VELIS/$gw/mode", JSONObject().put("new", modo).toString())
    }
}
