package com.example.invernadero.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.invernadero.data.GreenhouseData
import com.example.invernadero.data.GreenhouseRepository
import kotlinx.coroutines.flow.*

class GreenhouseViewModel(uid: String) : ViewModel() {
    private val repo = GreenhouseRepository(uid)

    val data = repo.data.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), GreenhouseData()
    )

    fun setManual(device: String, on: Boolean) = repo.setManual(device, on)
    fun setAuto(device: String) = repo.setAuto(device)
    fun saveThresholds(temp: Double, hum: Double) = repo.setThresholds(temp, hum)
}