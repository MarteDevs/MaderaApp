package com.mars.madereraapp

import com.mars.madereraapp.data.local.entities.ArticuloEntity
import com.mars.madereraapp.data.local.entities.MinaEntity
import com.mars.madereraapp.data.local.entities.ProveedorEntity
import com.mars.madereraapp.di.PendingShare
import com.mars.madereraapp.di.PendingShareHolder
import com.mars.madereraapp.ui.requerimientos.LineaForm
import com.mars.madereraapp.ui.requerimientos.NuevoRequerimientoIAUiState
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class NuevoRequerimientoIATest {

    @Before
    fun limpiarHolder() {
        PendingShareHolder.consume()
    }

    @Test
    fun pendingShareHolder_entregaYConsumeUnaVez() {
        val share = PendingShare.Texto("10 puntales para Soledad")
        PendingShareHolder.set(share)

        assertEquals(share, PendingShareHolder.pending.value)
        assertEquals(share, PendingShareHolder.consume())
        assertNull(PendingShareHolder.pending.value)
        assertNull(PendingShareHolder.consume())
    }

    @Test
    fun pendingShareHolder_segundoShareReemplazaAlAnterior() {
        PendingShareHolder.set(PendingShare.Texto("primer pedido"))
        val segundo = PendingShare.Texto("segundo pedido")
        PendingShareHolder.set(segundo)

        assertEquals(segundo, PendingShareHolder.consume())
    }

    @Test
    fun uiState_puedeGuardarRequiereCamposValidos() {
        val mina = MinaEntity(1, "SOLEDAD", null, null, 1)
        val proveedor = ProveedorEntity(2, "CARBAJAL", 1)
        val articulo = ArticuloEntity(3, "P-01", "PUNTAL 3M", 15.0, 18.0)

        val baseValida = NuevoRequerimientoIAUiState(
            cargando = false,
            fecha = "2026-12-07",
            mina = mina,
            proveedor = proveedor,
            tipoPago = "DIRECTO",
            detalles = listOf(
                LineaForm(
                    articulo = articulo,
                    cantidad = "10",
                    precioProveedor = "15",
                    precioMina = "18"
                )
            )
        )
        assertTrue(baseValida.puedeGuardar)

        // Fecha vacía bloquea el guardado
        assertFalse(baseValida.copy(fecha = "  ").puedeGuardar)
        // Sin artículo identificado bloquea el guardado
        assertFalse(
            baseValida.copy(
                detalles = listOf(LineaForm(articulo = null, articuloSinIdentificar = "algo", cantidad = "5", precioProveedor = "10", precioMina = "12"))
            ).puedeGuardar
        )
        // Precio <= 0 bloquea el guardado
        assertFalse(
            baseValida.copy(
                detalles = listOf(LineaForm(articulo = articulo, cantidad = "5", precioProveedor = "0", precioMina = "12"))
            ).puedeGuardar
        )
    }
}
