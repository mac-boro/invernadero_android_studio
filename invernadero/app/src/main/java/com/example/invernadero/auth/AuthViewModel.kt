package com.example.invernadero.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class AuthUiState(
    val loading: Boolean = false,
    val error: String? = null,
    val info: String? = null
)

class AuthViewModel(
    private val repo: AuthRepository = AuthRepository()
) : ViewModel() {

    val user = repo.authState.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), repo.currentUser
    )

    private val _ui = MutableStateFlow(AuthUiState())
    val ui: StateFlow<AuthUiState> = _ui.asStateFlow()

    fun login(email: String, password: String) {
        if (!valid(email, password)) return
        viewModelScope.launch {
            _ui.value = AuthUiState(loading = true)
            repo.login(email.trim(), password)
                .onSuccess { _ui.value = AuthUiState() }
                // Mensaje genérico: no revela si el correo existe
                .onFailure { _ui.value = AuthUiState(error = "Correo o contraseña incorrectos") }
        }
    }

    fun register(email: String, password: String) {
        if (!valid(email, password)) return
        viewModelScope.launch {
            _ui.value = AuthUiState(loading = true)
            repo.register(email.trim(), password)
                .onSuccess { _ui.value = AuthUiState(info = "Cuenta creada. Revisa tu correo para verificarla.") }
                .onFailure { _ui.value = AuthUiState(error = "No se pudo crear la cuenta") }
        }
    }

    fun resetPassword(email: String) {
        if (email.isBlank()) {
            _ui.value = AuthUiState(error = "Ingresa tu correo")
            return
        }
        viewModelScope.launch {
            repo.resetPassword(email.trim())
            _ui.value = AuthUiState(info = "Si el correo existe, recibirás un enlace")
        }
    }

    fun logout() = repo.logout()

    private fun valid(email: String, password: String): Boolean {
        val msg = when {
            !android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches() -> "Correo no válido"
            password.length < 8 -> "La contraseña debe tener al menos 8 caracteres"
            else -> null
        }
        msg?.let { _ui.value = AuthUiState(error = it) }
        return msg == null
    }
}