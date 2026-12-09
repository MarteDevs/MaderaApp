package com.mars.madereraapp.ui.requerimientos

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.mars.madereraapp.data.local.entities.ArticuloEntity
import com.mars.madereraapp.ui.components.EmptyStateBox
import com.mars.madereraapp.ui.components.GlassDropdown
import com.mars.madereraapp.ui.components.GlassTextField
import com.mars.madereraapp.ui.components.IndustrialButton
import com.mars.madereraapp.ui.components.SectionHeader
import com.mars.madereraapp.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NuevoRequerimientoIAScreen(
    onNavigateBack: () -> Unit,
    viewModel: NuevoRequerimientoIAViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val articulos by viewModel.articulos.collectAsState()
    val minas by viewModel.minas.collectAsState()
    val supervisores by viewModel.supervisores.collectAsState()
    val proveedores by viewModel.proveedores.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(uiState.guardadoExitoso) {
        if (uiState.guardadoExitoso) {
            android.widget.Toast.makeText(
                context,
                "Requerimiento guardado. Sincronizando...",
                android.widget.Toast.LENGTH_SHORT
            ).show()
            onNavigateBack()
        }
    }

    var minaExpanded by remember { mutableStateOf(false) }
    var supervisorExpanded by remember { mutableStateOf(false) }
    var proveedorExpanded by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = BackgroundLight,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Nuevo Requerimiento (WhatsApp)",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver", tint = TextPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BackgroundLight)
            )
        }
    ) { padding ->
        when {
            uiState.cargando -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .background(BackgroundLight),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = PrimaryWood)
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("Procesando mensaje...", color = TextSecondary)
                    }
                }
            }
            uiState.error != null -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .background(BackgroundLight)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    EmptyStateBox(
                        icon = Icons.Default.Warning,
                        title = "No se pudo procesar",
                        subtitle = uiState.error ?: "",
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (uiState.puedeReintentar) {
                        Spacer(modifier = Modifier.height(16.dp))
                        IndustrialButton(onClick = viewModel::reintentar) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Reintentar", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .background(BackgroundLight)
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(top = 10.dp, bottom = 16.dp)
                    ) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                SectionHeader(title = "Datos del pedido")

                                if (uiState.destinatarioSinIdentificar != null) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = ColorPending.copy(alpha = 0.15f)
                                    ) {
                                        Text(
                                            "No se identificó automáticamente a \"${uiState.destinatarioSinIdentificar}\". Elegí la mina o el supervisor correspondiente.",
                                            modifier = Modifier.padding(12.dp),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextPrimary
                                        )
                                    }
                                }

                                GlassTextField(
                                    value = uiState.fecha,
                                    onValueChange = viewModel::actualizarFecha,
                                    label = "Fecha (YYYY-MM-DD)"
                                )

                                GlassDropdown(
                                    label = "Mina",
                                    options = minas,
                                    selectedOption = uiState.mina,
                                    onOptionSelected = viewModel::seleccionarMina,
                                    optionLabel = { it.nombre },
                                    expanded = minaExpanded,
                                    onExpandedChange = { minaExpanded = it }
                                )

                                GlassDropdown(
                                    label = "Supervisor (opcional)",
                                    options = supervisores,
                                    selectedOption = uiState.supervisor,
                                    onOptionSelected = viewModel::seleccionarSupervisor,
                                    optionLabel = { it.nombre },
                                    expanded = supervisorExpanded,
                                    onExpandedChange = { supervisorExpanded = it }
                                )

                                GlassDropdown(
                                    label = "Proveedor",
                                    options = proveedores,
                                    selectedOption = uiState.proveedor,
                                    onOptionSelected = viewModel::seleccionarProveedor,
                                    optionLabel = { it.nombre },
                                    expanded = proveedorExpanded,
                                    onExpandedChange = { proveedorExpanded = it }
                                )

                                // Condición especial de pago (Normal por defecto, DIRECTO para Alfredo / Fabiana)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "Condición de Pago",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = TextPrimary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            if (uiState.tipoPago == "DIRECTO")
                                                "DIRECTO (Alfredo / Fabiana: no pagan Poltand)"
                                            else
                                                "Pago Normal (Proveedor)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary
                                        )
                                    }
                                    FilterChip(
                                        selected = uiState.tipoPago == "DIRECTO",
                                        onClick = viewModel::toggleTipoPago,
                                        label = { Text("DIRECTO") },
                                        leadingIcon = if (uiState.tipoPago == "DIRECTO") {
                                            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                        } else null
                                    )
                                }

                                HorizontalDivider(color = DividerColor, modifier = Modifier.padding(top = 4.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    SectionHeader(
                                        title = "Artículos",
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = viewModel::agregarLinea) {
                                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Agregar línea")
                                    }
                                }
                            }
                        }

                        itemsIndexed(uiState.detalles) { index, linea ->
                            LineaRequerimientoCard(
                                linea = linea,
                                articulos = articulos,
                                onArticuloSeleccionado = { viewModel.seleccionarArticuloLinea(index, it) },
                                onCantidadChange = { viewModel.actualizarCantidadLinea(index, it) },
                                onPrecioProveedorChange = { viewModel.actualizarPrecioProveedorLinea(index, it) },
                                onPrecioMinaChange = { viewModel.actualizarPrecioMinaLinea(index, it) },
                                onQuitar = { viewModel.quitarLinea(index) }
                            )
                        }
                    }

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = SurfaceLight,
                        shadowElevation = 8.dp
                    ) {
                        Box(modifier = Modifier.padding(16.dp)) {
                            IndustrialButton(
                                onClick = viewModel::guardar,
                                enabled = uiState.puedeGuardar,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    if (uiState.guardando) "Guardando..." else "Guardar requerimiento",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun ArticuloEntity?.label(sinIdentificar: String?): String =
    this?.nombre ?: sinIdentificar?.let { "Sin identificar: $it" } ?: "Seleccionar artículo"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LineaRequerimientoCard(
    linea: LineaForm,
    articulos: List<ArticuloEntity>,
    onArticuloSeleccionado: (ArticuloEntity) -> Unit,
    onCantidadChange: (String) -> Unit,
    onPrecioProveedorChange: (String) -> Unit,
    onPrecioMinaChange: (String) -> Unit,
    onQuitar: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = SurfaceLight,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (linea.articulo == null) ColorRejected.copy(alpha = 0.5f) else DividerColor
        )
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    ExposedDropdownMenuBox(
                        expanded = expanded,
                        onExpandedChange = { expanded = it }
                    ) {
                        OutlinedTextField(
                            value = linea.articulo.label(linea.articuloSinIdentificar),
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Artículo", style = MaterialTheme.typography.labelSmall) },
                            isError = linea.articulo == null,
                            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        )
                        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            articulos.forEach { articulo ->
                                DropdownMenuItem(
                                    text = { Text(articulo.nombre) },
                                    onClick = {
                                        onArticuloSeleccionado(articulo)
                                        expanded = false
                                    }
                                )
                            }
                        }
                    }
                }
                IconButton(onClick = onQuitar) {
                    Icon(Icons.Default.Delete, contentDescription = "Quitar", tint = ColorRejected)
                }
            }

            GlassTextField(
                value = linea.cantidad,
                onValueChange = onCantidadChange,
                label = "Cantidad",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassTextField(
                    value = linea.precioProveedor,
                    onValueChange = onPrecioProveedorChange,
                    label = "Precio proveedor",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                GlassTextField(
                    value = linea.precioMina,
                    onValueChange = onPrecioMinaChange,
                    label = "Precio mina",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
