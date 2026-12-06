package com.dosed.data.db.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Home.
 *
 * **No coordinates, no Bluetooth address, and now no network name either.** The first two existed
 * only to draw a circle for a geofence to watch, and there is no geofence. The name went when the
 * location permissions did: the app identifies the network by what the connection exposes to any
 * app, which needs no permission at all (SPEC.md sections 10 and 15).
 */
@Entity(tableName = "places")
data class PlaceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    /**
     * How the network identifies itself, written by [com.dosed.domain.HomeFingerprint].
     *
     * **The network name and the router address are gone.** Both are location data as far as
     * Android is concerned, and reading them cost fine location plus background location, which
     * is not a price worth paying to tell a kitchen from a cafe (SPEC.md section 10).
     */
    val fingerprint: String?,
)
