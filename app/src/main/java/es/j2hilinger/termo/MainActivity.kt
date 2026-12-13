package es.j2hilinger.termo

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Notificaciones.crearCanales(this)
        Alarmas.reprogramar(this)          // por si el sistema borró la alarma (app forzada a detenerse…)
        Vigilancia.programar(this)
        setContent { TemaTermo { App() } }
    }
}

@Composable
fun TemaTermo(contenido: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val oscuro = isSystemInDarkTheme()
    val esquema = when {
        Build.VERSION.SDK_INT >= 31 && oscuro -> dynamicDarkColorScheme(ctx)
        Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(ctx)
        oscuro -> darkColorScheme(primary = Color(0xFF9EC2FF), secondary = Color(0xFFFFB68A))
        else -> lightColorScheme(primary = Color(0xFF1F4E8C), secondary = Color(0xFFE8590C))
    }
    MaterialTheme(colorScheme = esquema, content = contenido)
}

enum class Pantalla { PRINCIPAL, AJUSTES, REGISTRO }

@Composable
fun App(vm: TermoViewModel = viewModel()) {
    var pantalla by rememberSaveable { mutableStateOf(Pantalla.PRINCIPAL) }
    BackHandler(enabled = pantalla != Pantalla.PRINCIPAL) { pantalla = Pantalla.PRINCIPAL }
    when (pantalla) {
        Pantalla.PRINCIPAL -> PantallaPrincipal(
            vm,
            irAjustes = { pantalla = Pantalla.AJUSTES },
            irRegistro = { pantalla = Pantalla.REGISTRO },
        )
        Pantalla.AJUSTES -> PantallaAjustes(vm, volver = { pantalla = Pantalla.PRINCIPAL })
        Pantalla.REGISTRO -> PantallaRegistro(vm, volver = { pantalla = Pantalla.PRINCIPAL })
    }
}
