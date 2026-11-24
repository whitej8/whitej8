package com.dosed.data.db.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Home.
 *
 * **No coordinates and no Bluetooth address.** Latitude, longitude and a radius existed only to
 * draw a circle for a geofence to watch, and there is no geofence: the app reads which Wi-Fi
 * network the phone is on, at the two moments it cares about (SPEC.md sections 10 and 15).
 *
 * Matched by [routerId], not by [wifiName], so a neighbour's identically named network does not
 * count. Neither ever leaves the phone.
 */
@Entity(tableName = "places")
data class PlaceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    val wifiName: String?,
    val routerId: String?,
)
