package com.example.invernadero.data

// Valores por defecto obligatorios: Firebase necesita constructor sin argumentos
data class Reading(val temp: Double = 0.0, val hum: Double = 0.0)
data class Actuator(val state: Boolean = false, val manual: Boolean = false)
data class Config(val tempThreshold: Double = 30.0, val humThreshold: Double = 40.0)

data class GreenhouseData(
    val soil: Reading = Reading(),
    val air: Reading = Reading(),
    val fan: Actuator = Actuator(),
    val irrigation: Actuator = Actuator(),
    val config: Config = Config()
)