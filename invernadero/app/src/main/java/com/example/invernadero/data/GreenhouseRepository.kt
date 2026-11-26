package com.example.invernadero.data

import com.google.firebase.database.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

class GreenhouseRepository(uid: String) {

    private val ref = FirebaseDatabase.getInstance().getReference("greenhouses/$uid")

    val data: Flow<GreenhouseData> = callbackFlow {
        val listener = object : ValueEventListener {
            override fun onDataChange(s: DataSnapshot) {
                trySend(s.getValue(GreenhouseData::class.java) ?: GreenhouseData())
            }
            override fun onCancelled(e: DatabaseError) { close(e.toException()) }
        }
        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    // device = "fan" o "irrigation"
    fun setManual(device: String, on: Boolean) {
        ref.child(device).updateChildren(mapOf("manual" to true, "state" to on))
    }

    fun setAuto(device: String) {
        ref.child(device).child("manual").setValue(false)
    }

    fun setThresholds(temp: Double, hum: Double) {
        ref.child("config").setValue(mapOf("tempThreshold" to temp, "humThreshold" to hum))
    }
}