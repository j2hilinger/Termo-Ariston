package es.j2hilinger.termo

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val HHMM = DateTimeFormatter.ofPattern("HH:mm")

private fun hora(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(HHMM)

private val GRIS_APAGADO = Color(0xFF8A9099)
private val VERDE_ENCENDIDO = Color(0xFF15803D)

fun colorObjetivo(o: Objetivo, tmin: Int, tmax: Int): Color = when {
    !o.encendido -> GRIS_APAGADO
    o.temp == null -> VERDE_ENCENDIDO
    else -> colorTemperatura(o.temp, tmin, tmax)
}

fun etiquetaTramo(o: Objetivo): String = when {
    !o.encendido -> "OFF"
    o.temp == null -> "ON"
    else -> "${o.temp}°"
}

fun colorEvento(e: Evento, tmin: Int, tmax: Int): Color = when (e.accion) {
    Accion.CONSIGNA -> colorTemperatura(e.temp, tmin, tmax)
    Accion.ENCENDER -> VERDE_ENCENDIDO
    Accion.APAGAR -> GRIS_APAGADO
}

fun colorTemperatura(t: Int, tmin: Int, tmax: Int): Color {
    val azul = Color(0xFF2563EB)
    val naranja = Color(0xFFEA8C0C)
    val rojo = Color(0xFFCD2323)
    val x = if (tmax <= tmin) 0.5f else ((t - tmin).toFloat() / (tmax - tmin)).coerceIn(0f, 1f)
    return if (x <= 0.5f) lerp(azul, naranja, x * 2) else lerp(naranja, rojo, (x - 0.5f) * 2)
}

// ============================================================================
//  Pantalla principal
// ============================================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantallaPrincipal(vm: TermoViewModel, irAjustes: () -> Unit, irRegistro: () -> Unit) {
    val cfg = vm.cfg
    val snack = remember { SnackbarHostState() }
    var ahora by remember { mutableStateOf(LocalDateTime.now()) }
    var editando by remember { mutableStateOf<Evento?>(null) }
    var creando by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            vm.recargar()
            ahora = LocalDateTime.now()
            delay(5_000)
        }
    }
    LaunchedEffect(vm.mensaje) {
        vm.mensaje?.let {
            snack.showSnackbar(it)
            vm.mensaje = null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Termo Ariston") },
                actions = {
                    IconButton(onClick = irRegistro) { Icon(Icons.AutoMirrored.Filled.List, "Registro") }
                    IconButton(onClick = irAjustes) { Icon(Icons.Filled.Settings, "Ajustes") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { creando = true },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("Añadir cambio") },
            )
        },
        snackbarHost = { SnackbarHost(snack) },
    ) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = pad.calculateTopPadding() + 4.dp,
                bottom = pad.calculateBottomPadding() + 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!cfg.cuentaCompleta) item { TarjetaPrimerPaso(irAjustes) }
            item { TarjetaTermo(vm) }
            item { TarjetaManual(vm) }
            item { TarjetaProgramacion(vm, ahora) }
            item {
                Text("Programa semanal", style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 4.dp))
            }
            if (cfg.eventos.isEmpty()) {
                item { Text("Sin cambios programados. Pulsa «Añadir cambio».") }
            }
            items(cfg.eventos, key = { it.id }) { e ->
                ItemEvento(
                    e, cfg,
                    onClick = { editando = e },
                    onActivo = { vm.alternarEvento(e)?.let { vm.mensaje = it } },
                )
            }
        }
    }

    if (creando || editando != null) {
        val inicial = editando
        DialogoEvento(
            inicial = inicial, cfg = cfg,
            onCerrar = { creando = false; editando = null },
            onGuardar = { vm.guardarEvento(it, editando = inicial != null) },
            onBorrar = { vm.borrarEvento(it) },
        )
    }

    vm.preguntaAplicar?.let { t ->
        AlertDialog(
            onDismissRequest = { vm.preguntaAplicar = null },
            title = { Text("Aplicar el programa") },
            text = { Text("Según el programa, ahora toca: $t. ¿Enviarlo ya al termo?") },
            confirmButton = {
                TextButton(onClick = { vm.preguntaAplicar = null; vm.aplicarPrograma() }) { Text("Enviar") }
            },
            dismissButton = { TextButton(onClick = { vm.preguntaAplicar = null }) { Text("Ahora no") } },
        )
    }
}

@Composable
private fun TarjetaPrimerPaso(irAjustes: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Primer paso", style = MaterialTheme.typography.titleMedium)
            Text("Entra en Ajustes, escribe el correo y la contraseña de la app Ariston NET y busca tu termo.")
            Button(onClick = irAjustes) { Text("Ir a Ajustes") }
        }
    }
}

@Composable
private fun Dato(titulo: String, valor: String) {
    Column {
        Text(titulo, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(valor, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun TarjetaTermo(vm: TermoViewModel) {
    val e = vm.estado
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dato("Agua", grados(e.agua))
                Spacer(Modifier.width(28.dp))
                Dato("Consigna", grados(e.consigna))
                Spacer(Modifier.weight(1f))
                if (vm.leyendo) {
                    CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                } else {
                    IconButton(onClick = { vm.actualizarEstado() }) { Icon(Icons.Filled.Refresh, "Actualizar") }
                }
            }
            val situacion = buildList {
                add("Modo: ${textoModo(e.modo)}")
                when {
                    e.encendido == false -> add("Apagado")
                    e.calentando == true -> add("Calentando")
                    e.calentando == false -> add("En reposo")
                }
                if (e.eco == true) add("ECO")
            }
            Text(situacion.joinToString("  ·  "))
            val nombre = vm.cfg.nombreTermo.ifBlank { "Termo" }
            Text(
                if (e.leido > 0) "$nombre · leído a las ${hora(e.leido)}" else "$nombre · sin leer todavía",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Paso(valor: Int, min: Int, max: Int, sufijo: String = " °C", paso: Int = 1, alCambiar: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(onClick = { alCambiar((valor - paso).coerceIn(min, max)) }, enabled = valor > min) {
            Text("−", fontSize = 18.sp)
        }
        Text("$valor$sufijo", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
            modifier = Modifier.width(84.dp))
        FilledTonalButton(onClick = { alCambiar((valor + paso).coerceIn(min, max)) }, enabled = valor < max) {
            Text("+", fontSize = 18.sp)
        }
    }
}

@Composable
private fun TarjetaManual(vm: TermoViewModel) {
    val cfg = vm.cfg
    var t by rememberSaveable { mutableIntStateOf(60) }
    val tt = t.coerceIn(cfg.tempMin, cfg.tempMax)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Cambio inmediato", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Paso(tt, cfg.tempMin, cfg.tempMax) { t = it }
                Spacer(Modifier.weight(1f))
                Button(onClick = { vm.enviar(tt) }) { Text("Enviar") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.encenderApagar(true) }) { Text("Encender") }
                OutlinedButton(onClick = { vm.encenderApagar(false) }) { Text("Apagar") }
            }
            TextButton(onClick = { vm.aplicarPrograma() }) { Text("Aplicar lo que toca según el programa") }
            Text("Se mantiene hasta el siguiente cambio programado.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TarjetaProgramacion(vm: TermoViewModel, ahora: LocalDateTime) {
    val cfg = vm.cfg
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Programación activa", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Switch(checked = cfg.programacionActiva, onCheckedChange = { vm.ponerProgramacion(it) })
            }
            val prox = Horario.proximo(cfg.eventos, ahora)
            Text(
                when {
                    !cfg.programacionActiva -> "En pausa: no se envían cambios automáticos."
                    prox == null -> "Sin cambios programados."
                    else -> "Próximo: ${Horario.describir(prox.first, prox.second)} → ${prox.second.descripcion} " +
                        "(${Horario.textoFalta(Duration.between(ahora, prox.first))})"
                }
            )
            vm.ultimoEnvio?.let { u ->
                Text(
                    "Último envío ${hora(u.hora)}: ${u.texto} " + if (u.ok) "✔" else "✖ ${u.detalle}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (u.ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                )
            }
            val vig = vm.ultimaVigilancia
            Text(
                when {
                    !cfg.vigilar -> "Vigilancia desactivada."
                    !cfg.programacionActiva -> "Vigilancia en pausa (programación desactivada)."
                    vig == null -> "Vigilancia cada ${cfg.intervaloVigilancia} min: aún sin comprobar."
                    else -> "Vigilancia cada ${cfg.intervaloVigilancia} min · ${hora(vig.hora)}: ${vig.texto}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (vig == null || vig.ok || !cfg.vigilar) MaterialTheme.colorScheme.onSurfaceVariant
                else Color(0xFFB45309),
            )
            GraficoSemana(cfg, ahora, Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
fun GraficoSemana(cfg: Config, ahora: LocalDateTime, modifier: Modifier = Modifier) {
    val medidor = rememberTextMeasurer()
    val segs = remember(cfg.eventos) { Horario.segmentos(cfg.eventos) }
    val colorTexto = MaterialTheme.colorScheme.onSurfaceVariant
    val colorLinea = MaterialTheme.colorScheme.outlineVariant
    val colorAhora = MaterialTheme.colorScheme.onSurface
    val estiloPeq = TextStyle(fontSize = 10.sp, color = colorTexto)
    val estiloTemp = TextStyle(fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold)
    val pausa = !cfg.programacionActiva
    Canvas(modifier.fillMaxWidth().height(190.dp)) {
        val x0 = 30.dp.toPx()
        val y0 = 16.dp.toPx()
        val x1 = size.width
        val fila = (size.height - y0) / 7f
        val px = (x1 - x0) / 1440f
        for (h in 0..24 step 6) {
            val x = x0 + h * 60 * px
            drawLine(colorLinea, Offset(x, y0 - 2.dp.toPx()), Offset(x, size.height), strokeWidth = 1f)
            val r = medidor.measure("%02d".format(h), estiloPeq)
            drawText(r, topLeft = Offset((x - r.size.width / 2f).coerceIn(x0 - 4f, x1 - r.size.width), 0f))
        }
        for (d in 0..6) {
            val r = medidor.measure(DIAS_LARGO[d].take(3).replaceFirstChar { it.uppercase() }, estiloPeq)
            drawText(r, topLeft = Offset(0f, y0 + d * fila + (fila - r.size.height) / 2f))
        }
        for ((inicio, finSeg, objetivo) in segs) {
            var a = inicio
            while (a < finSeg) {
                val dia = a / 1440
                val fin = minOf(finSeg, (dia + 1) * 1440)
                val xa = x0 + (a - dia * 1440) * px
                val xb = x0 + (fin - dia * 1440) * px
                val ya = y0 + dia * fila + 1.5.dp.toPx()
                val alto = fila - 3.dp.toPx()
                val color = colorObjetivo(objetivo, cfg.tempMin, cfg.tempMax)
                drawRect(if (pausa) color.copy(alpha = 0.35f) else color, Offset(xa, ya), Size(xb - xa - 1f, alto))
                val r = medidor.measure(etiquetaTramo(objetivo), estiloTemp)
                if (xb - xa > r.size.width + 6) {
                    drawText(r, topLeft = Offset((xa + xb - r.size.width) / 2f, ya + (alto - r.size.height) / 2f))
                }
                a = fin
            }
        }
        val d = ahora.dayOfWeek.value - 1
        val x = x0 + (ahora.hour * 60 + ahora.minute) * px
        drawLine(colorAhora, Offset(x, y0 + d * fila), Offset(x, y0 + (d + 1) * fila), strokeWidth = 2.dp.toPx())
    }
}

@Composable
private fun ItemEvento(e: Evento, cfg: Config, onClick: () -> Unit, onActivo: () -> Unit) {
    val atenuado = if (e.activo) 1f else 0.45f
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(e.horaTexto, style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = atenuado))
                    Spacer(Modifier.width(12.dp))
                    Box(
                        Modifier.clip(RoundedCornerShape(8.dp))
                            .background(colorEvento(e, cfg.tempMin, cfg.tempMax).copy(alpha = atenuado))
                            .padding(horizontal = 10.dp, vertical = 2.dp)
                    ) {
                        Text(if (e.accion == Accion.CONSIGNA) "${e.temp} °C" else e.accion.texto,
                            color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (d in 0..6) {
                        val sel = d in e.dias
                        Text(
                            DIAS_CORTO[d],
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                            color = if (sel) MaterialTheme.colorScheme.primary.copy(alpha = atenuado)
                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                        )
                    }
                }
                if (e.nota.isNotBlank()) {
                    Text(e.nota, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Switch(checked = e.activo, onCheckedChange = { onActivo() })
        }
    }
}

@Composable
private fun SelectorDias(dias: Set<Int>, alCambiar: (Set<Int>) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (d in 0..6) {
            val sel = d in dias
            Box(
                Modifier.size(34.dp).clip(CircleShape)
                    .background(if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { alCambiar(if (sel) dias - d else dias + d) },
                contentAlignment = Alignment.Center,
            ) {
                Text(DIAS_CORTO[d], color = if (sel) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DialogoEvento(
    inicial: Evento?,
    cfg: Config,
    onCerrar: () -> Unit,
    onGuardar: (Evento) -> Unit,
    onBorrar: (Evento) -> Unit,
) {
    val base = remember(inicial) {
        inicial ?: Evento(12, 0, 60.coerceIn(cfg.tempMin, cfg.tempMax), (0..6).toSet())
    }
    val reloj = rememberTimePickerState(initialHour = base.hora, initialMinute = base.minuto, is24Hour = true)
    var temp by remember { mutableIntStateOf(base.temp.coerceIn(cfg.tempMin, cfg.tempMax)) }
    var accion by remember { mutableStateOf(base.accion) }
    var dias by remember { mutableStateOf(base.dias) }
    var nota by remember { mutableStateOf(base.nota) }
    var activo by remember { mutableStateOf(base.activo) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text(if (inicial == null) "Nuevo cambio" else "Editar cambio") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TimeInput(state = reloj)
                Text("Qué hacer", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (a in Accion.entries) {
                        FilterChip(selected = accion == a, onClick = { accion = a }, label = { Text(a.texto) })
                    }
                }
                when (accion) {
                    Accion.CONSIGNA -> {
                        Text("Consigna (si está apagado, lo enciende)", style = MaterialTheme.typography.labelLarge)
                        Paso(temp, cfg.tempMin, cfg.tempMax) { temp = it }
                        Slider(
                            value = temp.toFloat(),
                            onValueChange = { temp = it.roundToInt() },
                            valueRange = cfg.tempMin.toFloat()..cfg.tempMax.toFloat(),
                        )
                    }
                    Accion.ENCENDER -> Text("Enciende el termo con la última consigna que tuviera.",
                        style = MaterialTheme.typography.bodySmall)
                    Accion.APAGAR -> Text("Apaga el termo hasta el siguiente cambio que lo encienda.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Text("Días", style = MaterialTheme.typography.labelLarge)
                SelectorDias(dias) { dias = it }
                Row {
                    TextButton(onClick = { dias = (0..6).toSet() }) { Text("Todos") }
                    TextButton(onClick = { dias = (0..4).toSet() }) { Text("L–V") }
                    TextButton(onClick = { dias = setOf(5, 6) }) { Text("S–D") }
                }
                OutlinedTextField(nota, { nota = it }, label = { Text("Nota") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = activo, onCheckedChange = { activo = it })
                    Text("Activo")
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val e = Evento(reloj.hour, reloj.minute, temp, dias, activo, nota.trim(), base.id, accion)
                val problema = if (dias.isEmpty()) "Marca al menos un día." else Horario.conflicto(cfg.eventos, e, inicial?.id)
                if (problema != null) {
                    error = problema
                } else {
                    onGuardar(e)
                    onCerrar()
                }
            }) { Text("Guardar") }
        },
        dismissButton = {
            Row {
                if (inicial != null) {
                    TextButton(onClick = { onBorrar(inicial); onCerrar() }) {
                        Text("Eliminar", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onCerrar) { Text("Cancelar") }
            }
        },
    )
}

// ============================================================================
//  Ajustes
// ============================================================================
@Composable
private fun FilaInterruptor(texto: String, valor: Boolean, alCambiar: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { alCambiar(!valor) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(texto, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Switch(checked = valor, onCheckedChange = alCambiar)
    }
}

@Composable
private fun FilaPermiso(texto: String, concedido: Boolean, boton: String, accion: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text((if (concedido) "✔ " else "✖ ") + texto, modifier = Modifier.weight(1f),
            color = if (concedido) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
        if (!concedido) OutlinedButton(onClick = accion) { Text(boton) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantallaAjustes(vm: TermoViewModel, volver: () -> Unit) {
    val ctx = LocalContext.current
    val cfg = vm.cfg
    val alcance = rememberCoroutineScope()
    val portapapeles = LocalClipboardManager.current
    var usuario by rememberSaveable { mutableStateOf(cfg.usuario) }
    var clave by rememberSaveable { mutableStateOf("") }
    var gw by rememberSaveable { mutableStateOf(cfg.gateway) }
    var nombre by rememberSaveable { mutableStateOf(cfg.nombreTermo) }
    var termos by remember { mutableStateOf<List<Dispositivo>>(emptyList()) }
    var buscando by remember { mutableStateOf(false) }
    var resultadoBusqueda by remember { mutableStateOf("") }
    var forzarManual by rememberSaveable { mutableStateOf(cfg.forzarManual) }
    var verificar by rememberSaveable { mutableStateOf(cfg.verificar) }
    var alEncender by rememberSaveable { mutableStateOf(cfg.aplicarAlEncender) }
    var exitos by rememberSaveable { mutableStateOf(cfg.notificarExitos) }
    var tMin by rememberSaveable { mutableIntStateOf(cfg.tempMin) }
    var tMax by rememberSaveable { mutableIntStateOf(cfg.tempMax) }
    var vigilar by rememberSaveable { mutableStateOf(cfg.vigilar) }
    var intervalo by rememberSaveable { mutableIntStateOf(cfg.intervaloVigilancia) }
    var diagnostico by remember { mutableStateOf<String?>(null) }
    var refresco by remember { mutableIntStateOf(0) }
    val pedirNotificaciones = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresco++ }

    LaunchedEffect(Unit) {          // al volver de los ajustes del sistema se ve el permiso actualizado
        while (true) {
            delay(1_500)
            refresco++
        }
    }

    fun guardar() {
        vm.guardarAjustes(
            cfg.copy(
                usuario = usuario.trim(), gateway = gw.trim(), nombreTermo = nombre.trim(),
                forzarManual = forzarManual, verificar = verificar, aplicarAlEncender = alEncender,
                notificarExitos = exitos, tempMin = tMin, tempMax = tMax,
                vigilar = vigilar, intervaloVigilancia = intervalo,
            ),
            clave,
        )
        volver()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ajustes") },
                navigationIcon = { IconButton(onClick = volver) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") } },
                actions = { TextButton(onClick = { guardar() }) { Text("Guardar") } },
            )
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Cuenta de Ariston NET", style = MaterialTheme.typography.titleMedium)
            Text("La misma que usas en la app Ariston NET.", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(usuario, { usuario = it }, label = { Text("Correo") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                clave, { clave = it }, label = { Text("Contraseña") }, singleLine = true,
                placeholder = { if (cfg.clave.isNotEmpty()) Text("(guardada)") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            if (cfg.clave.isNotEmpty()) {
                Text("Déjala vacía para conservar la guardada.", style = MaterialTheme.typography.bodySmall)
            }
            Button(
                enabled = !buscando && usuario.isNotBlank(),
                onClick = {
                    alcance.launch {
                        buscando = true
                        resultadoBusqueda = "Conectando con Ariston NET…"
                        try {
                            termos = vm.buscarTermos(usuario.trim(), clave.ifEmpty { vm.claveGuardada() })
                            resultadoBusqueda = if (termos.isEmpty()) "No aparece ningún termo en la cuenta."
                            else "${termos.size} termo(s) en la cuenta. Elige uno y pulsa Guardar."
                            if (termos.size == 1 || gw.isBlank()) termos.firstOrNull()?.let { gw = it.gw; nombre = it.nombre }
                        } catch (e: Exception) {
                            resultadoBusqueda = "✖ ${e.message}"
                        } finally {
                            buscando = false
                        }
                    }
                },
            ) { Text("Buscar mis termos") }
            if (resultadoBusqueda.isNotEmpty()) Text(resultadoBusqueda)
            termos.forEach { d ->
                Row(Modifier.fillMaxWidth().clickable { gw = d.gw; nombre = d.nombre },
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = gw == d.gw, onClick = { gw = d.gw; nombre = d.nombre })
                    Column {
                        Text(d.nombre)
                        Text("${d.gw} · tipo ${d.wheType ?: "?"}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            OutlinedTextField(gw, { gw = it.trim() }, label = { Text("Termo (identificador)") }, singleLine = true,
                modifier = Modifier.fillMaxWidth())

            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            Text("Opciones", style = MaterialTheme.typography.titleMedium)
            FilaInterruptor("Pasar el termo a Manual antes de cambiar la consigna (recomendado)", forzarManual) { forzarManual = it }
            FilaInterruptor("Comprobar que el termo acepta cada consigna", verificar) { verificar = it }
            FilaInterruptor("Al encender el móvil, aplicar la consigna que toca", alEncender) { alEncender = it }
            FilaInterruptor("Avisar también cuando el envío sale bien", exitos) { exitos = it }
            FilaInterruptor("Vigilar la consigna: si alguien la cambia, volver a poner la programada y avisar",
                vigilar) { vigilar = it }
            if (vigilar) {
                Text("Comprobar cada")
                Paso(intervalo, 15, 120, sufijo = " min", paso = 15) { intervalo = it }
            }
            Text("Consigna mínima")
            Paso(tMin, 20, tMax - 1) { tMin = it }
            Text("Consigna máxima")
            Paso(tMax, tMin + 1, 90) { tMax = it }

            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            Text("Para que los cambios salten a su hora", style = MaterialTheme.typography.titleMedium)
            @Suppress("UNUSED_VARIABLE") val leer = refresco
            FilaPermiso("Alarmas exactas", Alarmas.puedeExactas(ctx), "Permitir") {
                if (Build.VERSION.SDK_INT >= 31) {
                    ctx.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:${ctx.packageName}")))
                }
            }
            val energia = ctx.getSystemService(PowerManager::class.java)
            FilaPermiso("Sin restricciones de batería", energia.isIgnoringBatteryOptimizations(ctx.packageName),
                "Quitar") {
                ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:${ctx.packageName}")))
            }
            if (Build.VERSION.SDK_INT >= 33) {
                val notif = ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                FilaPermiso("Notificaciones (avisos si un envío falla)", notif, "Permitir") {
                    pedirNotificaciones.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            Text("En algunos móviles (Xiaomi, Huawei, Samsung…) revisa además en los ajustes de la app que " +
                "pueda iniciarse sola y que no se «optimice» la batería.", style = MaterialTheme.typography.bodySmall)

            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            OutlinedButton(
                enabled = cfg.cuentaCompleta,
                onClick = {
                    alcance.launch {
                        diagnostico = try { vm.diagnostico() } catch (e: Exception) { "Error: ${e.message}" }
                    }
                },
            ) { Text("Diagnóstico del termo") }
            val version = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName } catch (_: Exception) { "?" }
            Text("Versión $version · J2HILINGER", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))
        }
    }

    diagnostico?.let { texto ->
        AlertDialog(
            onDismissRequest = { diagnostico = null },
            title = { Text("Diagnóstico") },
            text = {
                SelectionContainer {
                    Text(texto, fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                        modifier = Modifier.verticalScroll(rememberScrollState()))
                }
            },
            confirmButton = {
                TextButton(onClick = { portapapeles.setText(AnnotatedString(texto)) }) { Text("Copiar") }
            },
            dismissButton = { TextButton(onClick = { diagnostico = null }) { Text("Cerrar") } },
        )
    }
}

// ============================================================================
//  Registro
// ============================================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantallaRegistro(vm: TermoViewModel, volver: () -> Unit) {
    var lineas by remember { mutableStateOf(vm.registro().asReversed()) }
    LaunchedEffect(Unit) {
        while (true) {
            lineas = vm.registro().asReversed()
            delay(3_000)
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Registro") },
                navigationIcon = { IconButton(onClick = volver) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") } },
                actions = {
                    IconButton(onClick = { vm.borrarRegistro(); lineas = emptyList() }) {
                        Icon(Icons.Filled.Delete, "Borrar registro")
                    }
                },
            )
        },
    ) { pad ->
        if (lineas.isEmpty()) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { Text("Registro vacío") }
        } else {
            LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(12.dp)) {
                items(lineas) { l ->
                    Text(
                        l, fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                        color = when {
                            "ERROR" in l -> MaterialTheme.colorScheme.error
                            "AVISO" in l -> Color(0xFFB45309)
                            "✔" in l -> Color(0xFF15803D)
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
            }
        }
    }
}
