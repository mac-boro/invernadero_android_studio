package com.example.invernadero

import android.app.Application
import com.google.firebase.database.FirebaseDatabase

class GreenhouseApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Habilita la caché en disco de Realtime Database antes de cualquier getReference(...)
        // para conservar datos y encolar escrituras cuando se corte la red.
        runCatching {
            FirebaseDatabase.getInstance().setPersistenceEnabled(true)
        }
    }
}
