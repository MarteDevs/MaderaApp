package com.mars.madereraapp.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.google.gson.annotations.SerializedName

@Entity(tableName = "minas")
data class MinaEntity(
    @PrimaryKey val id: Int,
    val nombre: String,
    @SerializedName("razon_social") val razonSocial: String?,
    val ruc: String?,
    val estado: Int
)

@Entity(tableName = "articulos")
data class ArticuloEntity(
    @PrimaryKey val id: Int,
    val codigo: String?,
    val nombre: String,
    @SerializedName("precio_proveedor") val precioProveedor: Double,
    @SerializedName("precio_mina") val precioMina: Double
)

@Entity(tableName = "proveedores")
data class ProveedorEntity(
    @PrimaryKey val id: Int,
    val nombre: String,
    val estado: Int
)

@Entity(tableName = "supervisores")
data class SupervisorEntity(
    @PrimaryKey val id: Int,
    val nombre: String,
    val estado: Int
)

@Entity(tableName = "viajes")
data class ViajeEntity(
    @PrimaryKey val id: Int,
    val nombre: String,
    val estado: Int
)
