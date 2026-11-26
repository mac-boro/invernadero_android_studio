package com.example.invernadero

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.invernadero.auth.AuthViewModel
import com.example.invernadero.auth.LoginScreen
import com.example.invernadero.ui.HomeScreen
import com.example.invernadero.ui.theme.InvernaderoTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            InvernaderoTheme {
                Surface { AppRoot() }
            }
        }
    }
}

@Composable
fun AppRoot(authVm: AuthViewModel = viewModel()) {
    val user by authVm.user.collectAsState()
    val current = user
    if (current == null) {
        LoginScreen(authVm)
    } else {
        HomeScreen(uid = current.uid, onLogout = { authVm.logout() })
    }
}